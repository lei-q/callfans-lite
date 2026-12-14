package cn.callfans.admin.lite.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;

/**
 * 通过本机回环 HTTP 调用平台已有接口，原样带上当前用户的 Authorization，
 * 所以权限、数据范围、审计和从界面操作完全一致；路径必须在白名单内，不能打到别的地址。
 */
public class LoopbackPlatformApi implements PlatformApi {
    private static final ObjectMapper JSON = new ObjectMapper();
    static final Set<String> ALLOWED_PREFIXES = Set.of(
            "/social/device/page", "/social/account/list", "/social/account/bind",
            "/social/application/management/page", "/social/dynamic/form/", "/social/task", "/social/system-plan/page",
            "/cloud/rpa/v1/jobs/tasklog");

    private final String base;
    private final String authorization;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final Duration timeout;

    public LoopbackPlatformApi(int port, String authorization) { this("http://127.0.0.1:" + port, authorization, Duration.ofSeconds(20)); }

    public LoopbackPlatformApi(String base, String authorization, Duration timeout) {
        this.base = base; this.authorization = authorization; this.timeout = timeout;
    }

    @Override
    public JsonNode call(String method, String path, JsonNode body) {
        String p = path.contains("?") ? path.substring(0, path.indexOf('?')) : path;
        if (p.contains("..") || ALLOWED_PREFIXES.stream().noneMatch(p::startsWith)) throw new ToolException("内部错误：不允许访问该接口");
        try {
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(base + path)).timeout(timeout)
                    .header("Content-Type", "application/json").header("Authorization", authorization);
            HttpRequest.BodyPublisher bp = body == null ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body));
            HttpResponse<byte[]> r = http.send(rb.method(method, bp).build(), HttpResponse.BodyHandlers.ofByteArray());
            JsonNode root;
            try { root = JSON.readTree(new String(r.body(), StandardCharsets.UTF_8)); } catch (Exception e) { root = null; }
            if (r.statusCode() == 401 || r.statusCode() == 403) throw new ToolException("没有权限执行这个操作，或登录已过期");
            if (root == null || r.statusCode() / 100 != 2) throw new ToolException("平台接口返回 HTTP " + r.statusCode());
            int code = root.path("code").asInt(200);
            if (code != 200) throw new ToolException("平台拒绝了这个操作：" + trim(root.path("msg").asText("未知原因")));
            return root.path("data");
        } catch (ToolException e) {
            throw e;
        } catch (java.net.http.HttpTimeoutException e) {
            throw new ToolException("平台接口超时");
        } catch (java.io.IOException e) {
            throw new ToolException("调用平台接口失败（" + e.getClass().getSimpleName() + "）");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ToolException("调用被中断");
        }
    }

    private static String trim(String s) { return s.length() > 200 ? s.substring(0, 200) + "…" : s; }
}
