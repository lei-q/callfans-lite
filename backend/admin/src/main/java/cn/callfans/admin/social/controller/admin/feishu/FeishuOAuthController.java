package cn.callfans.admin.social.controller.admin.feishu;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.social.api.config.api.dto.feishu.FeishuAuthSessionVO;
import cn.callfans.social.api.config.api.dto.feishu.FeishuAuthStatusVO;
import cn.callfans.social.api.config.api.service.feishu.FeishuAuthService;
import cn.callfans.social.api.config.api.service.feishu.FeishuConfigProvider;
import cn.callfans.social.api.config.server.utils.LocaleUtils;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * 飞书 OAuth 授权控制器。
 * <p>
 * 前端点击「导出到飞书文档」后先创建授权会话并展示二维码，
 * 用户扫码授权后飞书回调 {@link #callback} 完成 token 落库，前端轮询 {@link #sessionStatus} 感知结果。
 */
@RestController
@RequestMapping("/social/feishu/oauth")
@Slf4j
public class FeishuOAuthController {

    private static final String CALLBACK_PATH = "/social/feishu/oauth/callback";

    @Resource
    private FeishuAuthService feishuAuthService;

    @Resource
    private FeishuConfigProvider feishuConfigProvider;

    @Resource
    private MessageSource messageSource;

    /**
     * 创建授权会话，返回二维码内容地址
     */
    @PostMapping("/session")
    public AjaxResult<FeishuAuthSessionVO> createSession(
            @RequestParam(value = "clientId", required = false) String clientId,
            HttpServletRequest request) {
        LocaleContextHolder.setLocale(LocaleUtils.fromAcceptLanguage(request.getHeader("Accept-Language")));
        Long userId = SecurityUtils.getUserId();
        String redirectUri = feishuConfigProvider.getConfig().getRedirectUri();
        if (StrUtil.isBlank(redirectUri)) {
            redirectUri = buildRedirectUri(request);
            log.warn("未配置 feishu.redirect-uri，按请求自动拼接回调地址: {}", redirectUri);
        }
        log.info("创建飞书授权会话, userId={}, redirectUri={}", userId, redirectUri);
        return AjaxResult.success(feishuAuthService.createSession(userId, redirectUri, clientId));
    }

    /**
     * 解除飞书授权缓存（切换账号）：下次导出重新扫码
     */
    @DeleteMapping("/token")
    public AjaxResult<Void> clearToken(
            @RequestParam(value = "clientId", required = false) String clientId) {
        feishuAuthService.clearUserToken(SecurityUtils.getUserId(), clientId);
        return AjaxResult.success();
    }

    /**
     * 查询授权会话状态（前端轮询）
     */
    @GetMapping("/session/{state}")
    public AjaxResult<FeishuAuthStatusVO> sessionStatus(@PathVariable("state") String state,
                                                        HttpServletRequest request) {
        LocaleContextHolder.setLocale(LocaleUtils.fromAcceptLanguage(request.getHeader("Accept-Language")));
        return AjaxResult.success(feishuAuthService.getSessionStatus(state, SecurityUtils.getUserId()));
    }

    /**
     * 飞书授权回调（公开接口）。
     * <p>
     * 由手机浏览器直接打开，返回简单 HTML 提示用户回到电脑端；
     * 结果已写入 Redis，电脑端通过轮询状态接口获取。
     */
    @GetMapping(value = "/callback", produces = "text/html;charset=UTF-8")
    public void callback(@RequestParam(value = "code", required = false) String code,
                         @RequestParam(value = "state", required = false) String state,
                         @RequestParam(value = "error", required = false) String error,
                         HttpServletRequest request,
                         HttpServletResponse response) throws IOException {
        LocaleContextHolder.setLocale(LocaleUtils.fromAcceptLanguage(request.getHeader("Accept-Language")));
        String html;
        try {
            feishuAuthService.handleCallback(state, code, error);
            html = buildHtml(msg("feishu.auth.callback.success.title"),
                    msg("feishu.auth.callback.success.desc"), true);
        } catch (Exception e) {
            log.warn("飞书授权回调处理失败: {}", e.getMessage());
            html = buildHtml(msg("feishu.auth.callback.failed.title"),
                    StrUtil.blankToDefault(e.getMessage(), msg("feishu.auth.callback.failed.title")), false);
        }
        // 直接写响应流并返回 void：callfans-license-aspect 只会对非空返回值反射注入
        // licenseExpireDate/licenseState，返回 String 时会因字段不存在而抛异常
        response.setContentType("text/html;charset=UTF-8");
        response.getWriter().write(html);
    }

    /**
     * 未配置 redirect-uri 时，动态推导回调地址。
     * <p>
     * 优先级：
     * <ol>
     *     <li>浏览器 Origin 头：Vite / 网关代理常把 Host 改写为内网地址（如 localhost:13200），
     *     只有 Origin 能反映用户实际访问的站点和协议；</li>
     *     <li>X-Forwarded-Host + X-Forwarded-Proto：普通 nginx 反向代理场景；</li>
     *     <li>Host 头 / serverName:serverPort：兜底。</li>
     * </ol>
     */
    private String buildRedirectUri(HttpServletRequest request) {
        String origin = firstValue(request.getHeader("Origin"), null);
        if (isHttpOrigin(origin)) {
            return StrUtil.removeSuffix(origin, "/") + CALLBACK_PATH;
        }
        String scheme = firstValue(request.getHeader("X-Forwarded-Proto"), request.getScheme());
        String host = firstValue(request.getHeader("X-Forwarded-Host"), request.getHeader("Host"));
        if (StrUtil.isBlank(host)) {
            host = request.getServerName() + ":" + request.getServerPort();
        }
        return scheme + "://" + host + CALLBACK_PATH;
    }

    /**
     * Origin 必须是非空、非 "null" 的 http/https 地址。
     */
    private boolean isHttpOrigin(String origin) {
        return StrUtil.isNotBlank(origin)
                && !"null".equalsIgnoreCase(origin)
                && (StrUtil.startWithIgnoreCase(origin, "http://")
                || StrUtil.startWithIgnoreCase(origin, "https://"));
    }

    private String firstValue(String value, String fallback) {
        if (StrUtil.isNotBlank(value)) {
            return value.split(",")[0].trim();
        }
        return fallback;
    }

    /**
     * 回调页面取词
     */
    private String msg(String key, Object... args) {
        return messageSource.getMessage(key, args, LocaleContextHolder.getLocale());
    }

    /**
     * 回调结果页（移动端友好）
     */
    private String buildHtml(String title, String message, boolean success) {
        String color = success ? "#00b42a" : "#f53f3f";
        return "<!DOCTYPE html><html lang=\"zh-CN\"><head><meta charset=\"UTF-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>" + title + "</title></head>"
                + "<body style=\"margin:0;padding:0;font-family:-apple-system,BlinkMacSystemFont,'PingFang SC',sans-serif;"
                + "background:#f7f8fa;display:flex;align-items:center;justify-content:center;min-height:100vh;\">"
                + "<div style=\"background:#fff;border-radius:12px;padding:40px 32px;max-width:320px;text-align:center;"
                + "box-shadow:0 4px 16px rgba(0,0,0,0.08);\">"
                + "<div style=\"font-size:22px;font-weight:600;color:" + color + ";\">" + escapeHtml(title) + "</div>"
                + "<p style=\"margin-top:16px;font-size:14px;line-height:22px;color:#4e5969;\">"
                + escapeHtml(message) + "</p></div></body></html>";
    }

    private String escapeHtml(String value) {
        return StrUtil.nullToEmpty(value)
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }
}