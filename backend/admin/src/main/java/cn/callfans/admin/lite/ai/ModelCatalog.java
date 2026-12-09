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

/** CallFans AI 的模型目录（公开接口，带 protocol / mode 分类，不需要 API key）。 */
public class ModelCatalog {
    private static final ObjectMapper JSON = new ObjectMapper();
    static final int MAX_MODELS = 500;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).followRedirects(HttpClient.Redirect.NORMAL).build();

    public List<Map<String, Object>> fetch() {
        try {
            HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create(CallFansAi.MODELS_URL)).timeout(Duration.ofSeconds(10))
                    .header("Accept", "application/json").GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            if (r.statusCode() != 200 || r.body().length > 4_000_000) throw new BusinessException("获取模型列表失败（HTTP " + r.statusCode() + "），请稍后重试");
            List<Map<String, Object>> out = parse(JSON.readTree(r.body()));
            if (out.isEmpty()) throw new BusinessException("模型列表为空，请稍后重试");
            return out;
        } catch (java.io.IOException e) {
            throw new BusinessException("连不上模型服务，请检查网络后重试");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException("请求被中断");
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

    private static String clean(String s) {
        String c = s.replaceAll("[^A-Za-z0-9._:/@+\\- ]", "");
        return c.substring(0, Math.min(60, c.length()));
    }
}
