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
    private final String catalogUrl;
    private final String accessibleUrl;
    private volatile List<Map<String, Object>> cachedCatalog;
    private volatile long cachedCatalogAt;
    private volatile String accessKeyHash;
    private volatile List<String> cachedAccessible = List.of();
    private volatile long cachedAccessibleAt;

    public ModelCatalog() { this(CallFansAi.MODELS_URL, CallFansAi.API_BASE + "/models"); }

    /** 测试用：可替换模型目录 / 当前 key 可用模型列表地址。 */
    ModelCatalog(String catalogUrl, String accessibleUrl) {
        this.catalogUrl = catalogUrl;
        this.accessibleUrl = accessibleUrl;
    }

    public List<Map<String, Object>> fetch() {
        try {
            HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create(catalogUrl)).timeout(Duration.ofSeconds(10))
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

    /** 公开模型目录（缓存 10 分钟），返回 模型 id -> mode。 */
    public Map<String, String> modelModes() {
        long now = System.currentTimeMillis();
        List<Map<String, Object>> list = cachedCatalog;
        if (list == null || now - cachedCatalogAt > 10 * 60_000L) {
            synchronized (this) {
                list = cachedCatalog;
                if (list == null || now - cachedCatalogAt > 10 * 60_000L) {
                    try { list = fetch(); } catch (RuntimeException e) { list = List.of(); }
                    cachedCatalog = list;
                    cachedCatalogAt = now;
                }
            }
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map<String, Object> m : list) {
            Object id = m.get("id"), mode = m.get("mode");
            if (id != null && mode != null) out.put(String.valueOf(id), String.valueOf(mode));
        }
        return out;
    }

    /** 用当前 API key 查询它实际可用的模型 id（缓存 5 分钟）；查询失败返回空列表，由调用方决定是否回退。 */
    public List<String> accessibleModels(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) return List.of();
        String h = hash(apiKey);
        long now = System.currentTimeMillis();
        if (h.equals(accessKeyHash) && now - cachedAccessibleAt <= 5 * 60_000L) return cachedAccessible;
        synchronized (this) {
            if (h.equals(accessKeyHash) && now - cachedAccessibleAt <= 5 * 60_000L) return cachedAccessible;
            List<String> out = new ArrayList<>();
            try {
                HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create(accessibleUrl)).timeout(Duration.ofSeconds(10))
                        .header("Authorization", "Bearer " + apiKey).header("Accept", "application/json").GET().build(),
                        HttpResponse.BodyHandlers.ofByteArray());
                if (r.statusCode() == 200 && r.body().length < 4_000_000) {
                    JsonNode root = JSON.readTree(r.body());
                    for (JsonNode m : root.path("data")) {
                        String id = m.path("id").asText("");
                        if (id.matches("[A-Za-z0-9._:/@+\\-]{1,100}")) out.add(id);
                    }
                }
            } catch (Exception ignored) {
                // 拿不到可用模型列表时不阻塞主流程，调用方会回退到已有配置或给出提示
            }
            cachedAccessible = List.copyOf(out);
            accessKeyHash = h;
            cachedAccessibleAt = now;
            return cachedAccessible;
        }
    }

    private static String hash(String s) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception e) { return Integer.toHexString(s.hashCode()); }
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
