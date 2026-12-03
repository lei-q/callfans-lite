package cn.callfans.social.api.config.server.impl.feishu;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.social.api.config.api.dto.feishu.FeishuAppConfig;
import cn.callfans.social.api.config.api.dto.feishu.FeishuAuthSessionVO;
import cn.callfans.social.api.config.api.dto.feishu.FeishuAuthStatusVO;
import cn.callfans.social.api.config.api.service.feishu.FeishuAuthService;
import cn.callfans.social.api.config.api.service.feishu.FeishuConfigProvider;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * 飞书用户授权服务实现。
 * <p>
 * 授权会话（state）与用户访问令牌均存 Redis，key 由 RedisUtil 统一追加环境前缀：
 * <ul>
 *   <li>feishu:oauth:state:{state}：会话信息，5 分钟有效</li>
 *   <li>feishu:oauth:token:{state}：user_access_token，2 小时有效</li>
 *   <li>feishu:oauth:user-token:{userId}:{clientId}：免扫码缓存，按浏览器隔离，避免同账号的其他使用者直接复用</li>
 * </ul>
 */
@Service
@Slf4j
public class FeishuAuthServiceImpl implements FeishuAuthService {

    /**
     * 会话状态：待授权
     */
    public static final String STATUS_PENDING = "PENDING";
    /**
     * 会话状态：已授权
     */
    public static final String STATUS_AUTHORIZED = "AUTHORIZED";
    /**
     * 会话状态：已过期
     */
    public static final String STATUS_EXPIRED = "EXPIRED";
    /**
     * 会话状态：授权失败
     */
    public static final String STATUS_FAILED = "FAILED";

    private static final String STATE_KEY_PREFIX = "feishu:oauth:state:";
    private static final String TOKEN_KEY_PREFIX = "feishu:oauth:token:";
    /**
     * 按用户 + 浏览器维度缓存 user_access_token，短时间内再次导出可跳过扫码；
     * 带上 clientId 后，同一登录账号在其它终端不会被自动复用授权
     */
    private static final String USER_TOKEN_KEY_PREFIX = "feishu:oauth:user-token:";

    /**
     * 授权二维码有效期（秒）
     */
    private static final long STATE_TTL_SECONDS = 300;

    /**
     * user_access_token 缓存上限（飞书有效期 2 小时）
     */
    private static final long TOKEN_TTL_SECONDS = 7200;

    /**
     * 提前刷新阈值（秒），避免导出过程中 token 刚好过期
     */
    private static final long REFRESH_AHEAD_SECONDS = 120;

    @Resource
    private FeishuConfigProvider configProvider;

    @Resource
    private FeishuApiClient feishuApiClient;

    @Resource
    private RedisUtil redisUtil;

    @Resource
    private MessageSource messageSource;

    @Override
    public FeishuAuthSessionVO createSession(Long userId, String redirectUri, String clientId) {
        FeishuAppConfig config = configProvider.getConfig();
        validateAppConfig(config);
        if (StrUtil.isBlank(redirectUri)) {
            throw new BusinessException(msg("feishu.auth.no_callback"));
        }
        String state = RandomUtil.randomString(32);
        JSONObject session = new JSONObject();
        session.set("userId", userId);
        session.set("redirectUri", redirectUri);
        session.set("clientId", clientId);
        session.set("createTime", System.currentTimeMillis());
        long expireAt = System.currentTimeMillis() + STATE_TTL_SECONDS * 1000;

        // 短时间内已授权过：复用用户 + 浏览器维度的有效 token，直接跳过扫码
        JSONObject userToken = readUserToken(userId, clientId);
        if (userToken != null) {
            Long tokenExpireAtValue = userToken.getLong("expireAt");
            long tokenExpireAt = tokenExpireAtValue == null ? 0L : tokenExpireAtValue;
            long remainingSeconds = (tokenExpireAt - System.currentTimeMillis()) / 1000;
            if (remainingSeconds > REFRESH_AHEAD_SECONDS) {
                String userName = StrUtil.blankToDefault(userToken.getStr("userName"),
                        msg("feishu.auth.default_user_name"));
                redisUtil.set(TOKEN_KEY_PREFIX + state, userToken.toString(), remainingSeconds);
                session.set("status", STATUS_AUTHORIZED);
                session.set("userName", userName);
                redisUtil.set(STATE_KEY_PREFIX + state, session.toString(), STATE_TTL_SECONDS);
                return FeishuAuthSessionVO.builder()
                        .state(state)
                        .authUrl("")
                        .expireAt(expireAt)
                        .authorized(true)
                        .userName(userName)
                        .build();
            }
        }

        session.set("status", STATUS_PENDING);
        redisUtil.set(STATE_KEY_PREFIX + state, session.toString(), STATE_TTL_SECONDS);

        String authUrl = config.getAuthorizeUrl()
                + "?client_id=" + urlEncode(config.getAppId())
                + "&redirect_uri=" + urlEncode(redirectUri)
                + "&scope=" + urlEncode(config.getScope())
                + "&state=" + urlEncode(state);
        return FeishuAuthSessionVO.builder()
                .state(state)
                .authUrl(authUrl)
                .expireAt(expireAt)
                .authorized(false)
                .build();
    }

    @Override
    public FeishuAuthStatusVO getSessionStatus(String state, Long userId) {
        JSONObject session = readState(state);
        if (session == null) {
            return FeishuAuthStatusVO.builder().status(STATUS_EXPIRED).build();
        }
        validateOwner(session, userId);
        String status = session.getStr("status", STATUS_PENDING);
        return FeishuAuthStatusVO.builder()
                .status(status)
                .userName(session.getStr("userName"))
                .message(session.getStr("message"))
                .build();
    }

    @Override
    public void handleCallback(String state, String code, String error) {
        if (StrUtil.isBlank(state)) {
            throw new BusinessException(msg("feishu.auth.state_missing"));
        }
        JSONObject session = readState(state);
        if (session == null) {
            throw new BusinessException(msg("feishu.auth.session_expired"));
        }
        if (StrUtil.isNotBlank(error)) {
            markFailed(state, session, msg("feishu.auth.error", error));
            throw new BusinessException(msg("feishu.auth.error", error));
        }
        if (StrUtil.isBlank(code)) {
            markFailed(state, session, msg("feishu.auth.code_missing"));
            throw new BusinessException(msg("feishu.auth.code_missing"));
        }
        FeishuAppConfig config = configProvider.getConfig();
        validateAppConfig(config);
        try {
            JSONObject payload = feishuApiClient.exchangeUserToken(config, code, session.getStr("redirectUri"));
            JSONObject tokenData = payload.containsKey("access_token") ? payload : feishuApiClient.extractData(payload);
            String accessToken = tokenData.getStr("access_token");
            if (StrUtil.isBlank(accessToken)) {
                throw new BusinessException(msg("feishu.auth.token_missing"));
            }
            long expiresIn = resolveExpiresIn(tokenData);
            long ttl = Math.max(60, Math.min(expiresIn - 60, TOKEN_TTL_SECONDS));
            JSONObject userInfo = fetchUserInfo(config, accessToken);
            String userName = StrUtil.blankToDefault(userInfo.getStr("name"),
                    msg("feishu.auth.default_user_name"));

            JSONObject tokenRecord = new JSONObject();
            tokenRecord.set("userId", session.getLong("userId"));
            tokenRecord.set("accessToken", accessToken);
            tokenRecord.set("refreshToken", tokenData.getStr("refresh_token"));
            tokenRecord.set("expireAt", System.currentTimeMillis() + ttl * 1000);
            tokenRecord.set("userName", userName);
            tokenRecord.set("openId", userInfo.getStr("open_id"));
            tokenRecord.set("clientId", session.getStr("clientId"));
            redisUtil.set(TOKEN_KEY_PREFIX + state, tokenRecord.toString(), ttl);
            // 同步缓存到用户 + 浏览器维度，下次导出可跳过扫码
            Long tokenUserId = session.getLong("userId");
            if (tokenUserId != null) {
                redisUtil.set(userTokenKey(tokenUserId, session.getStr("clientId")),
                        tokenRecord.toString(), ttl);
            }

            session.set("status", STATUS_AUTHORIZED);
            session.set("userName", userName);
            redisUtil.set(STATE_KEY_PREFIX + state, session.toString(), STATE_TTL_SECONDS);
            log.info("飞书授权成功, state={}, userName={}", state, userName);
        } catch (BusinessException e) {
            markFailed(state, session, e.getMessage());
            throw e;
        } catch (Exception e) {
            log.warn("飞书授权失败, state={}, error={}", state, e.getMessage());
            markFailed(state, session, msg("feishu.auth.error", e.getMessage()));
            throw new BusinessException(msg("feishu.auth.error", e.getMessage()));
        }
    }

    @Override
    public String getAccessToken(String sessionId, Long userId) {
        JSONObject tokenRecord = readToken(sessionId);
        if (tokenRecord == null) {
            throw new BusinessException(msg("feishu.auth.invalid"));
        }
        validateOwner(tokenRecord, userId);
        Long expireAtValue = tokenRecord.getLong("expireAt");
        long expireAt = expireAtValue == null ? 0L : expireAtValue;
        if (expireAt - System.currentTimeMillis() < REFRESH_AHEAD_SECONDS * 1000) {
            return refreshAccessToken(sessionId, userId);
        }
        return tokenRecord.getStr("accessToken");
    }

    @Override
    public String refreshAccessToken(String sessionId, Long userId) {
        JSONObject tokenRecord = readToken(sessionId);
        if (tokenRecord == null) {
            throw new BusinessException(msg("feishu.auth.invalid"));
        }
        validateOwner(tokenRecord, userId);
        String refreshToken = tokenRecord.getStr("refreshToken");
        if (StrUtil.isBlank(refreshToken)) {
            throw new BusinessException(msg("feishu.auth.expired"));
        }
        FeishuAppConfig config = configProvider.getConfig();
        validateAppConfig(config);
        JSONObject payload;
        try {
            payload = feishuApiClient.refreshUserToken(config, refreshToken);
        } catch (Exception e) {
            log.warn("刷新飞书 user_access_token 失败, sessionId={}, error={}", sessionId, e.getMessage());
            throw new BusinessException(msg("feishu.auth.expired"));
        }
        JSONObject tokenData = payload.containsKey("access_token") ? payload : feishuApiClient.extractData(payload);
        String accessToken = tokenData.getStr("access_token");
        if (StrUtil.isBlank(accessToken)) {
            throw new BusinessException(msg("feishu.auth.expired"));
        }
        long expiresIn = resolveExpiresIn(tokenData);
        long ttl = Math.max(60, Math.min(expiresIn - 60, TOKEN_TTL_SECONDS));
        tokenRecord.set("accessToken", accessToken);
        String newRefreshToken = tokenData.getStr("refresh_token");
        if (StrUtil.isNotBlank(newRefreshToken)) {
            tokenRecord.set("refreshToken", newRefreshToken);
        }
        tokenRecord.set("expireAt", System.currentTimeMillis() + ttl * 1000);
        redisUtil.set(TOKEN_KEY_PREFIX + sessionId, tokenRecord.toString(), ttl);
        // 刷新后同步更新用户 + 浏览器维度缓存，延长免扫码时长
        Long ownerId = tokenRecord.getLong("userId");
        if (ownerId != null) {
            redisUtil.set(userTokenKey(ownerId, tokenRecord.getStr("clientId")),
                    tokenRecord.toString(), ttl);
        }
        return accessToken;
    }

    @Override
    public void clearUserToken(Long userId, String clientId) {
        if (userId == null) {
            return;
        }
        // 同时清理带 clientId 的新 key 与历史版本仅按用户维度缓存的 key
        redisUtil.del(userTokenKey(userId, clientId), USER_TOKEN_KEY_PREFIX + userId);
    }

    @Override
    public String getAuthorizedOpenId(String sessionId, Long userId) {
        JSONObject tokenRecord = readToken(sessionId);
        if (tokenRecord == null) {
            return null;
        }
        validateOwner(tokenRecord, userId);
        String openId = tokenRecord.getStr("openId");
        if (StrUtil.isNotBlank(openId)) {
            return openId;
        }
        try {
            String accessToken = getAccessToken(sessionId, userId);
            FeishuAppConfig config = configProvider.getConfig();
            JSONObject userInfo = feishuApiClient.extractData(feishuApiClient.getUserInfo(config, accessToken));
            openId = userInfo.getStr("open_id");
            if (StrUtil.isNotBlank(openId)) {
                cacheOpenId(sessionId, openId);
            }
            return openId;
        } catch (Exception e) {
            log.warn("获取飞书 open_id 失败, 将按登录账号复用多维表格: {}", e.getMessage());
            return null;
        }
    }

    /**
     * 回写 open_id 到会话与用户维度缓存，避免每次导出重复查询
     */
    private void cacheOpenId(String sessionId, String openId) {
        JSONObject tokenRecord = readToken(sessionId);
        if (tokenRecord == null) {
            return;
        }
        tokenRecord.set("openId", openId);
        Long expireAtValue = tokenRecord.getLong("expireAt");
        long expireAt = expireAtValue == null ? 0L : expireAtValue;
        long ttl = Math.max(60, (expireAt - System.currentTimeMillis()) / 1000);
        redisUtil.set(TOKEN_KEY_PREFIX + sessionId, tokenRecord.toString(), ttl);
        Long ownerId = tokenRecord.getLong("userId");
        if (ownerId != null) {
            redisUtil.set(userTokenKey(ownerId, tokenRecord.getStr("clientId")),
                    tokenRecord.toString(), ttl);
        }
    }

    /**
     * 解析 token 有效期（秒），缺失时按飞书默认 2 小时处理
     */
    private long resolveExpiresIn(JSONObject tokenData) {
        Long expiresIn = tokenData.getLong("expires_in");
        return expiresIn == null || expiresIn <= 0 ? TOKEN_TTL_SECONDS : expiresIn;
    }

    /**
     * 查询飞书用户信息（含 open_id），失败时不阻断授权
     */
    private JSONObject fetchUserInfo(FeishuAppConfig config, String accessToken) {
        try {
            return feishuApiClient.extractData(feishuApiClient.getUserInfo(config, accessToken));
        } catch (Exception e) {
            log.warn("获取飞书用户信息失败, 使用默认用户名: {}", e.getMessage());
            return new JSONObject();
        }
    }

    /**
     * 标记会话失败，供前端轮询感知
     */
    private void markFailed(String state, JSONObject session, String message) {
        session.set("status", STATUS_FAILED);
        session.set("message", message);
        redisUtil.set(STATE_KEY_PREFIX + state, session.toString(), STATE_TTL_SECONDS);
    }

    private JSONObject readState(String state) {
        if (StrUtil.isBlank(state)) {
            return null;
        }
        Object value = redisUtil.get(STATE_KEY_PREFIX + state);
        if (value == null) {
            return null;
        }
        return JSONUtil.parseObj(value.toString());
    }

    private JSONObject readToken(String sessionId) {
        if (StrUtil.isBlank(sessionId)) {
            return null;
        }
        Object value = redisUtil.get(TOKEN_KEY_PREFIX + sessionId);
        if (value == null) {
            return null;
        }
        return JSONUtil.parseObj(value.toString());
    }

    /**
     * 读取用户 + 浏览器维度的有效授权令牌（短时间内授权过则复用）
     */
    private JSONObject readUserToken(Long userId, String clientId) {
        if (userId == null) {
            return null;
        }
        Object value = redisUtil.get(userTokenKey(userId, clientId));
        if (value == null) {
            return null;
        }
        return JSONUtil.parseObj(value.toString());
    }

    /**
     * 免扫码缓存 key：未传 clientId 时退化为仅按用户维度（兼容旧调用）
     */
    private String userTokenKey(Long userId, String clientId) {
        return USER_TOKEN_KEY_PREFIX + userId + (StrUtil.isBlank(clientId) ? "" : ":" + clientId);
    }

    /**
     * 校验会话归属，避免拿到他人 state 越权导出
     */
    private void validateOwner(JSONObject record, Long userId) {
        Long ownerId = record.getLong("userId");
        if (!Objects.equals(ownerId, userId)) {
            throw new BusinessException(msg("feishu.auth.forbidden"));
        }
    }

    private void validateAppConfig(FeishuAppConfig config) {
        if (StrUtil.hasBlank(config.getAppId(), config.getAppSecret())) {
            throw new BusinessException(msg("feishu.auth.no_app_config"));
        }
    }

    private String urlEncode(String value) {
        return URLEncoder.encode(StrUtil.nullToEmpty(value), StandardCharsets.UTF_8).replace("+", "%20");
    }

    /**
     * 国际化取词，使用当前请求线程绑定的语言
     */
    private String msg(String key, Object... args) {
        return messageSource.getMessage(key, args, LocaleContextHolder.getLocale());
    }
}