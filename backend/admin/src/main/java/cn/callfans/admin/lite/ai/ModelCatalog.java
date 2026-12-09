package cn.callfans.admin.lite.ai;

import cn.callfans.commons.exception.BusinessException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 查询某个服务商有哪些模型，用于配置页按类型分类选择。
 * 先试 {@code <站点根>/models}（CallFans AI 这类聚合服务公开的目录，带 protocol / mode 分类，不需要 key），
 * 再试标准的 {@code <接口地址>/models}（OpenAI 兼容，需要 key，只有模型 id，无分类）。key 只放在请求头，错误信息脱敏。
 */
public class ModelCatalog {
    private static final ObjectMapper JSON = new ObjectMapper();
    static final int MAX_MODELS = 500;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).followRedirects(HttpClient.Redirect.NORMAL).build();

    public List<Map<String, Object>> fetch(String baseUrl, String apiKey) {
        URI u = URI.create(baseUrl);
        String origin = u.getScheme() + "://" + u.getAuthority();
        List<Map<String, Object>> out = tryFetch(origin + "/models", null);
        if (out.isEmpty()) out = tryFetch(baseUrl.replaceAll("/+$", "") + "/models", apiKey);
        if (out.isEmpty() && baseUrl.replaceAll("/+$", "").endsWith("/v1") == false) out = tryFetch(baseUrl.replaceAll("/+$", "") + "/v1/models", apiKey);
        if (out.isEmpty()) throw new BusinessException("没有获取到模型列表：该服务商可能不提供列表接口，或 API key 不对。可以直接手动填写模型名。");
        return out;
    }

    private List<Map<String, Object>> tryFetch(String url, String key) {
        try {
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).header("Accept", "application/json");
            if (key != null && !key.isBlank()) rb.header("Authorization", "Bearer " + key).header("x-api-key", key).header("anthropic-version", "2023-06-01");
            HttpResponse<byte[]> r = http.send(rb.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            if (r.statusCode() != 200 || r.body().length > 4_000_000) return List.of();
            return parse(JSON.readTree(r.body()));
        } catch (java.io.IOException | RuntimeException e) {
            return List.of();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of();
        }
    }

    static List<Map<String, Object>> parse(JsonNode root) {
        JsonNode data = root.isArray() ? root : root.path("data");
        List<Map<String, Object>> out = new ArrayList<>();
        if (!data.isArray()) return out;
        for (JsonNode m : data) {
            String id = m.path("id").asText("");
            if (!id.matches("[A-Za-z0-9._:/@+\\-]{1,100}")) continue;      // 丢掉不合法的 id（会被界面和后端当作模型名）
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", id);
            String protocol = m.path("protocol").asText("");
            o.put("protocol", protocol.equals("anthropic") || protocol.equals("openai") ? protocol : null);
            o.put("mode", m.path("mode").asText("chat").replaceAll("[^a-z_]", ""));
            o.put("family", clean(m.path("family").asText("")));
            o.put("ownedBy", clean(m.path("owned_by").asText("")));
            o.put("contextWindow", m.path("context_window").asLong(0));
            out.add(o);
            if (out.size() >= MAX_MODELS) break;
        }
        return out;
    }

    private static String clean(String s) { return s.replaceAll("[^A-Za-z0-9._:/@+\\- ]", "").substring(0, Math.min(60, s.replaceAll("[^A-Za-z0-9._:/@+\\- ]", "").length())); }
}
