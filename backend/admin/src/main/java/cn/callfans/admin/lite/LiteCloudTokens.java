package cn.callfans.admin.lite;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.annotation.PostConstruct;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 企业账号的平台令牌（供 Lite 反代平台接口用）。
 * <ul>
 *   <li>access token 只放内存，过期前不落盘；</li>
 *   <li>refresh token 落 {@code ~/.callfans/config/cloud-token.json}（权限 0600），用来在后台换新 access token；</li>
 *   <li>换不到就抛 {@link Reauth}，页面提示重新登录；不把令牌写日志。</li>
 * </ul>
 */
@Component
public class LiteCloudTokens {
    private static final Logger log = LoggerFactory.getLogger(LiteCloudTokens.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    @Value("${callfans.home:${user.home}/.callfans}") private String homeDir;
    // 个人（consumer）与企业（business）两套客户端；令牌按登录时的门户保存和续期
    @Value("${callfans.lite.cloud.issuer:https://sso.callfansai.com/realms/consumer}") private String consumerIssuer;
    @Value("${callfans.lite.cloud.client-id:callfans-lite-desktop}") private String consumerClientId;
    @Value("${callfans.lite.cloud.business.issuer:https://sso.callfansai.com/realms/business}") private String businessIssuer;
    @Value("${callfans.lite.cloud.business.client-id:callfans-lite-business}") private String businessClientId;

    private String issuerOf(String realmId) {
        return "business".equals(realmId) ? businessIssuer : consumerIssuer;
    }

    private String clientOf(String realmId) {
        return "business".equals(realmId) ? businessClientId : consumerClientId;
    }

    public static final class Reauth extends RuntimeException {
        public Reauth(String msg) { super(msg); }
    }

    private volatile String accessToken;
    private volatile long accessExpireAt;
    private volatile String realm;
    private volatile String refreshToken;

    private Path file() {
        return Path.of(homeDir, "config", "cloud-token.json");
    }

    /** 登录成功后调用：记住 access（内存）和 refresh（0600 文件） */
    /** 应用重启后本机会话还在（页面不用重新登录），但内存里没有令牌：有 refresh token 文件就恢复成企业身份，用的时候再续期 */
    @PostConstruct
    void restore() {
        try {
            JsonNode j = JSON.readTree(Files.readString(file()));
            String rt = j.path("refreshToken").asText("");
            String savedRealm = j.path("realm").asText("business");
            if (rt != null && !rt.isBlank()) {
                this.refreshToken = rt;
                this.realm = "business".equals(savedRealm) ? "business" : "consumer";
                log.info("检测到平台令牌（refresh，{}），按 {} 身份处理", rt.length() > 0 ? "已保存" : "", this.realm);
            }
        } catch (Exception ignored) { /* 没有令牌文件 */ }
    }

    public synchronized void store(String realmId, JsonNode tokenResponse) {
        this.realm = realmId;
        this.accessToken = tokenResponse.path("access_token").asText("");
        long expiresIn = tokenResponse.path("expires_in").asLong(300);
        this.accessExpireAt = System.currentTimeMillis() + Math.max(30, expiresIn - 30) * 1000L;
        String refresh = tokenResponse.path("refresh_token").asText("");
        if (!refresh.isBlank()) {
            this.refreshToken = refresh;
            save(refresh);
        }
        log.info("平台令牌已更新：realm={}，access 有效期 {}s", realmId, expiresIn);
    }

    /** 当前是不是企业账号登录（分配相关功能只对企业账号开放） */
    public boolean isBusiness() {
        return "business".equals(realm);
    }

    /** 有没有可用的平台令牌（个人、企业账号登录后都有；AI 等平台能力用它） */
    public boolean hasToken() {
        return realm != null && (!accessTokenIsBlank() || refreshToken != null);
    }

    private boolean accessTokenIsBlank() {
        String cur = accessToken;
        return cur == null || cur.isBlank();
    }

    public String accessToken() {
        String cur = accessToken;
        if (cur != null && !cur.isBlank() && System.currentTimeMillis() < accessExpireAt) return cur;
        return refresh();
    }

    private synchronized String refresh() {
        String refresh = refreshToken != null ? refreshToken : load();
        if (refresh == null || refresh.isBlank()) throw new Reauth("平台登录已过期，请重新登录");
        this.refreshToken = refresh;
        try {
            String form = "grant_type=refresh_token&client_id=" + enc(clientOf(realm)) + "&refresh_token=" + enc(refresh);
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(issuerOf(realm) + "/protocol/openid-connect/token"))
                            .header("Content-Type", "application/x-www-form-urlencoded").timeout(Duration.ofSeconds(15))
                            .POST(HttpRequest.BodyPublishers.ofString(form)).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 200) {
                log.warn("刷新平台令牌失败：HTTP {}", r.statusCode());
                throw new Reauth("平台登录已过期，请重新登录");
            }
            JsonNode tok = JSON.readTree(r.body());
            store(realm == null ? "business" : realm, tok);
            return accessToken;
        } catch (Reauth e) {
            throw e;
        } catch (Exception e) {
            log.warn("刷新平台令牌异常：{}", e.getClass().getSimpleName());
            throw new Reauth("平台登录已过期，请重新登录");
        }
    }

    private void save(String refresh) {
        try {
            Path f = file();
            Files.createDirectories(f.getParent());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("realm", realm == null ? "business" : realm);
            m.put("refreshToken", refresh);
            m.put("updatedAt", System.currentTimeMillis());
            Files.writeString(f, JSON.writeValueAsString(m));
            try {
                Files.setPosixFilePermissions(f, PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException ignored) {
                // Windows：目录 ACL 已足够
            }
        } catch (Exception e) {
            log.warn("保存平台令牌失败：{}", e.getClass().getSimpleName());
        }
    }

    private String load() {
        try {
            JsonNode j = JSON.readTree(Files.readString(file()));
            return j.path("refreshToken").asText("");
        } catch (Exception e) {
            return "";
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
