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
    @Value("${callfans.lite.cloud.business.issuer:https://sso.callfansai.com/realms/business}") private String issuer;
    @Value("${callfans.lite.cloud.business.client-id:callfans-lite-business}") private String clientId;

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
        String rt = load();
        if (rt != null && !rt.isBlank()) {
            this.refreshToken = rt;
            this.realm = "business";
            log.info("检测到企业平台令牌（refresh），按企业身份处理");
        }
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

    /** 切回个人账号时清掉企业令牌（个人不参与分配） */
    public synchronized void forget() {
        this.realm = null;
        this.accessToken = null;
        this.accessExpireAt = 0;
        this.refreshToken = null;
        try { Files.deleteIfExists(file()); } catch (Exception ignored) { }
    }

    /** 当前是不是企业账号登录（个人账号没有平台令牌，也不做分配） */
    public boolean isBusiness() {
        return "business".equals(realm);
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
            String form = "grant_type=refresh_token&client_id=" + enc(clientId) + "&refresh_token=" + enc(refresh);
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(issuer + "/protocol/openid-connect/token"))
                            .header("Content-Type", "application/x-www-form-urlencoded").timeout(Duration.ofSeconds(15))
                            .POST(HttpRequest.BodyPublishers.ofString(form)).build(),
                    HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() != 200) {
                log.warn("刷新平台令牌失败：HTTP {}", r.statusCode());
                throw new Reauth("平台登录已过期，请重新登录");
            }
            JsonNode tok = JSON.readTree(r.body());
            store("business", tok);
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
            m.put("realm", "business");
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
