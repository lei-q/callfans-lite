package cn.callfans.admin.lite.platform;

import cn.callfans.admin.lite.LiteCloudTokens;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Set;

/**
 * 分配相关接口只对企业账号开放：个人账号没有平台令牌，也没有"分配"这件事，一律 403。
 * 企业账号的用户目录来自 OneCloud 平台（见 {@link LitePlatformUsers}），由各自的控制器处理。
 */
@Component
public class PlatformProxyInterceptor implements HandlerInterceptor {
    /** 个人账号不允许调用的分配接口 */
    private static final Set<String> ENTERPRISE_ONLY = Set.of(
            "/platform/accounts/users/page",   // 用户目录（分配弹窗右侧）
            "/platform/accounts/band",         // 提交分配
            "/platform/accounts/users");       // 按账号查已分配用户

    private final LiteCloudTokens tokens;

    public PlatformProxyInterceptor(LiteCloudTokens tokens) {
        this.tokens = tokens;
    }

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse resp, Object handler) {
        if (tokens.isBusiness()) return true;   // 企业账号：按各自的控制器逻辑（平台目录 / 本机资源）
        String uri = req.getRequestURI();
        if (ENTERPRISE_ONLY.contains(uri) || uri.startsWith("/platform/allocation/")) {
            writeJson(resp, 403, "{\"code\":403,\"msg\":\"分配功能仅企业账号可用\"}");
            return false;
        }
        return true;
    }

    private static void writeJson(HttpServletResponse resp, int status, String body) {
        try {
            resp.setStatus(status);
            resp.setContentType("application/json;charset=UTF-8");
            resp.getWriter().write(body);
        } catch (Exception ignored) { /* 响应已提交 */ }
    }
}
