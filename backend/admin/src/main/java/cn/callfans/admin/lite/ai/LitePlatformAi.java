package cn.callfans.admin.lite.ai;

import cn.callfans.admin.lite.LiteCloudTokens;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 企业版的平台模型目录（方案 A）：企业账号登录后，模型列表来自 OneCloud
 * {@code GET /api/v1/workspace/me/models}，请求网关时用登录令牌代替固定 API Key
 * （前提：平台在 LiteLLM 网关打开 {@code enable_jwt_auth}）。
 * <p>
 * 拿不到（未登录企业账号、平台不可用）就返回 null，调用方退回"本地配置模型"的老逻辑。
 */
@Component
public class LitePlatformAi {
    private static final Logger log = LoggerFactory.getLogger(LitePlatformAi.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final long CACHE_MS = 10 * 60_000L;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final LiteCloudTokens tokens;

    @Value("${callfans.lite.cloud.business.api-base:https://console.callfansai.com/api/v1}")
    private String apiBase;

    private volatile List<String> models;
    private volatile long cachedAt;

    public LitePlatformAi(LiteCloudTokens tokens) {
        this.tokens = tokens;
    }

    /** 登录了平台账号（个人或企业）就有令牌，都可以用平台模型 */
    public boolean available() {
        return tokens != null && tokens.hasToken();
    }

    /** 当前账号可用的模型 id 列表（10 分钟缓存） */
    public List<String> models() {
        List<String> c = models;
        if (c != null && System.currentTimeMillis() - cachedAt < CACHE_MS) return c;
        if (!available()) return List.of();
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(apiBase.replaceAll("/+$", "") + "/workspace/me/models"))
                            .timeout(Duration.ofSeconds(20))
                            .header("Authorization", "Bearer " + tokens.accessToken())
                            .header("Accept", "application/json").GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 200) {
                log.info("平台模型目录返回 HTTP {}", r.statusCode());
                return List.of();
            }
            JsonNode root = JSON.readTree(r.body());
            JsonNode arr = root.isArray() ? root : root.path("data");
            List<String> out = new ArrayList<>();
            for (JsonNode n : arr) {
                String id = n.path("id").asText("");
                if (!id.isBlank()) out.add(id);
            }
            models = out;
            cachedAt = System.currentTimeMillis();
            log.info("平台模型目录：{} 个（{}）", out.size(), out.isEmpty() ? "" : out.get(0));
            return out;
        } catch (LiteCloudTokens.Reauth e) {
            throw e;
        } catch (Exception e) {
            log.info("平台模型目录获取失败：{}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    /** 默认挑一个模型：优先 deepseek（便宜、够用），否则第一个 */
    public String pickModel() {
        List<String> list = models();
        if (list.isEmpty()) return null;
        for (String id : list) if (id.toLowerCase().contains("deepseek")) return id;
        return list.get(0);
    }
}
