package cn.callfans.admin.lite.migration;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * 数据迁移的「停写」开关：打开后，除迁移/设置接口外，所有写请求（非 GET/HEAD/OPTIONS）返回 503。
 * 防呆：打开超过 {@link #MAX_MILLIS} 自动关闭，避免切换后没重启、应用一直只读。
 * 注意：它只拦 HTTP 写入；进程内的后台任务不受它控制——迁移流程用 SQLite data_version 检测并重试（见 LiteMigrationService）。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class MaintenanceGate extends OncePerRequestFilter {
    static final long MAX_MILLIS = 15 * 60_000L;
    private static final Set<String> SAFE = Set.of("GET", "HEAD", "OPTIONS");
    private volatile long since = 0;

    public void on() { since = System.currentTimeMillis(); }
    public void off() { since = 0; }

    public boolean isOn() {
        long s = since;
        if (s == 0) return false;
        if (System.currentTimeMillis() - s > MAX_MILLIS) { since = 0; return false; }
        return true;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain) throws ServletException, IOException {
        if (isOn() && !SAFE.contains(req.getMethod())) {
            String uri = req.getRequestURI();
            if (!uri.startsWith("/lite/migration") && !uri.startsWith("/lite/switch")) {
                resp.setStatus(503);
                resp.setContentType("application/json;charset=UTF-8");
                resp.setHeader("Retry-After", "60");
                resp.getWriter().write("{\"code\":503,\"msg\":\"系统正在迁移数据，暂时只读，请稍后再试\"}");
                return;
            }
        }
        chain.doFilter(req, resp);
    }
}
