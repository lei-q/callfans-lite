package cn.callfans.admin.lite.platform;

import cn.callfans.admin.lite.LiteCloudTokens;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/**
 * 企业模式下把 Lite 的 {@code /platform/**} 请求反代到 OneCloud 平台：
 * 用户目录、账号 / 代理 / 设备的分页与分配都以平台为准（Lite 只做展示和转发），
 * 请求带上当前企业账号的平台令牌（{@link LiteCloudTokens}，过期自动用 refresh token 换新）。
 */
@Component
public class PlatformProxyService {
    private static final Logger log = LoggerFactory.getLogger(PlatformProxyService.class);
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final LiteCloudTokens tokens;

    /**
     * 平台业务接口根地址（与登录用的 bizApiBase 同源）：Lite 的 /platform/accounts、/platform/allocation
     * 从这里转发出去。不同环境的路径前缀可能不同（/api/v1/platform/... 、/api/v1/... 、/platform/...），
     * 所以下面按候选地址依次试，第一个不是 404/405 的就被记住，后续直接用。
     */
    @Value("${callfans.lite.cloud.business.api-base:https://console.callfansai.com/api/v1}")
    private String apiBase;

    /** 探测成功的候选下标（-1 表示还没确定） */
    private volatile int chosen = -1;

    public PlatformProxyService(LiteCloudTokens tokens) {
        this.tokens = tokens;
    }

    /** 候选地址：平台根 + 不同前缀，uri 保持原样（/platform/accounts/...）或去掉 /platform */
    private java.util.List<String> candidates(String uri) {
        String root = "https://console.callfansai.com";
        String prefix = "/api/v1";
        try {
            URI u = URI.create(apiBase);
            root = u.getScheme() + "://" + u.getAuthority();
            if (u.getPath() != null && !u.getPath().isBlank()) prefix = u.getPath().replaceAll("/+$", "");
        } catch (Exception ignored) { /* 用默认 */ }
        String bare = uri.startsWith("/platform") ? uri.substring("/platform".length()) : uri;
        return java.util.List.of(root + prefix + uri, root + prefix + bare, root + "/api" + uri, root + uri);
    }

    /** 把请求转发到平台；返回 true 表示已处理（调用方不要再走本地实现） */
    public boolean forward(HttpServletRequest req, HttpServletResponse resp) {
        String uri = req.getRequestURI();                 // /platform/accounts/users/page
        String query = req.getQueryString();
        String suffix = query == null || query.isBlank() ? "" : "?" + query;
        try {
            String body = new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String method = req.getMethod().toUpperCase(Locale.ROOT);
            java.util.List<String> urls = candidates(uri);
            // 上次成功的地址优先；否则按候选顺序试，跳过 404/405（路径不对），其它状态（含 401/403）就是它
            java.util.List<Integer> order = new java.util.ArrayList<>();
            if (chosen >= 0 && chosen < urls.size()) order.add(chosen);
            for (int i = 0; i < urls.size(); i++) if (i != chosen) order.add(i);
            HttpResponse<String> hit = null;
            int hitIndex = -1;
            int lastStatus = 0;
            String lastUrl = "";
            java.util.List<String> tried = new java.util.ArrayList<>();
            for (int idx : order) {
                String target = urls.get(idx) + suffix;
                try {
                    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(target)).timeout(Duration.ofSeconds(30))
                            .header("Authorization", "Bearer " + tokens.accessToken())
                            .header("Accept", "application/json");
                    String lang = req.getHeader("Accept-Language");
                    if (lang != null && !lang.isBlank()) b.header("Accept-Language", lang);
                    if ("GET".equals(method) || "DELETE".equals(method)) {
                        b.method(method, HttpRequest.BodyPublishers.noBody());
                    } else {
                        b.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
                    }
                    HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
                    lastStatus = r.statusCode();
                    lastUrl = target;
                    tried.add(target + " → " + r.statusCode());
                    if (r.statusCode() != 404 && r.statusCode() != 405) { hit = r; hitIndex = idx; break; }
                } catch (Exception e) {
                    lastStatus = -1;
                    lastUrl = target;
                    tried.add(target + " → " + e.getClass().getSimpleName());
                    log.warn("转发平台接口失败 {}：{}", target, e.getClass().getSimpleName());
                }
            }
            if (hit == null) {
                // 平台没有这些接口（或地址不同）：交回本地实现，页面不至于直接挂掉；日志留证据方便改配置
                log.warn("平台接口都不通（最后 {} → HTTP {}），已试：{}；改用本机数据", lastUrl, lastStatus, tried);
                return false;
            }
            chosen = hitIndex;
            if (hit.statusCode() >= 400) log.warn("平台接口 {} 返回 HTTP {}", urls.get(hitIndex), hit.statusCode());
            resp.setStatus(hit.statusCode());
            String ct = hit.headers().firstValue("content-type").orElse("application/json;charset=UTF-8");
            resp.setContentType(ct);
            resp.getWriter().write(hit.body() == null ? "" : hit.body());
            return true;
        } catch (LiteCloudTokens.Reauth e) {
            writeJson(resp, 401, "{\"code\":401,\"msg\":\"平台登录已过期，请重新登录\"}");
            return true;
        } catch (Exception e) {
            log.warn("转发平台接口失败 {}：{}", uri, e.getClass().getSimpleName());
            writeJson(resp, 502, "{\"code\":502,\"msg\":\"无法连接平台，请检查网络后重试\"}");
            return true;
        }
    }

    public static void writeJson(HttpServletResponse resp, int status, String body) {
        try {
            resp.setStatus(status);
            resp.setContentType("application/json;charset=UTF-8");
            resp.getWriter().write(body);
        } catch (Exception ignored) {
            // 响应已提交
        }
    }
}
