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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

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
                       Long remoteDeviceVersion, String remoteDeviceHash, long joinedAt,
                       List<String> candidateUrls) {
        public Peer(long id, String nodeId, String name, String baseUrl, String fingerprint, String tokenOut,
                    String permission, String status, boolean online, Long lastSeenAt, Integer latencyMs,
                    Long remoteDeviceVersion, String remoteDeviceHash, long joinedAt) {
            this(id, nodeId, name, baseUrl, fingerprint, tokenOut, permission, status, online, lastSeenAt,
                    latencyMs, remoteDeviceVersion, remoteDeviceHash, joinedAt,
                    baseUrl == null || baseUrl.isBlank() ? List.of() : List.of(baseUrl));
        }

        public Peer {
            candidateUrls = candidateUrls == null || candidateUrls.isEmpty()
                    ? (baseUrl == null || baseUrl.isBlank() ? List.of() : List.of(baseUrl))
                    : List.copyOf(candidateUrls);
        }

        public Peer withOnline(boolean value) {
            return new Peer(id, nodeId, name, baseUrl, fingerprint, tokenOut, permission, status, value, lastSeenAt,
                    latencyMs, remoteDeviceVersion, remoteDeviceHash, joinedAt, candidateUrls);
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
        identity.setEnabled(true);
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
        identity.setEnabled(true);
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
        // 加入前先开启本机集群端口：请求里要带上本节点的地址和证书指纹，对端以后还要回调本节点做心跳/设备转发
        if (server == null) throw new IllegalStateException("集群服务不可用");
        try {
            server.enable();
            identity.setEnabled(true);
        } catch (Exception e) {
            throw new IllegalStateException("无法开启本节点集群端口：" + e.getMessage(), e);
        }
        LiteClusterCodec.NodeInfo self = selfInfo();
        if (self.urls().isEmpty() || self.fingerprint().isBlank()) {
            throw new IllegalStateException("本节点集群端口未开启，无法提供节点信息");
        }
        String tokenForPeer = LiteClusterCodec.randomToken();   // 对端调本节点时用
        ObjectNode req = JSON.createObjectNode();
        req.put("code", inv.code());
        req.set("node", LiteClusterCodec.nodeJson(self));
        req.put("tokenForPeer", tokenForPeer);
        String body;
        try { body = JSON.writeValueAsString(req); } catch (Exception e) { throw new IllegalStateException("无法生成加入请求"); }
        String lastError = null;
        List<String> inviteUrls = orderCandidateUrls(inv.urls());
        // 邀请方可能同时通告 Docker 网桥等不可达地址：先并行探测出可达地址，优先从它开始加入
        String preferred = inviteUrls.isEmpty() ? null : pickReachableUrl(inviteUrls, inv.fingerprint());
        List<String> tryOrder = new ArrayList<>();
        if (preferred != null) tryOrder.add(preferred);
        for (String u : inviteUrls) if (preferred == null || !u.equals(preferred)) tryOrder.add(u);
        for (String url : tryOrder) {
            try {
                HttpResult r = callUrl(url, inv.fingerprint(), "POST", "/team/cluster/join", body, null, 8);
                if (r.status() == 200) {
                    JsonNode j = JSON.readTree(r.body());
                    String token = j.path("token").asText("");
                    LiteClusterCodec.NodeInfo peerInfo = LiteClusterCodec.nodeInfo(j.path("node"));
                    if (token.isEmpty()) throw new IllegalStateException("对端节点返回的数据不完整");
                    if (peerInfo == null) peerInfo = new LiteClusterCodec.NodeInfo(inv.nodeId(), inv.nodeName(), List.of(url), inv.fingerprint());
                    String permission = normalizePermission(j.path("permission").asText("operate"));
                    List<String> candidates = new ArrayList<>();
                    candidates.add(url);
                    if (inv.urls() != null) candidates.addAll(inv.urls());
                    upsertPeerRaw(inv.nodeId(), peerInfo.name(), url, inv.fingerprint(), token, LiteClusterCodec.sha256(tokenForPeer),
                            permission, true, orderCandidateUrls(candidates));
                    log.info("已加入集群节点「{}」（{}）", peerInfo.name(), url);
                    return view(byNodeId(inv.nodeId()));
                }
                if (r.status() >= 400 && r.status() < 500) {
                    String msg = null;
                    try { msg = JSON.readTree(r.body()).path("msg").asText(null); } catch (Exception ignored) { }
                    throw new IllegalArgumentException(msg == null || msg.isBlank() ? "对端节点拒绝了加入请求（邀请码可能无效或已过期）" : msg);
                }
                String detail = r.body() == null ? "" : r.body().trim();
                if (detail.length() > 160) detail = detail.substring(0, 160);
                lastError = "对端返回 " + r.status() + (detail.isEmpty() ? "" : "（" + detail + "）");
                log.warn("加入集群节点失败（{}）：{}", url, lastError);
            } catch (IllegalArgumentException e) {
                throw e;
            } catch (Exception e) {
                lastError = e.getClass().getSimpleName();
            }
        }
        throw new IllegalStateException("连不上对端节点（" + (lastError == null ? "无可用地址" : lastError) + "）：请确认在同一局域网且对端 Lite 正在运行");
    }

    /** 发起端：手工地址 + 证书指纹 + 邀请码加入节点（无 CFC1 邀请串时使用）。 */
    public Map<String, Object> joinManual(String url, String fingerprint, String code) {
        identity.ensure();
        String u = url == null ? "" : url.trim().replaceAll("/+$", "");
        String fp = fingerprint == null ? "" : fingerprint.trim().toLowerCase(Locale.ROOT);
        String c = code == null ? "" : code.trim();
        if (!u.matches("^https?://[^/\\s]+$")) throw new IllegalArgumentException("节点地址格式应为 http(s)://主机:端口");
        if (!fp.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("证书指纹应为 64 位十六进制 SHA-256");
        if (c.isBlank()) throw new IllegalArgumentException("请填写邀请码");
        if (server == null) throw new IllegalStateException("集群服务不可用");
        try {
            server.enable();
            identity.setEnabled(true);
        } catch (Exception e) {
            throw new IllegalStateException("无法开启本节点集群端口：" + e.getMessage(), e);
        }
        LiteClusterCodec.NodeInfo self = selfInfo();
        if (self.urls().isEmpty() || self.fingerprint().isBlank()) {
            throw new IllegalStateException("本节点集群端口未开启，无法提供节点信息");
        }
        String tokenForPeer = LiteClusterCodec.randomToken();
        ObjectNode req = JSON.createObjectNode();
        req.put("code", c);
        req.set("node", LiteClusterCodec.nodeJson(self));
        req.put("tokenForPeer", tokenForPeer);
        String body;
        try { body = JSON.writeValueAsString(req); } catch (Exception e) { throw new IllegalStateException("无法生成加入请求"); }
        HttpResult r;
        try {
            r = callUrl(u, fp, "POST", "/team/cluster/join", body, null, 8);
        } catch (Exception e) {
            throw new IllegalStateException("连不上对端节点：" + e.getClass().getSimpleName());
        }
        if (r.status() == 200) {
            try {
                JsonNode j = JSON.readTree(r.body());
                String token = j.path("token").asText("");
                LiteClusterCodec.NodeInfo peerInfo = LiteClusterCodec.nodeInfo(j.path("node"));
                if (token.isEmpty() || peerInfo == null) throw new IllegalStateException("对端节点返回的数据不完整");
                String permission = normalizePermission(j.path("permission").asText("operate"));
                upsertPeerRaw(peerInfo.nodeId(), peerInfo.name(), u, fp, token, LiteClusterCodec.sha256(tokenForPeer),
                        permission, true, List.of(u));
                log.info("已手工加入集群节点「{}」（{}）", peerInfo.name(), u);
                return view(byNodeId(peerInfo.nodeId()));
            } catch (IllegalStateException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException("解析对端节点响应失败");
            }
        }
        if (r.status() >= 400 && r.status() < 500) {
            String msg = null;
            try { msg = JSON.readTree(r.body()).path("msg").asText(null); } catch (Exception ignored) { }
            throw new IllegalArgumentException(msg == null || msg.isBlank() ? "对端节点拒绝了加入请求（邀请码可能无效或已过期）" : msg);
        }
        throw new IllegalStateException("对端返回 " + r.status() + "：" + (r.body() == null ? "" : r.body().trim()));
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
                "SELECT id, node_id, name, base_url, fingerprint, token_out, permission, status, online, last_seen_at, latency_ms, remote_device_version, remote_device_hash, joined_at, base_urls "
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
            return jdbc.query("SELECT id, node_id, name, base_url, fingerprint, token_out, permission, status, online, last_seen_at, latency_ms, remote_device_version, remote_device_hash, joined_at, base_urls "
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
            List<Peer> rows = jdbc.query("SELECT id, node_id, name, base_url, fingerprint, token_out, permission, status, online, last_seen_at, latency_ms, remote_device_version, remote_device_hash, joined_at, base_urls "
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
        try {
            Map<String, Object> meta = jdbc.queryForMap("SELECT remote_app_version, last_sync_at, device_scope_all FROM lite_cluster_peer WHERE node_id = ?", p.nodeId());
            m.put("remoteAppVersion", meta.get("remote_app_version"));
            m.put("lastSyncAt", meta.get("last_sync_at"));
            Object scope = meta.get("device_scope_all");
            m.put("deviceScopeAll", scope == null || ((Number) scope).intValue() != 0);
            Integer cnt = jdbc.queryForObject("SELECT COUNT(*) FROM lite_cluster_device_ref WHERE node_id = ?", Integer.class, p.nodeId());
            m.put("deviceCount", cnt == null ? 0 : cnt);
        } catch (Exception ignored) {
            m.put("remoteAppVersion", null);
            m.put("lastSyncAt", null);
            m.put("deviceScopeAll", true);
            m.put("deviceCount", 0);
        }
        return m;
    }

    /** 记录对端心跳上报的 App 版本（用于节点面板提示版本不一致）。 */
    public void markRemoteMeta(String nodeId, String appVersion) {
        if (nodeId == null || nodeId.isBlank()) return;
        try {
            if (appVersion != null && !appVersion.isBlank()) {
                jdbc.update("UPDATE lite_cluster_peer SET remote_app_version = ?, updated_at = ? WHERE node_id = ?",
                        trim(appVersion, 32), System.currentTimeMillis(), nodeId);
            }
        } catch (Exception ignored) { }
    }

    /** 记录一次共享设备快照同步成功的时间。 */
    public void markSynced(String nodeId) {
        if (nodeId == null || nodeId.isBlank()) return;
        try {
            jdbc.update("UPDATE lite_cluster_peer SET last_sync_at = ?, updated_at = ? WHERE node_id = ?",
                    System.currentTimeMillis(), System.currentTimeMillis(), nodeId);
        } catch (Exception ignored) { }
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
        String permission = PERM_OPERATE;
        try {
            List<Map<String, Object>> existing = jdbc.queryForList(
                    "SELECT permission, fingerprint FROM lite_cluster_peer WHERE node_id = ?", other.nodeId());
            if (!existing.isEmpty()) {
                String savedFp = existing.get(0).get("fingerprint") == null ? "" : String.valueOf(existing.get(0).get("fingerprint"));
                String newFp = other.fingerprint() == null ? "" : other.fingerprint();
                if (!savedFp.isBlank() && !newFp.isBlank() && !savedFp.equalsIgnoreCase(newFp)) {
                    throw new IllegalArgumentException("节点证书指纹与已注册节点不一致");
                }
                Object savedPerm = existing.get(0).get("permission");
                if (savedPerm != null && !String.valueOf(savedPerm).isBlank()) {
                    permission = normalizePermission(String.valueOf(savedPerm));
                }
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            log.warn("读取已注册节点 {} 权限失败：{}", other.nodeId(), e.toString());
        }
        upsertPeer(other, tokenOut, tokenForPeer, permission, true);
    }

    private void upsertPeer(LiteClusterCodec.NodeInfo info, String tokenOut, String tokenForPeer, String permission, boolean online) {
        String name = info.name() == null || info.name().isBlank() ? info.nodeId() : info.name();
        if (name.length() > 80) name = name.substring(0, 80);
        List<String> candidates = orderCandidateUrls(info.urls());
        // 对端可能同时通告多块网卡（如 Docker 网桥、虚拟机网卡）：从本节点逐个探测，保存实际可达的地址
        String baseUrl = pickReachableUrl(candidates, info.fingerprint());
        upsertPeerRaw(info.nodeId(), name, baseUrl, info.fingerprint(), tokenOut, LiteClusterCodec.sha256(tokenForPeer),
                normalizePermission(permission), online, candidates);
    }

    private void upsertPeerRaw(String nodeId, String name, String baseUrl, String fingerprint, String tokenOut, String tokenInHash,
                               String permission, boolean online, List<String> candidateUrls) {
        long now = System.currentTimeMillis();
        String urls = candidateUrls == null ? null : String.join("\n", candidateUrls);
        List<Long> ids = jdbc.query("SELECT id FROM lite_cluster_peer WHERE node_id = ?", (rs, i) -> rs.getLong(1), nodeId);
        if (ids.isEmpty()) {
            jdbc.update("INSERT INTO lite_cluster_peer (node_id, name, base_url, base_urls, fingerprint, token_out, token_in_hash, permission, status, online, joined_at, updated_at, last_seen_at) "
                            + "VALUES (?,?,?,?,?,?,?,?, 'active', ?, ?, ?, ?)",
                    nodeId, trim(name, 80), trim(baseUrl, 255), urls, fingerprint, tokenOut, tokenInHash, permission, online ? 1 : 0, now, now, now);
        } else {
            jdbc.update("UPDATE lite_cluster_peer SET name = ?, base_url = ?, base_urls = ?, fingerprint = ?, token_out = ?, token_in_hash = ?, permission = ?, status = 'active', online = ?, updated_at = ? WHERE node_id = ?",
                    trim(name, 80), trim(baseUrl, 255), urls, fingerprint, tokenOut, tokenInHash, permission, online ? 1 : 0, now, nodeId);
        }
    }

    /** 候选地址去重并排序：非回环地址在前（保持对端通告顺序），回环地址放最后。 */
    static List<String> orderCandidateUrls(Collection<String> urls) {
        LinkedHashSet<String> lan = new LinkedHashSet<>(), loopback = new LinkedHashSet<>();
        if (urls != null) {
            for (String raw : urls) {
                if (raw == null) continue;
                String u = raw.trim();
                if (u.isEmpty()) continue;
                if (isLoopbackUrl(u)) loopback.add(u); else lan.add(u);
            }
        }
        List<String> out = new ArrayList<>(lan);
        out.addAll(loopback);
        return out;
    }

    static boolean isLoopbackUrl(String url) {
        try {
            String h = URI.create(url).getHost();
            return "127.0.0.1".equals(h) || "localhost".equalsIgnoreCase(h) || "::1".equals(h) || "[::1]".equals(h);
        } catch (Exception e) { return false; }
    }

    /**
     * 并发探测候选地址（单个请求 2 秒超时），等全部探测结束或达到总超时后，按候选顺序返回第一个可达地址。
     * 不能按顺序逐个等待：前面的 Docker 网桥/VPN 虚拟网卡地址如果超时，会把总时间耗尽，
     * 导致后面明明可达的局域网地址没机会被选中。
     */
    private String firstReachable(List<String> candidates, String fingerprint, String token, long maxWaitMs) {
        if (candidates == null || candidates.isEmpty()) return null;
        if (candidates.size() == 1) {
            String only = candidates.get(0);
            try {
                int status = callUrl(only, fingerprint, "GET", "/team/cluster/heartbeat", null, token, 2).status();
                return token == null ? (status > 0 ? only : null) : (status >= 200 && status < 300 ? only : null);
            } catch (Exception e) {
                return null;
            }
        }
        List<CompletableFuture<Boolean>> probes = new ArrayList<>();
        for (String url : candidates) {
            probes.add(CompletableFuture.supplyAsync(() -> {
                try {
                    int status = callUrl(url, fingerprint, "GET", "/team/cluster/heartbeat", null, token, 2).status();
                    return token == null ? status > 0 : (status >= 200 && status < 300);
                } catch (Exception e) {
                    log.debug("探测对端地址 {} 失败：{}", url, e.toString());
                    return false;
                }
            }));
        }
        try {
            CompletableFuture.allOf(probes.toArray(new CompletableFuture[0]))
                    .get(Math.max(500L, maxWaitMs), TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            log.debug("等待对端地址探测完成超时/异常：{}", e.toString());
        }
        for (int i = 0; i < candidates.size(); i++) {
            CompletableFuture<Boolean> f = probes.get(i);
            if (f.isDone() && !f.isCompletedExceptionally() && !f.isCancelled()) {
                if (Boolean.TRUE.equals(f.getNow(false))) return candidates.get(i);
            }
        }
        for (CompletableFuture<Boolean> f : probes) f.cancel(true);
        return null;
    }

    /** 排除回环地址（127.0.0.1 指向本机自己，永远不能代表对端节点）；只有全是回环时才保留。 */
    static List<String> preferNonLoopback(List<String> candidates) {
        List<String> out = new ArrayList<>();
        if (candidates == null) return out;
        for (String u : candidates) if (u != null && !u.isBlank() && !isLoopbackUrl(u)) out.add(u);
        return out.isEmpty() ? new ArrayList<>(candidates == null ? List.of() : candidates) : out;
    }

    /**
     * 从候选地址里选一个本节点实际可达的。未带令牌探测 {@code /team/cluster/heartbeat}：
     * 只要能拿到 HTTP 响应（通常 401 节点身份无效）就说明 TCP、TLS 证书指纹和集群端口都正常。
     * 只有一个候选地址时直接返回，不发额外探测。
     */
    String pickReachableUrl(List<String> candidates, String fingerprint) {
        if (candidates == null || candidates.isEmpty()) throw new IllegalArgumentException("对端节点没有提供可用地址");
        if (candidates.size() == 1) return candidates.get(0);
        List<String> effective = preferNonLoopback(candidates);
        String hit = firstReachable(effective, fingerprint, null, 3000L);
        if (hit != null) {
            int idx = candidates.indexOf(hit);
            if (idx > 0) log.info("对端节点首个地址不可达，改用可达地址：{}", hit);
            return hit;
        }
        // 都探测失败时退回首选地址（优先非回环），保持后续心跳失败重试/告警行为
        return effective.get(0);
    }

    /** 对端重新通告地址（发现广播/心跳）时把新地址补进候选列表，原主地址不变，失败时会被探测切换。 */
    public void addCandidateUrl(String nodeId, String url) {
        if (nodeId == null || url == null || url.isBlank()) return;
        Peer p = byNodeId(nodeId);
        if (p == null) return;
        LinkedHashSet<String> urls = new LinkedHashSet<>(p.candidateUrls());
        if (urls.contains(url)) return;
        urls.add(url);
        List<String> ordered = orderCandidateUrls(urls);
        try {
            jdbc.update("UPDATE lite_cluster_peer SET base_urls = ?, updated_at = ? WHERE node_id = ?",
                    String.join("\n", ordered), System.currentTimeMillis(), nodeId);
        } catch (Exception e) {
            log.debug("更新节点候选地址失败：{}", e.toString());
        }
    }

    /**
     * 心跳失败时尝试对端保存的其他候选地址；某个地址用本节点持有的令牌心跳成功，
     * 就把对端主地址切换为该地址并落库（同时更新设备路由里的归属地址）。
     */
    public Peer switchToReachable(Peer p) {
        if (p == null) return null;
        List<String> candidates = p.candidateUrls();
        if (candidates.size() <= 1) return null;
        List<String> alternatives = new ArrayList<>();
        for (String url : candidates) if (!url.equals(p.baseUrl())) alternatives.add(url);
        if (alternatives.isEmpty()) return null;
        List<String> effective = preferNonLoopback(alternatives);
        String hit = firstReachable(effective, p.fingerprint(), p.tokenOut(), 3000L);
        if (hit == null) return null;
        long now = System.currentTimeMillis();
        jdbc.update("UPDATE lite_cluster_peer SET base_url = ?, updated_at = ? WHERE node_id = ?", hit, now, p.nodeId());
        try {
            jdbc.update("UPDATE lite_cluster_route SET owner_url = ?, updated_at = ? WHERE owner_node_id = ?", hit, now, p.nodeId());
        } catch (Exception ignored) { }
        log.warn("集群节点 {} 原地址 {} 不可达，切换到候选地址 {}", p.name(), p.baseUrl(), hit);
        return byNodeId(p.nodeId());
    }

    static List<String> parseCandidateUrls(String stored, String baseUrl) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (baseUrl != null && !baseUrl.isBlank()) out.add(baseUrl.trim());
        if (stored != null) {
            for (String line : stored.split("\\R")) {
                String u = line.trim();
                if (!u.isEmpty()) out.add(u);
            }
        }
        return List.copyOf(out);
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
        String baseUrl = rs.getString(4);
        return new Peer(rs.getLong(1), rs.getString(2), rs.getString(3), baseUrl, rs.getString(5), rs.getString(6),
                rs.getString(7), rs.getString(8), rs.getInt(9) == 1,
                rs.getObject(10) == null ? null : ((Number) rs.getObject(10)).longValue(),
                rs.getObject(11) == null ? null : ((Number) rs.getObject(11)).intValue(),
                rs.getObject(12) == null ? null : ((Number) rs.getObject(12)).longValue(),
                rs.getString(13), rs.getLong(14), parseCandidateUrls(rs.getString(15), baseUrl));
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
