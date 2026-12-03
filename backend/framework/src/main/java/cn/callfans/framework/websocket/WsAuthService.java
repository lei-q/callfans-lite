package cn.callfans.framework.websocket;

import cn.callfans.commons.constants.CacheConstants;
import cn.callfans.commons.constants.Constants;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.core.redis.RedisCache;
import cn.callfans.commons.utils.StringUtils;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.nio.charset.StandardCharsets;

/**
 * WebSocket 专用的用户鉴权服务。
 * <p>
 * 设计目标：
 *   1) 复用项目现有 TokenService 的 JWT 算法与 Redis LoginUser 存储，
 *      避免 5 个 WebSocket Handler 各写一套解析代码；
 *   2) 所有异常（Expired / Malformed / Signature 等）统一吞掉并返回 null，
 *      外层 Handler 只要判断「返回 null → 鉴权失败，关闭 session」即可，
 *      不再把异常向上抛；
 *   3) 提供 {@link #verifyAndGetUserId(String)} 拿到 userId 字符串，
 *      用于 {@code UserSessionManager#add(userId, session)} 做会话路由。
 * <p>
 * 注意：WebSocket 握手协议不支持自定义 Header，所以鉴权流程必须走
 * 「首条文本消息 {type:"auth", token:"..."}」机制，由 Handler 收到后
 * 调用 verifyAndGetUserId 校验，通过后再把 session 注册到 UserSessionManager。
 */
@Component
public class WsAuthService {

    private static final Logger log = LoggerFactory.getLogger(WsAuthService.class);

    @Value("${token.secret}")
    private String secret;

    @Resource
    private RedisCache redisCache;

    /**
     * 校验 WebSocket auth 消息携带的 token，并返回 userId（字符串形式）。
     *
     * @param token 原始 token（支持 "Bearer xxx" 前缀或纯 token）
     * @return userId 字符串（对应 LoginUser.userId），失败返回 null
     */
    public String verifyAndGetUserId(String token) {
        LoginUser user = verifyAndGetLoginUser(token);
        if (user == null || user.getUserId() == null) return null;
        return user.getUserId().toString();
    }

    /**
     * 校验 token 并返回完整的 LoginUser（需要拿部门/权限/账号等扩展信息时用）。
     */
    public LoginUser verifyAndGetLoginUser(String token) {
        if (StringUtils.isEmpty(token)) return null;
        if (token.startsWith(Constants.TOKEN_PREFIX)) {
            token = token.substring(Constants.TOKEN_PREFIX.length());
        }
        Claims claims;
        try {
            claims = Jwts.parser()
                    .verifyWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (io.jsonwebtoken.ExpiredJwtException e) {
            log.warn("WS 鉴权失败（Token已过期）");
            return null;
        } catch (io.jsonwebtoken.SignatureException e) {
            log.warn("WS 鉴权失败（Token签名无效）");
            return null;
        } catch (io.jsonwebtoken.MalformedJwtException e) {
            log.warn("WS 鉴权失败（Token格式错误）");
            return null;
        } catch (io.jsonwebtoken.UnsupportedJwtException e) {
            log.warn("WS 鉴权失败（Token不支持）");
            return null;
        } catch (Exception e) {
            log.warn("WS 鉴权失败（异常）: {}", e.getMessage());
            return null;
        }

        String uuid = (String) claims.get(Constants.LOGIN_USER_KEY);
        if (StringUtils.isEmpty(uuid)) return null;

        String userKey = CacheConstants.LOGIN_TOKEN_KEY + uuid;
        try {
            LoginUser user = redisCache.getCacheObject(userKey);
            if (user == null) {
                log.warn("WS 鉴权失败：Redis 无该用户信息，token={}", mask(token));
                return null;
            }
            return user;
        } catch (Exception e) {
            log.warn("WS 鉴权：读取 LoginUser 异常", e);
            return null;
        }
    }

    /** 日志中只保留前 8 位，避免泄漏真实 token */
    private static String mask(String token) {
        if (token == null) return "";
        return token.length() <= 8 ? "***" : token.substring(0, 8) + "***";
    }
}
