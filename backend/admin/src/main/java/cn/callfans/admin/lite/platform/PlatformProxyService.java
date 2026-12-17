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
     * 平台后端地址：Lite 的 /platform/** 原样转发到 {platform-base}/platform/**（平台控制台的接口前缀就是 /platform）。
     * 换环境时改这个配置或用环境变量 CALLFANS_BUSINESS_PLATFORM_BASE 覆盖。
     */
    @Value("${callfans.lite.cloud.business.platform-base:${CALLFANS_BUSINESS_PLATFORM_BASE:https://console.callfansai.com}}")
    private String platformBase;

    public PlatformProxyService(LiteCloudTokens tokens) {
        this.tokens = tokens;
    }

    /** 把请求转发到平台；返回 true 表示已处理（调用方不要再走本地实现） */
    public boolean forward(HttpServletRequest req, HttpServletResponse resp) {
        String uri = req.getRequestURI();                 // /platform/accounts/users/page
        String query = req.getQueryString();
        String target = platformBase + uri + (query == null || query.isBlank() ? "" : "?" + query);
        try {
            String body = new String(req.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String method = req.getMethod().toUpperCase(Locale.ROOT);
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
            if (r.statusCode() >= 400) log.warn("平台接口 {} 返回 HTTP {}", target, r.statusCode());
            resp.setStatus(r.statusCode());
            String ct = r.headers().firstValue("content-type").orElse("application/json;charset=UTF-8");
            resp.setContentType(ct);
            resp.getWriter().write(r.body() == null ? "" : r.body());
            return true;
        } catch (LiteCloudTokens.Reauth e) {
            writeJson(resp, 401, "{\"code\":401,\"msg\":\"平台登录已过期，请重新登录\"}");
            return true;
        } catch (Exception e) {
            log.warn("转发平台接口失败 {}：{}", target, e.getClass().getSimpleName());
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
