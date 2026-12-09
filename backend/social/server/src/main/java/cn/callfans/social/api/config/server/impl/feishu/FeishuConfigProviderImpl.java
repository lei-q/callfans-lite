package cn.callfans.social.api.config.server.impl.feishu;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.feishu.FeishuAppConfig;
import cn.callfans.social.api.config.api.service.feishu.FeishuConfigProvider;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;

/**
 * 飞书配置提供者（Lite 版）。
 * <p>
 * standard 的应用凭证来自平台配置中心（notify_app_config 表）；Lite 没有平台服务，改为读本机文件
 * {@code <callfans.home>/config/feishu.json}：
 * <pre>{"appId":"cli_xxx","appSecret":"…","redirectUri":"（可选）飞书开放平台里登记的回调地址"}</pre>
 * 凭证不进安装包、不进默认配置；文件权限必须只有本人可读写（0600），否则拒绝使用，避免凭证被同机其他用户读到。
 * 每次导出都重新读取，改完文件不用重启。其余端点参数仍读取 {@code feishu.*} 配置。
 */
@Component
@Slf4j
public class FeishuConfigProviderImpl implements FeishuConfigProvider {

    /** 飞书应用 App ID 固定前缀 */
    private static final String FEISHU_APP_ID_PREFIX = "cli_";

    @Resource
    private MessageSource messageSource;

    @Value("${callfans.home:${user.home}/.callfans}")
    private String home;

    @Value("${feishu.redirect-uri:}")
    private String redirectUri;

    @Value("${feishu.authorize-url:https://accounts.feishu.cn/open-apis/authen/v1/authorize}")
    private String authorizeUrl;

    @Value("${feishu.token-url:https://open.feishu.cn/open-apis/authen/v2/oauth/token}")
    private String tokenUrl;

    @Value("${feishu.api-base-url:https://open.feishu.cn/open-apis}")
    private String apiBaseUrl;

    @Value("${feishu.scope:bitable:app drive:drive}")
    private String scope;

    @Override
    public FeishuAppConfig getConfig() {
        Path file = Path.of(home, "config", "feishu.json");
        if (!Files.isRegularFile(file)) {
            log.warn("未找到飞书配置文件 {}（需要 appId / appSecret）", file);
            throw new BusinessException(msg("feishu.auth.no_app_config"));
        }
        if (!ownerOnly(file)) {
            log.error("飞书配置文件权限过宽，拒绝使用：{}（请执行 chmod 600）", file);
            throw new BusinessException(msg("feishu.config.invalid"));
        }
        String appId;
        String appSecret;
        String fileRedirect;
        try {
            JSONObject json = JSONUtil.parseObj(Files.readString(file, StandardCharsets.UTF_8));
            appId = StrUtil.trimToNull(json.getStr("appId"));
            appSecret = StrUtil.trimToNull(json.getStr("appSecret"));
            fileRedirect = StrUtil.trimToNull(json.getStr("redirectUri"));
        } catch (Exception e) {
            // 不记录文件内容，避免凭证进日志
            log.error("读取飞书配置文件失败：{}（{}）", file, e.getClass().getSimpleName());
            throw new BusinessException(msg("feishu.config.load_failed"));
        }
        if (appId == null || appSecret == null) {
            log.warn("飞书配置文件缺少 appId 或 appSecret");
            throw new BusinessException(msg("feishu.auth.no_app_config"));
        }
        if (!appId.startsWith(FEISHU_APP_ID_PREFIX)) {
            log.warn("飞书 App ID 格式不正确（应以 {} 开头）", FEISHU_APP_ID_PREFIX);
            throw new BusinessException(msg("feishu.config.invalid"));
        }
        return FeishuAppConfig.builder()
                .appId(appId)
                .appSecret(appSecret)
                .redirectUri(fileRedirect != null ? fileRedirect : redirectUri)
                .authorizeUrl(authorizeUrl)
                .tokenUrl(tokenUrl)
                .apiBaseUrl(apiBaseUrl)
                .scope(scope)
                .build();
    }

    /** POSIX 系统上要求组和其他人没有任何权限；Windows 没有 POSIX 权限，沿用用户目录的 ACL。 */
    private static boolean ownerOnly(Path file) {
        try {
            Set<PosixFilePermission> perms = Files.getPosixFilePermissions(file);
            return perms.stream().noneMatch(p -> p.name().startsWith("GROUP_") || p.name().startsWith("OTHERS_"));
        } catch (UnsupportedOperationException e) {
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String msg(String key, Object... args) {
        return messageSource.getMessage(key, args, LocaleContextHolder.getLocale());
    }
}
