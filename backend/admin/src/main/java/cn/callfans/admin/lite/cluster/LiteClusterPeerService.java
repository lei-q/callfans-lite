package cn.callfans.admin.lite.cluster;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 集群对等节点注册与鉴权。
 * <p>握手时双向交换令牌：本节点保存 {@code token_out}（调对端时放在 X-Cluster-Token）与
 * {@code token_in_hash}（对端调本节点时校验用的 SHA-256）。明文令牌只在本机 SQLite，任何 API 不回显。
 */
@Service
public class LiteClusterPeerService {
    private static final Logger log = LoggerFactory.getLogger(LiteClusterPeerService.class);
    private static final ObjectMapper JSON = LiteClusterCodec.json();
    private static final long DEFAULT_INVITE_HOURS = 24;
    private static final long MAX_INVITE_HOURS = 168;
    private static final long SEEN_THROTTLE_MS = 60_000L;

    public record Peer(long id, String nodeId, String name, String baseUrl, String fingerprint, String tokenOut,
                       String permission, String status, boolean online, Long lastSeenAt, Integer latencyMs,
                       Long remoteDeviceVersion, String remoteDeviceHash, long joinedAt) {
        public Peer withOnline(boolean value) {
            return new Peer(id, nodeId, name, baseUrl, fingerprint, tokenOut, permission, status, value, lastSeenAt,
                    latencyMs, remoteDeviceVersion, remoteDeviceHash, joinedAt);
        }
    }

    public record InviteView(String code, String invite, long expiresAt, String nodeId, String nodeName,
                             List<String> urls, String fingerprint) { }

    public record HttpResult(int status, String body) {
        public boolean ok() { return status >= 200 && status < 300; }
    }

    private final JdbcTemplate jdbc;
    private final LiteClusterIdentity identity;
    private final LiteClusterServer server;
    private final Map<String, HttpClient> clients = new ConcurrentHashMap<>();
    private final Map<String, Long> lastSeenWrite = new ConcurrentHashMap<>();

    public LiteClusterPeerService(JdbcTemplate jdbc, LiteClusterIdentity identity, LiteClusterServer server) {
        this.jdbc = jdbc;
        this.identity = identity;
        this.server = server;
    }

    public LiteClusterIdentity identity() { return identity; }

    /** 本节点对外的身份信息（节点关闭集群端口时 urls/fingerprint 可能为空）。 */
    public LiteClusterCodec.NodeInfo selfInfo() {
        identity.ensure();
        boolean on = server != null && server.isEnabled();
        List<String> urls = on ? server.urls() : List.of();
        String fp = on ? server.fingerprint() : "";
        return new LiteClusterCodec.NodeInfo(identity.nodeId(), identity.name(), urls, fp == null ? "" : fp);
    }

    // ------------------------------------------------------------------ 邀请

    public synchronized InviteView createInvite(Long userId, Long hours) throws Exception {
        identity.ensure();
        if (server == null) throw new IllegalStateException("集群服务不可用");
        server.enable();
        LiteClusterCodec.NodeInfo self = selfInfo();
        long h = hours == null || hours <= 0 ? DEFAULT_INVITE_HOURS : Math.min(hours, MAX_INVITE_HOURS);
        long now = System.currentTimeMillis();
        long exp = now + h * 3600_000L;
        String code = LiteClusterCodec.randomCode(8);
        jdbc.update("INSERT INTO lite_cluster_invite (code_hash, expires_at, created_by, created_at) VALUES (?,?,?,?)",
                LiteClusterCodec.sha256(code), exp, userId, now);
        String invite = LiteClusterCodec.encode(new LiteClusterCodec.NodeInvite(self.name(), self.nodeId(), code, self.urls(), self.fingerprint()));
        return new InviteView(code, invite, exp, self.nodeId(), self.name(), self.urls(), self.fingerprint());
    }

    /** 服务端：处理对端节点的加入请求（一次性邀请码）。返回本节点身份 + 用于对端调用本节点的令牌。 */
    public Map<String, Object> handleJoin(String code, LiteClusterCodec.NodeInfo joiner, String tokenForPeer) {
        identity.ensure();
        if (code == null || code.isBlank()) throw new IllegalArgumentException("缺少邀请码");
        if (joiner == null) throw new IllegalArgumentException("缺少节点信息");
        if (joiner.nodeId().equals(identity.nodeId())) throw new IllegalArgumentException("不能加入本节点");
        if (tokenForPeer == null || tokenForPeer.length() < 20) throw new IllegalArgumentException("缺少对端令牌");
        String hash = LiteClusterCodec.sha256(code.trim());
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, expires_at, used_at FROM lite_cluster_invite WHERE code_hash = ? ORDER BY id DESC LIMIT 1", hash);
        if (rows.isEmpty()) throw new IllegalArgumentException("邀请码无效，请让对方节点重新生成");
        Map<String, Object> row = rows.get(0);
        long now = System.currentTimeMillis();
        if (row.get("used_at") != null) throw new IllegalArgumentException("邀请码已被使用，请让对方节点重新生成");
        long exp = ((Number) row.get("expires_at")).longValue();
        if (exp < now) throw new IllegalArgumentException("邀请码已过期，请让对方节点重新生成");
        long inviteId = ((Number) row.get("id")).longValue();
        int used = jdbc.update("UPDATE lite_cluster_invite SET used_at = ?, used_by_node = ? WHERE id = ? AND used_at IS NULL",
                now, joiner.nodeId(), inviteId);
        if (used != 1) throw new IllegalArgumentException("邀请码已被使用，请让对方节点重新生成");
        String tokenReturned = LiteClusterCodec.randomToken();
        upsertPeer(joiner, tokenForPeer, tokenReturned, "operate", true);
        LiteClusterCodec.NodeInfo self = selfInfo();
        log.info("集群节点已注册：{}（{}），来自 {}", joiner.name(), joiner.nodeId(), joiner.urls());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("node", LiteClusterCodec.nodeJson(self));
        out.put("token", tokenReturned);
        out.put("permission", "operate");
        return out;
    }

    /** 发起端：用邀请串加入一个节点（握手成功后在本机保存 peer）。 */
    public Map<String, Object> join(String inviteStr) {
        identity.ensure();
        LiteClusterCodec.NodeInvite inv = LiteClusterCodec.decode(inviteStr);
        if (inv.nodeId().equals(identity.nodeId())) throw new IllegalArgumentException("不能加入本节点");
        String tokenForPeer = LiteClusterCodec.randomToken();   // 对端调本节点时用
        LiteClusterCodec.NodeInfo self = selfInfo();
        ObjectNode req = JSON.createObjectNode();
        req.put("code", inv.code());
        req.set("node", LiteClusterCodec.nodeJson(self));
        req.put("tokenForPeer", tokenForPeer);
        String body;
        try { body = JSON.writeValueAsString(req); } catch (Exception e) { throw new IllegalStateException("无法生成加入请求"); }
        String lastError = null;
        for (String url : inv.urls()) {
            try {
                HttpResult r = callUrl(url, inv.fingerprint(), "POST", "/team/cluster/join", body, null, 8);
                if (r.status() == 200) {
                    JsonNode j = JSON.readTree(r.body());
                    String token = j.path("token").asText("");
                    LiteClusterCodec.NodeInfo peerInfo = LiteClusterCodec.nodeInfo(j.path("node"));
                    if (token.isEmpty()) throw new IllegalStateException("对端节点返回的数据不完整");
                    if (peerInfo == null) peerInfo = new LiteClusterCodec.NodeInfo(inv.nodeId(), inv.nodeName(), List.of(url), inv.fingerprint());
                    String permission = normalizePermission(j.path("permission").asText("operate"));
                    upsertPeerRaw(inv.nodeId(), peerInfo.name(), url, inv.fingerprint(), token, LiteClusterCodec.sha256(tokenForPeer), permission, true);
                    log.info("已加入集群节点「{}」（{}）", peerInfo.name(), url);
                    return view(byNodeId(inv.nodeId()));
                }
                if (r.status() >= 400 && r.status() < 500) {
                    String msg = null;
                    try { msg = JSON.readTree(r.body()).path("msg").asText(null); } catch (Exception ignored) { }
                    throw new IllegalArgumentException(msg == null || msg.isBlank() ? "对端节点拒绝了加入请求（邀请码可能无效或已过期）" : msg);
                }
                lastError = "对端返回 " + r.status();
            } catch (IllegalArgumentException e) {
                throw e;
            } catch (Exception e) {
                lastError = e.getClass().getSimpleName();
            }
        }
        throw new IllegalStateException("连不上对端节点（" + (lastError == null ? "无可用地址" : lastError) + "）：请确认在同一局域网且对端 Lite 正在运行");
    }

    /** 服务端：对端退出/移除。 */
    public void leave(String token) {
        if (token == null || token.isBlank()) return;
        jdbc.update("UPDATE lite_cluster_peer SET status = 'left', online = 0, updated_at = ? WHERE token_in_hash = ? AND status = 'active'",
                System.currentTimeMillis(), LiteClusterCodec.sha256(token));
    }

    /** 本机移除节点：先尽力通知对端，再删本地记录。 */
    public boolean remove(String nodeId) {
        Peer p = byNodeId(nodeId);
        if (p == null) return false;
        try {
            call(p, "POST", "/team/cluster/leave", null, 4);
        } catch (Exception ignored) { }
        jdbc.update("DELETE FROM lite_cluster_peer WHERE node_id = ?", nodeId);
        try { jdbc.update("DELETE FROM lite_cluster_route WHERE owner_node_id = ?", nodeId); } catch (Exception ignored) { }
        return true;
    }

    // ------------------------------------------------------------------ 鉴权

    /** 校验对端请求携带的令牌（X-Cluster-Token），返回 peer；无效返回 null。 */
    public Peer authenticate(String token) {
        if (token == null || token.length() < 20 || token.length() > 200) return null;
        String hash = LiteClusterCodec.sha256(token);
        List<Peer> rows = jdbc.query(
                "SELECT id, node_id, name, base_url, fingerprint, token_out, permission, status, online, last_seen_at, latency_ms, remote_device_version, remote_device_hash, joined_at "
                        + "FROM lite_cluster_peer WHERE token_in_hash = ? AND status = 'active' LIMIT 1",
                (rs, i) -> map(rs), hash);
        if (rows.isEmpty()) return null;
        Peer p = rows.get(0);
        long now = System.currentTimeMillis();
        Long last = lastSeenWrite.get(p.nodeId());
        if (last == null || now - last > SEEN_THROTTLE_MS) {
            lastSeenWrite.put(p.nodeId(), now);
            try { jdbc.update("UPDATE lite_cluster_peer SET last_seen_at = ? WHERE node_id = ?", now, p.nodeId()); } catch (Exception ignored) { }
        }
        return p;
    }

    public static boolean methodAllowed(String permission, String method, String deviceSuffix) {
        if (!PERM_VIEW.equals(normalizePermission(permission))) return true;
        String m = method == null ? "" : method.toUpperCase();
        if ("GET".equals(m) || "HEAD".equals(m) || "OPTIONS".equals(m)) return true;
        return "POST".equals(m) && deviceSuffix != null && deviceSuffix.endsWith("/stream-ticket");
    }

    // ------------------------------------------------------------------ 节点表

    public List<Peer> activePeers() {
        try {
            return jdbc.query("SELECT id, node_id, name, base_url, fingerprint, token_out, permission, status, online, last_seen_at, latency_ms, remote_device_version, remote_device_hash, joined_at "
                    + "FROM lite_cluster_peer WHERE status = 'active' ORDER BY COALESCE(latency_ms, 9999), id", (rs, i) -> map(rs));
        } catch (Exception e) { return List.of(); }
    }

    public List<Peer> onlinePeers() {
        List<Peer> out = new ArrayList<>();
        for (Peer p : activePeers()) if (p.online()) out.add(p);
        return out;
    }

    public Peer byNodeId(String nodeId) {
        if (nodeId == null) return null;
        try {
            List<Peer> rows = jdbc.query("SELECT id, node_id, name, base_url, fingerprint, token_out, permission, status, online, last_seen_at, latency_ms, remote_device_version, remote_device_hash, joined_at "
                    + "FROM lite_cluster_peer WHERE node_id = ?", (rs, i) -> map(rs), nodeId);
            return rows.isEmpty() ? null : rows.get(0);
        } catch (Exception e) { return null; }
    }

    public List<Map<String, Object>> listView() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Peer p : activePeers()) out.add(view(p));
        return out;
    }

    public Map<String, Object> view(Peer p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nodeId", p.nodeId());
        m.put("name", p.name());
        m.put("baseUrl", p.baseUrl());
        m.put("fingerprint", p.fingerprint());
        m.put("permission", p.permission());
        m.put("online", p.online());
        m.put("lastSeenAt", p.lastSeenAt());
        m.put("latencyMs", p.latencyMs());
        m.put("joinedAt", p.joinedAt());
        return m;
    }

    public void updatePermission(String nodeId, String permission) {
        String perm = normalizePermission(permission);
        int n = jdbc.update("UPDATE lite_cluster_peer SET permission = ?, updated_at = ? WHERE node_id = ? AND status = 'active'",
                perm, System.currentTimeMillis(), nodeId);
        if (n == 0) throw new IllegalArgumentException("没有这个节点");
    }

    public void markOnline(String nodeId, boolean online, Integer latencyMs, Long remoteDeviceVersion, String remoteDeviceHash) {
        long now = System.currentTimeMillis();
        if (online) {
            jdbc.update("UPDATE lite_cluster_peer SET online = 1, last_seen_at = ?, latency_ms = ?, remote_device_version = COALESCE(?, remote_device_version), remote_device_hash = COALESCE(?, remote_device_hash), updated_at = ? WHERE node_id = ?",
                    now, latencyMs, remoteDeviceVersion, remoteDeviceHash, now, nodeId);
        } else {
            jdbc.update("UPDATE lite_cluster_peer SET online = 0, updated_at = ? WHERE node_id = ?", now, nodeId);
        }
    }

    /** 直连绑定成功后保存对方节点（tokenOut=对方签发给本节点的令牌；tokenForPeer=本节点签发、对方调本节点用的令牌）。 */
    public void upsertFromBind(LiteClusterCodec.NodeInfo other, String tokenOut, String tokenForPeer) {
        upsertPeer(other, tokenOut, tokenForPeer, "operate", true);
    }

    private void upsertPeer(LiteClusterCodec.NodeInfo info, String tokenOut, String tokenForPeer, String permission, boolean online) {
        String name = info.name() == null || info.name().isBlank() ? info.nodeId() : info.name();
        if (name.length() > 80) name = name.substring(0, 80);
        upsertPeerRaw(info.nodeId(), name, info.urls().get(0), info.fingerprint(), tokenOut, LiteClusterCodec.sha256(tokenForPeer),
                normalizePermission(permission), online);
    }

    private void upsertPeerRaw(String nodeId, String name, String baseUrl, String fingerprint, String tokenOut, String tokenInHash,
                               String permission, boolean online) {
        long now = System.currentTimeMillis();
        List<Long> ids = jdbc.query("SELECT id FROM lite_cluster_peer WHERE node_id = ?", (rs, i) -> rs.getLong(1), nodeId);
        if (ids.isEmpty()) {
            jdbc.update("INSERT INTO lite_cluster_peer (node_id, name, base_url, fingerprint, token_out, token_in_hash, permission, status, online, joined_at, updated_at, last_seen_at) "
                            + "VALUES (?,?,?,?,?,?,?, 'active', ?, ?, ?, ?)",
                    nodeId, trim(name, 80), trim(baseUrl, 255), fingerprint, tokenOut, tokenInHash, permission, online ? 1 : 0, now, now, now);
        } else {
            jdbc.update("UPDATE lite_cluster_peer SET name = ?, base_url = ?, fingerprint = ?, token_out = ?, token_in_hash = ?, permission = ?, status = 'active', online = ?, updated_at = ? WHERE node_id = ?",
                    trim(name, 80), trim(baseUrl, 255), fingerprint, tokenOut, tokenInHash, permission, online ? 1 : 0, now, nodeId);
        }
    }

    public static final String PERM_VIEW = "view";
    public static final String PERM_OPERATE = "operate";

    public static String normalizePermission(String p) {
        return PERM_VIEW.equalsIgnoreCase(p == null ? "" : p.trim()) ? PERM_VIEW : PERM_OPERATE;
    }

    /** 固定证书指纹的 HTTPS 客户端：只信任指纹与邀请串一致的节点证书。 */
    public static HttpClient buildPinnedClient(String fp) {
        try {
            TrustManager tm = new X509TrustManager() {
                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                    if (chain == null || chain.length == 0) throw new CertificateException("节点没有提供证书");
                    String actual = LiteClusterCodec.sha256Hex(chain[0].getEncoded());
                    if (!actual.equalsIgnoreCase(fp)) throw new CertificateException("节点证书指纹不匹配（可能不是原来的节点）");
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
            return HttpClient.newBuilder().sslContext(sc).connectTimeout(Duration.ofSeconds(4)).build();
        } catch (Exception e) {
            throw new IllegalStateException("初始化节点连接失败");
        }
    }

    private static String trim(String s, int max) {
        if (s == null) return null;
        String v = s.trim();
        return v.length() > max ? v.substring(0, max) : v;
    }

    private static Peer map(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Peer(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6),
                rs.getString(7), rs.getString(8), rs.getInt(9) == 1,
                rs.getObject(10) == null ? null : ((Number) rs.getObject(10)).longValue(),
                rs.getObject(11) == null ? null : ((Number) rs.getObject(11)).intValue(),
                rs.getObject(12) == null ? null : ((Number) rs.getObject(12)).longValue(),
                rs.getString(13), rs.getLong(14));
    }

    // ------------------------------------------------------------------ HTTP（固定证书指纹）

    public HttpClient client(String fingerprint) {
        String fp = fingerprint == null ? "" : fingerprint.toLowerCase();
        return clients.computeIfAbsent(fp, LiteClusterPeerService::buildPinnedClient);
    }

    public HttpResult call(Peer p, String method, String path, String jsonBody, int timeoutSec) {
        return callWithHeader(p, method, path, jsonBody, null, timeoutSec);
    }

    public HttpResult callWithHeader(Peer p, String method, String path, String jsonBody,
                                     Map<String, String> extraHeaders, int timeoutSec) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(p.baseUrl() + path))
                .timeout(Duration.ofSeconds(Math.max(1, timeoutSec)));
        if (jsonBody != null) {
            b.header("Content-Type", "application/json;charset=UTF-8");
            b.method(method, HttpRequest.BodyPublishers.ofString(jsonBody));
        } else {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        if (p.tokenOut() != null && !p.tokenOut().isBlank()) b.header("X-Cluster-Token", p.tokenOut());
        if (extraHeaders != null) extraHeaders.forEach((k, v) -> { if (v != null) b.header(k, v); });
        try {
            HttpResponse<String> r = client(p.fingerprint()).send(b.build(), HttpResponse.BodyHandlers.ofString());
            return new HttpResult(r.statusCode(), r.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new HttpResult(0, "interrupted");
        } catch (Exception e) {
            return new HttpResult(0, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    public HttpResult callUrl(String baseUrl, String fingerprint, String method, String path, String jsonBody,
                              String clusterToken, int timeoutSec) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(Math.max(1, timeoutSec)));
            if (jsonBody != null) {
                b.header("Content-Type", "application/json;charset=UTF-8");
                b.method(method, HttpRequest.BodyPublishers.ofString(jsonBody));
            } else {
                b.method(method, HttpRequest.BodyPublishers.noBody());
            }
            if (clusterToken != null && !clusterToken.isBlank()) b.header("X-Cluster-Token", clusterToken);
            HttpResponse<String> r = client(fingerprint).send(b.build(), HttpResponse.BodyHandlers.ofString());
            return new HttpResult(r.statusCode(), r.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new HttpResult(0, "interrupted");
        } catch (Exception e) {
            return new HttpResult(0, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    public static ObjectMapper json() { return JSON; }
}
