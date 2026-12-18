package cn.callfans.admin.lite.team;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 成员端（被邀请的一方）：保存加入的主机、当前启用的主机（数据请求转发到它），以及带证书指纹校验的 HTTPS 客户端。
 * <p>
 * 主机地址与证书指纹来自邀请串；每次连主机都校验证书 DER 的 SHA-256 与邀请串里的一致，防止中间人。
 * 成员令牌只存本机 SQLite（{@code lite_team_host.member_token}），接口不回显。
 */
@Service
public class LiteTeamHostService {
    private static final Logger log = LoggerFactory.getLogger(LiteTeamHostService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Duration CONNECT = Duration.ofSeconds(4);

    public record Host(long id, Long teamId, String teamName, String hostUrl, String fingerprint, String memberToken,
                       String permission, Long localUserId, boolean active, String status, long createdAt) { }

    private final JdbcTemplate jdbc;
    /** local_user_id → 当前启用的主机（内存镜像，转发过滤器每个请求都会读） */
    private final Map<Long, Host> activeByUser = new ConcurrentHashMap<>();
    private final Map<String, HttpClient> clients = new ConcurrentHashMap<>();

    public LiteTeamHostService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostConstruct
    void load() {
        activeByUser.clear();
        try {
            for (Host h : queryRows("SELECT id, team_id, team_name, host_url, host_fingerprint, member_token, permission, local_user_id, active, status, created_at FROM lite_team_host WHERE active = 1 AND status = 'active'")) {
                if (h.localUserId() != null) activeByUser.put(h.localUserId(), h);
            }
        } catch (Exception e) {
            // 新库迁移前表不存在：当作没有
        }
    }

    public Host activeFor(Long userId) {
        return userId == null ? null : activeByUser.get(userId);
    }

    /**
     * 不带登录态的请求（图片 / 下载等浏览器直接发的 GET）：本机只有一台启用的主机时用它，
     * 多台时返回 null（不猜，避免串数据）。
     */
    public Host activeAny() {
        if (activeByUser.isEmpty()) return null;
        Host first = activeByUser.values().iterator().next();
        for (Host h : activeByUser.values()) if (h.id() != first.id()) return null;
        return first;
    }

    /** 当前本机用户加入的主机列表（不含成员令牌）。 */
    public List<Map<String, Object>> list(Long userId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Host h : mine(userId)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", h.id());
            m.put("teamName", h.teamName());
            m.put("hostUrl", h.hostUrl());
            m.put("permission", h.permission());
            m.put("active", h.active());
            m.put("createdAt", h.createdAt());
            out.add(m);
        }
        return out;
    }

    public List<Host> mine(Long userId) {
        if (userId == null) return List.of();
        try {
            return queryRows("SELECT id, team_id, team_name, host_url, host_fingerprint, member_token, permission, local_user_id, active, status, created_at "
                    + "FROM lite_team_host WHERE local_user_id = ? AND status = 'active' ORDER BY id DESC", userId);
        } catch (Exception e) {
            return List.of();
        }
    }

    public Host byId(Long userId, long id) {
        return mine(userId).stream().filter(h -> h.id() == id).findFirst().orElse(null);
    }

    /**
     * 用邀请串加入主机：解析 → 依次尝试邀请串里的主机地址（https + 证书指纹校验）→ 主机校验并消费邀请码 → 保存成员令牌。
     * 加入成功后立即启用（该用户之前启用的主机被停用）。
     */
    public Map<String, Object> join(Long userId, String inviteStr, String name, String username, String realm) {
        LiteTeamCodec.Invite inv = LiteTeamCodec.decode(inviteStr);
        HttpClient client = client(inv.fingerprint());
        String body;
        try {
            var node = JSON.createObjectNode();
            node.put("code", inv.code());
            node.put("name", name == null ? "" : name);
            node.put("username", username == null ? "" : username);
            node.put("realm", realm == null ? "" : realm);
            body = JSON.writeValueAsString(node);
        } catch (Exception e) {
            throw new IllegalStateException("无法生成加入请求");
        }
        String lastError = null;
        for (String url : inv.urls()) {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(url + "/team/join"))
                        .timeout(Duration.ofSeconds(8)).header("Content-Type", "application/json;charset=UTF-8")
                        .POST(HttpRequest.BodyPublishers.ofString(body)).build();
                HttpResponse<String> r = client.send(req, HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() == 200) {
                    JsonNode j = JSON.readTree(r.body());
                    String token = j.path("token").asText("");
                    if (token.isEmpty()) throw new IllegalStateException("主机返回的数据不完整");
                    long now = System.currentTimeMillis();
                    jdbc.update("UPDATE lite_team_host SET active = 0 WHERE local_user_id = ?", userId);
                    jdbc.update("INSERT INTO lite_team_host (team_id, team_name, host_url, host_fingerprint, member_token, permission, local_user_id, active, status, created_at, last_seen_at) "
                                    + "VALUES (?,?,?,?,?,?,?, 1, 'active', ?, ?)",
                            j.path("teamId").asLong(), trim(j.path("teamName").asText(inv.teamName()), 100), url, inv.fingerprint(),
                            token, LiteTeamRules.normalizePermission(j.path("permission").asText("operate")), userId, now, now);
                    load();
                    log.info("已加入主机团队「{}」（{}）", j.path("teamName").asText(inv.teamName()), url);
                    return list(userId).isEmpty() ? Map.of() : list(userId).get(0);
                }
                if (r.statusCode() == 400 || r.statusCode() == 403 || r.statusCode() == 409 || r.statusCode() == 410) {
                    String msg = null;
                    try { msg = JSON.readTree(r.body()).path("msg").asText(null); } catch (Exception ignored) { }
                    throw new IllegalArgumentException(msg == null || msg.isBlank() ? "主机拒绝了加入请求（邀请码可能无效或已过期）" : msg);
                }
                lastError = "主机返回 " + r.statusCode();
            } catch (IllegalArgumentException e) {
                throw e;
            } catch (Exception e) {
                lastError = e.getClass().getSimpleName();
            }
        }
        throw new IllegalStateException("连不上主机（" + (lastError == null ? "无可用地址" : lastError) + "）：请确认和主机在同一局域网、主机 Lite 正在运行且已开启团队共享");
    }

    /** 切换到某台主机：后续数据请求转发到它。 */
    public void activate(Long userId, long id) {
        Host h = byId(userId, id);
        if (h == null) throw new IllegalArgumentException("没有这台主机的连接记录");
        jdbc.update("UPDATE lite_team_host SET active = 0 WHERE local_user_id = ?", userId);
        jdbc.update("UPDATE lite_team_host SET active = 1, last_seen_at = ? WHERE id = ?", System.currentTimeMillis(), id);
        load();
    }

    /** 退出主机模式（回到本机数据）；不删除连接记录。 */
    public void deactivate(Long userId) {
        jdbc.update("UPDATE lite_team_host SET active = 0 WHERE local_user_id = ?", userId);
        load();
    }

    /** 移除一台已加入的主机：尽力通知主机退出（吊销令牌），再删本机记录。 */
    public void remove(Long userId, long id) {
        Host h = byId(userId, id);
        if (h == null) return;
        try {
            HttpClient c = client(h.fingerprint());
            HttpRequest req = HttpRequest.newBuilder(URI.create(h.hostUrl() + "/team/leave"))
                    .timeout(Duration.ofSeconds(4)).header("X-Team-Token", h.memberToken())
                    .POST(HttpRequest.BodyPublishers.noBody()).build();
            c.send(req, HttpResponse.BodyHandlers.discarding());
        } catch (Exception e) {
            log.debug("通知主机退出失败（主机可能不在线）：{}", e.getClass().getSimpleName());
        }
        jdbc.update("DELETE FROM lite_team_host WHERE id = ? AND local_user_id = ?", id, userId);
        load();
    }

    /** 主机是否在线（短超时探活）。 */
    public boolean ping(Host h) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(h.hostUrl() + "/team/ping"))
                    .timeout(Duration.ofSeconds(2)).GET().build();
            HttpResponse<Void> r = client(h.fingerprint()).send(req, HttpResponse.BodyHandlers.discarding());
            return r.statusCode() == 200;
        } catch (Exception e) {
            return false;
        }
    }

    /** 成员端连接主机（以及探活 / 退出）用的 HttpClient：校验证书 DER 的 SHA-256 == 指纹。 */
    public HttpClient client(String fingerprint) {
        String fp = fingerprint == null ? "" : fingerprint.toLowerCase();
        return clients.computeIfAbsent(fp, LiteTeamHostService::buildPinnedClient);
    }

    public static HttpClient buildPinnedClient(String fp) {
        try {
            TrustManager tm = new X509TrustManager() {
                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                    if (chain == null || chain.length == 0) throw new CertificateException("主机没有提供证书");
                    String actual = LiteTeamCodec.sha256Hex(chain[0].getEncoded());
                    if (!actual.equalsIgnoreCase(fp)) throw new CertificateException("主机证书指纹不匹配（可能不是原来的主机）");
                }
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                    throw new CertificateException("不支持");
                }
                @Override
                public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            };
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, new TrustManager[]{tm}, new SecureRandom());
            return HttpClient.newBuilder().sslContext(sc).connectTimeout(CONNECT).build();
        } catch (Exception e) {
            throw new IllegalStateException("初始化主机连接失败");
        }
    }

    private List<Host> queryRows(String sql, Object... args) {
        return jdbc.query(sql, (rs, i) -> {
            Object teamId = rs.getObject(2), local = rs.getObject(8);
            return new Host(rs.getLong(1), teamId == null ? null : ((Number) teamId).longValue(), rs.getString(3), rs.getString(4),
                    rs.getString(5), rs.getString(6), rs.getString(7), local == null ? null : ((Number) local).longValue(),
                    rs.getInt(9) == 1, rs.getString(10), rs.getLong(11));
        }, args);
    }

    private static String trim(String s, int max) {
        if (s == null) return null;
        String v = s.trim();
        return v.length() > max ? v.substring(0, max) : v;
    }
}
