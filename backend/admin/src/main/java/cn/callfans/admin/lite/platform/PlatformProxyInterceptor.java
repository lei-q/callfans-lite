package cn.callfans.admin.lite.platform;

import cn.callfans.admin.lite.LiteCloudTokens;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Set;

/**
 * 企业账号：{@code /platform/accounts/**}、{@code /platform/allocation/**} 直接反代到 OneCloud 平台（用户、账号、
 * 代理、设备的分配都以平台为准）；个人账号没有平台令牌，这些分配接口一律 403——个人不参与分配。
 */
@Component
public class PlatformProxyInterceptor implements HandlerInterceptor {
    /** 平台镜像的路径前缀 */
    private static final String[] PROXIED = {"/platform/accounts/", "/platform/allocation/"};
    /** 个人账号不允许调用的分配接口（其余 path 仍走本地，比如账号列表自身页面） */
    private static final Set<String> ENTERPRISE_ONLY = Set.of(
            "/platform/accounts/users/page",   // 用户目录（分配弹窗右侧）
            "/platform/accounts/band",         // 提交分配
            "/platform/accounts/users",        // 按账号查已分配用户
            "/platform/allocation/network/allocate",
            "/platform/allocation/network/user/list",
            "/platform/allocation/container/allocate",
            "/platform/allocation/container/user/list");

    private final LiteCloudTokens tokens;
    private final PlatformProxyService proxy;

    public PlatformProxyInterceptor(LiteCloudTokens tokens, PlatformProxyService proxy) {
        this.tokens = tokens;
        this.proxy = proxy;
    }

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse resp, Object handler) {
        String uri = req.getRequestURI();
        boolean mirrored = false;
        for (String p : PROXIED) {
            if (uri.startsWith(p)) { mirrored = true; break; }
        }
        if (!mirrored) return true;

        // 企业：平台为准；平台没有对应接口时 forward 返回 false，落回本机实现（不会把页面弄挂）
        if (tokens.isBusiness()) return !proxy.forward(req, resp);

        if (ENTERPRISE_ONLY.contains(uri) || uri.startsWith("/platform/allocation/")) {
            PlatformProxyService.writeJson(resp, 403, "{\"code\":403,\"msg\":\"分配功能仅企业账号可用\"}");
            return false;
        }
        return true;   // 个人：账号分页等仍走本机
    }
}
