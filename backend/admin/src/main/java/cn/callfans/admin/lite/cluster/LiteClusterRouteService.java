package cn.callfans.admin.lite.cluster;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 设备路由表与调用链路：
 * 本机缓存直连 → 未命中按邻居递归查链（visited 防环、最大跳数、单跳超时、整体截止）→
 * 归属节点签一次性 ticket → 发起节点与归属节点双向注册（/team/cluster/bind）并缓存直连路由。
 */
@Service
public class LiteClusterRouteService {
    private static final Logger log = LoggerFactory.getLogger(LiteClusterRouteService.class);
    private static final ObjectMapper JSON = LiteClusterCodec.json();
    private static final SecureRandom RND = new SecureRandom();

    public record Resolution(boolean local, String deviceKey, String ownerNodeId, String ownerName, String ownerUrl,
                             String ownerFingerprint, String connectionType, String deviceName, String status,
                             String path, LiteClusterPeerService.Peer peer) { }

    public record LookupHit(LiteClusterCodec.NodeInfo owner, String ticket, String connectionType, String deviceName,
                            String status, List<String> path) { }

    public record RouteRow(String deviceKey, String ownerNodeId, String ownerName, String ownerUrl, String ownerFingerprint,
                           boolean direct, String connectionType, String deviceName, String status, String path,
                           long createdAt, long updatedAt, long verifiedAt, long expiresAt) { }

    private record CachedExists(LiteClusterDeviceService.RemoteStatus status, long at) { }

    private final JdbcTemplate jdbc;
    private final LiteClusterPeerService peers;
    private final LiteClusterDeviceService devices;
    private final LiteClusterIdentity identity;
    private final int maxHops;
    private final int hopTimeoutMs;
    private final int deadlineMs;
    private final int fanout;
    private final long routeTtlMs;
    private final Map<String, CachedExists> existsCache = new ConcurrentHashMap<>();
    private final Map<String, Long> negativeCache = new ConcurrentHashMap<>();
    private final Map<String, Long> querySeen = new ConcurrentHashMap<>();
    private final java.util.concurrent.ExecutorService lookupPool = java.util.concurrent.Executors.newFixedThreadPool(8, r -> {
        Thread t = new Thread(r, "lite-cluster-lookup"); t.setDaemon(true); return t;
    });
    private static final long NEGATIVE_TTL_MS = 5000L;
    private static final long QUERY_DEDUPE_MS = 2000L;
    private static final long EXISTS_CACHE_MS = 5000L;

    public LiteClusterRouteService(JdbcTemplate jdbc, LiteClusterPeerService peers, LiteClusterDeviceService devices,
                                   LiteClusterIdentity identity,
                                   @Value("${callfans.lite.cluster.lookup-max-hops:3}") int maxHops,
                                   @Value("${callfans.lite.cluster.lookup-hop-timeout-ms:2000}") int hopTimeoutMs,
                                   @Value("${callfans.lite.cluster.lookup-deadline-ms:6000}") int deadlineMs,
                                   @Value("${callfans.lite.cluster.lookup-fanout:4}") int fanout,
                                   @Value("${callfans.lite.cluster.route-ttl-ms:600000}") long routeTtlMs) {
        this.jdbc = jdbc;
        this.peers = peers;
        this.devices = devices;
        this.identity = identity;
        this.maxHops = Math.max(0, Math.min(8, maxHops));
        this.hopTimeoutMs = Math.max(200, hopTimeoutMs);
        this.deadlineMs = Math.max(hopTimeoutMs, deadlineMs);
        this.fanout = Math.max(1, Math.min(16, fanout));
        this.routeTtlMs = Math.max(10_000L, routeTtlMs);
    }

    // ------------------------------------------------------------------ 解析归属节点

    /** 解析设备归属：先本机，再路由缓存，最后递归查链；找不到返回 null（失败结果负缓存 5s）。 */
    public Resolution resolveOwner(String deviceKey) {
        if (deviceKey == null || deviceKey.isBlank()) return null;
        identity.ensure();
        if (devices.ownsLocal(deviceKey) || devices.isNativeLocalDevice(deviceKey)) {
            LiteClusterDeviceService.LocalDevice d = devices.localDeviceByKey(deviceKey);
            return new Resolution(true, deviceKey, identity.nodeId(), identity.name(), "", "", d == null ? "usb" : d.connectionType(),
                    d == null ? deviceKey : d.name(), d == null ? "ONLINE" : d.status(), identity.nodeId(), null);
        }
        // 共享引用已经明确记录了归属节点：只要该节点仍是 active peer，直接走它，不依赖会过期/查链/二次校验的路由缓存。
        // 否则缓存过期、查链超时或 exists 探测稍慢都会把明明在线的共享设备误判成“归属节点不可达”。
        Resolution direct = directRefResolution(deviceKey);
        if (direct != null) return direct;
        Resolution cached = cached(deviceKey);
        if (cached != null) return cached;
        Long neg = negativeCache.get(deviceKey);
        if (neg != null && neg > System.currentTimeMillis()) return null;
        LookupHit hit = lookupChain(deviceKey);
        if (hit == null) {
            negativeCache.put(deviceKey, System.currentTimeMillis() + NEGATIVE_TTL_MS);
            return null;
        }
        try {
            Resolution res = bindWithOwner(deviceKey, hit);
            negativeCache.remove(deviceKey);
            return res;
        } catch (Exception e) {
            log.warn("与设备归属节点双向注册失败（{}）：{}", deviceKey, e.toString());
            return null;
        }
    }

    /** 从 lite_cluster_device_ref 直接解析归属节点；找不到 active peer 返回 null。 */
    private Resolution directRefResolution(String key) {
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT node_id, connection_type, name, status FROM lite_cluster_device_ref WHERE device_key = ? ORDER BY last_seen_at DESC LIMIT 1", key);
            if (rows.isEmpty()) return null;
            Map<String, Object> r = rows.get(0);
            String nodeId = String.valueOf(r.get("node_id")).trim();
            LiteClusterPeerService.Peer p = peers.byNodeId(nodeId);
            if (p == null || !"active".equals(p.status())) return null;
            String url = p.baseUrl();
            if ((url == null || url.isBlank()) && !p.candidateUrls().isEmpty()) url = p.candidateUrls().get(0);
            if (url == null || url.isBlank() || p.fingerprint() == null || p.fingerprint().isBlank()) return null;
            return new Resolution(false, key, p.nodeId(), p.name(), url, p.fingerprint(),
                    r.get("connection_type") == null ? "usb" : String.valueOf(r.get("connection_type")),
                    r.get("name") == null ? key : String.valueOf(r.get("name")),
                    r.get("status") == null ? "ONLINE" : String.valueOf(r.get("status")),
                    identity.nodeId() + "," + p.nodeId(), p);
        } catch (Exception e) {
            return null;
        }
    }

    private Resolution cached(String key) {
        RouteRow r = route(key);
        if (r == null || r.expiresAt() <= System.currentTimeMillis()) return null;
        LiteClusterPeerService.Peer p = peers.byNodeId(r.ownerNodeId());
        // 节点心跳偶发离线不等于服务不可用：只要 peer 仍是 active 就可尝试直连，真正的失败由实际请求返回
        if (p == null || !"active".equals(p.status())) return null;
        LiteClusterDeviceService.RemoteStatus st = remoteStatus(p, key, true);
        if (st != null && !st.exists()) {
            deleteRoute(key);
            return null;
        }
        // 命中校验成功：滑动续期直连路由，避免每 10 分钟重复走查链
        long now = System.currentTimeMillis();
        try {
            jdbc.update("UPDATE lite_cluster_route SET verified_at = ?, expires_at = ?, status = 'active' WHERE device_key = ?",
                    now, now + routeTtlMs, key);
        } catch (Exception ignored) { }
        return new Resolution(false, key, p.nodeId(), p.name(), p.baseUrl(), p.fingerprint(), r.connectionType(), r.deviceName(), "ONLINE", r.path(), p);
    }

    // ------------------------------------------------------------------ 客户端查链（并行 fan-out）

    private LookupHit lookupChain(String key) {
        LiteClusterCodec.NodeInfo self = peers.selfInfo();
        if (self.fingerprint().isBlank() || self.urls().isEmpty()) {
            // 本节点还没开启团队/集群端口：无法展示可信身份，仍允许用当前内存 nodeId 发查
            self = new LiteClusterCodec.NodeInfo(identity.nodeId(), identity.name(), List.of(), self.fingerprint());
        }
        List<String> visited = new ArrayList<>(List.of(identity.nodeId()));
        long deadline = System.currentTimeMillis() + deadlineMs;
        String queryId = UUID.randomUUID().toString();
        List<LiteClusterPeerService.Peer> candidates = new ArrayList<>();
        for (LiteClusterPeerService.Peer p : peers.onlinePeers()) {
            if (visited.contains(p.nodeId())) continue;
            candidates.add(p);
            if (candidates.size() >= fanout) break;
        }
        if (candidates.isEmpty()) return null;
        Map<LiteClusterPeerService.Peer, java.util.concurrent.Future<LookupHit>> futures = new LinkedHashMap<>();
        for (LiteClusterPeerService.Peer p : candidates) {
            final String body = lookupRequest(key, self, visited, maxHops - 1, deadline, queryId);
            final LiteClusterPeerService.Peer peer = p;
            final LiteClusterCodec.NodeInfo selfNode = self;
            final long dl = deadline;
            futures.put(p, lookupPool.submit(() -> parseLookupHit(peer, key, selfNode, body, dl)));
        }
        while (!futures.isEmpty()) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) break;
            for (Iterator<Map.Entry<LiteClusterPeerService.Peer, java.util.concurrent.Future<LookupHit>>> it = futures.entrySet().iterator(); it.hasNext(); ) {
                var e = it.next();
                if (!e.getValue().isDone()) continue;
                try {
                    LookupHit hit = e.getValue().get();
                    if (hit != null) {
                        for (var other : futures.values()) other.cancel(true);
                        return hit;
                    }
                } catch (Exception ignored) { }
                it.remove();
            }
            if (!futures.isEmpty()) {
                try { Thread.sleep(Math.min(25, Math.max(1, deadline - System.currentTimeMillis()))); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
            }
        }
        for (var f : futures.values()) f.cancel(true);
        return null;
    }

    private LookupHit parseLookupHit(LiteClusterPeerService.Peer p, String key, LiteClusterCodec.NodeInfo self, String body, long deadline) {
        long remaining = deadline - System.currentTimeMillis();
        if (remaining <= 0) return null;
        int timeoutSec = Math.max(1, (int) Math.ceil(Math.min(hopTimeoutMs, remaining) / 1000.0));
        LiteClusterPeerService.HttpResult r = peers.call(p, "POST", "/team/cluster/lookup", body, timeoutSec);
        if (!r.ok()) return null;
        try {
            JsonNode j = JSON.readTree(r.body());
            if (!j.path("found").asBoolean(false)) return null;
            LiteClusterCodec.NodeInfo owner = LiteClusterCodec.nodeInfo(j.path("owner"));
            String ticket = j.path("ticket").asText("");
            if (owner == null || ticket.isEmpty()) return null;
            List<String> path = new ArrayList<>();
            path.add(identity.nodeId());
            for (JsonNode x : j.path("path")) path.add(x.asText());
            if (path.size() == 1) path.add(owner.nodeId());
            return new LookupHit(owner, ticket, j.path("connectionType").asText("usb"), j.path("deviceName").asText(key),
                    j.path("deviceStatus").asText("ONLINE"), path);
        } catch (Exception e) { return null; }
    }

    private static String lookupRequest(String key, LiteClusterCodec.NodeInfo origin, List<String> visited, int ttl, long deadline, String queryId) {
        ObjectNode n = JSON.createObjectNode();
        n.put("deviceKey", key);
        if (queryId != null && !queryId.isBlank()) n.put("queryId", queryId);
        n.set("origin", LiteClusterCodec.nodeJson(origin));
        ArrayNode v = n.putArray("visited");
        for (String s : visited) v.add(s);
        n.put("ttl", Math.max(0, ttl));
        n.put("deadline", deadline);
        try { return JSON.writeValueAsString(n); } catch (Exception e) { return "{}"; }
    }

    // ------------------------------------------------------------------ 服务端处理查链

    public Map<String, Object> handleLookup(JsonNode req, LiteClusterPeerService.Peer caller) {
        identity.ensure();
        String key = req == null ? "" : req.path("deviceKey").asText("").trim();
        if (key.isEmpty() || key.length() > 128) return lookupError("缺少 deviceKey");
        LiteClusterCodec.NodeInfo origin = LiteClusterCodec.nodeInfo(req.path("origin"));
        if (origin == null) {
            List<String> urls = caller.candidateUrls();
            if (urls == null || urls.isEmpty()) {
                String base = caller.baseUrl();
                urls = base == null || base.isBlank() ? List.of() : List.of(base);
            }
            origin = new LiteClusterCodec.NodeInfo(caller.nodeId(), caller.name(), urls,
                    caller.fingerprint() == null ? "" : caller.fingerprint());
        } else if (!origin.nodeId().equals(caller.nodeId())
                && !LiteClusterPeerService.PERM_OPERATE.equalsIgnoreCase(caller.permission())) {
            // 只读节点不能代替其它节点发起查链/签发票据，避免伪造 origin 骗取绑定票据
            return lookupError("该节点无权限转发查询");
        }
        List<String> visited = new ArrayList<>();
        for (JsonNode x : req.path("visited")) visited.add(x.asText());
        int ttl = req.hasNonNull("ttl") ? req.get("ttl").asInt() : Math.max(0, maxHops - 1);
        long deadline = req.hasNonNull("deadline") ? req.get("deadline").asLong() : System.currentTimeMillis() + deadlineMs;
        String queryId = req.path("queryId").asText("");
        String selfId = identity.nodeId();
        if (visited.contains(selfId)) return Map.of("code", 200, "found", false, "loop", true);
        long now = System.currentTimeMillis();
        if (now > deadline) return lookupError("查询超时");
        if (!queryId.isBlank()) {
            synchronized (querySeen) {
                querySeen.entrySet().removeIf(en -> en.getValue() <= now);
                Long seen = querySeen.get(queryId);
                if (seen != null && seen > now) return Map.of("code", 200, "found", false, "duplicate", true);
                querySeen.put(queryId, now + QUERY_DEDUPE_MS);
            }
        }

        if (devices.claimableLocally(key) && (origin == null || devices.peerCanAccess(origin.nodeId(), key))) {
            LiteClusterDeviceService.LocalDevice d = devices.localDeviceByKey(key);
            String ticket = issueTicket(origin.nodeId(), key);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("code", 200);
            out.put("found", true);
            out.put("owner", LiteClusterCodec.nodeJson(peers.selfInfo()));
            out.put("ticket", ticket);
            out.put("connectionType", d == null ? "usb" : d.connectionType());
            out.put("deviceName", d == null ? key : d.name());
            out.put("deviceStatus", d == null ? "ONLINE" : d.status());
            out.put("path", List.of(selfId));
            return out;
        }

        List<String> nextVisited = new ArrayList<>(visited);
        nextVisited.add(selfId);

        // 本机路由缓存命中：直接向缓存里的归属节点要一张新 ticket（不扩散）
        RouteRow cachedRoute = route(key);
        if (cachedRoute != null && cachedRoute.expiresAt() > now && !selfId.equals(cachedRoute.ownerNodeId())) {
            LiteClusterPeerService.Peer ownerPeer = peers.byNodeId(cachedRoute.ownerNodeId());
            if (ownerPeer != null && "active".equals(ownerPeer.status()) && ownerPeer.online()) {
                Map<String, Object> fwd = forwardLookup(ownerPeer, key, origin, nextVisited, ttl - 1, deadline, queryId);
                if (fwd != null) {
                    prependPath(fwd, selfId);
                    return fwd;
                }
            }
        }

        if (ttl <= 0) return lookupError("查无此设备");
        List<LiteClusterPeerService.Peer> candidates = new ArrayList<>();
        for (LiteClusterPeerService.Peer p : peers.onlinePeers()) {
            if (nextVisited.contains(p.nodeId())) continue;
            if (caller != null && p.nodeId().equals(caller.nodeId())) continue;
            candidates.add(p);
            if (candidates.size() >= fanout) break;
        }
        if (candidates.isEmpty()) return lookupError("查无此设备");
        Map<LiteClusterPeerService.Peer, java.util.concurrent.Future<Map<String, Object>>> futures = new LinkedHashMap<>();
        for (LiteClusterPeerService.Peer p : candidates) {
            final LiteClusterPeerService.Peer peer = p;
            final LiteClusterCodec.NodeInfo originNode = origin;
            final List<String> visitedNext = nextVisited;
            final int ttlNext = ttl - 1;
            final long dl = deadline;
            final String qid = queryId;
            futures.put(p, lookupPool.submit(() -> forwardLookup(peer, key, originNode, visitedNext, ttlNext, dl, qid)));
        }
        while (!futures.isEmpty()) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) break;
            for (Iterator<Map.Entry<LiteClusterPeerService.Peer, java.util.concurrent.Future<Map<String, Object>>>> it = futures.entrySet().iterator(); it.hasNext(); ) {
                var e = it.next();
                if (!e.getValue().isDone()) continue;
                try {
                    Map<String, Object> fwd = e.getValue().get();
                    if (fwd != null) {
                        for (var other : futures.values()) other.cancel(true);
                        prependPath(fwd, selfId);
                        return fwd;
                    }
                } catch (Exception ignored) { }
                it.remove();
            }
            if (!futures.isEmpty()) {
                try { Thread.sleep(Math.min(25, Math.max(1, deadline - System.currentTimeMillis()))); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); break; }
            }
        }
        for (var f : futures.values()) f.cancel(true);
        return lookupError("查无此设备");
    }

    private Map<String, Object> forwardLookup(LiteClusterPeerService.Peer p, String key, LiteClusterCodec.NodeInfo origin,
                                              List<String> visited, int ttl, long deadline, String queryId) {
        long remaining = deadline - System.currentTimeMillis();
        if (remaining <= 0) return null;
        int timeoutSec = Math.max(1, (int) Math.ceil(Math.min(hopTimeoutMs, remaining) / 1000.0));
        String body = lookupRequest(key, origin, visited, Math.max(0, ttl), deadline, queryId);
        LiteClusterPeerService.HttpResult r = peers.call(p, "POST", "/team/cluster/lookup", body, timeoutSec);
        if (!r.ok()) return null;
        try {
            JsonNode j = JSON.readTree(r.body());
            if (!j.path("found").asBoolean(false)) return null;
            @SuppressWarnings("unchecked")
            Map<String, Object> m = JSON.convertValue(j, LinkedHashMap.class);
            m.put("code", 200);
            m.put("found", true);
            return m;
        } catch (Exception e) { return null; }
    }

    @SuppressWarnings("unchecked")
    private static void prependPath(Map<String, Object> resp, String selfId) {
        Object raw = resp.get("path");
        List<String> path = new ArrayList<>();
        path.add(selfId);
        if (raw instanceof Collection<?> c) for (Object o : c) path.add(String.valueOf(o));
        else if (raw != null) path.add(String.valueOf(raw));
        resp.put("path", path);
    }

    private static Map<String, Object> lookupError(String msg) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("found", false);
        out.put("msg", msg);
        return out;
    }

    // ------------------------------------------------------------------ 双向注册

    private Resolution bindWithOwner(String key, LookupHit hit) throws Exception {
        String tokenForPeer = LiteClusterCodec.randomToken();   // 归属节点调本节点时用
        LiteClusterCodec.NodeInfo self = peers.selfInfo();
        if (self.urls().isEmpty()) {
            // 自己没开集群端口时也允许：用当前可达 URL 作为身份（由归属节点仅作展示/回调用）
            self = new LiteClusterCodec.NodeInfo(identity.nodeId(), identity.name(), hit.owner().urls(), self.fingerprint());
        }
        ObjectNode req = JSON.createObjectNode();
        req.put("ticket", hit.ticket());
        req.put("deviceKey", key);
        req.set("node", LiteClusterCodec.nodeJson(self));
        req.put("tokenForPeer", tokenForPeer);
        String body = JSON.writeValueAsString(req);
        LiteClusterPeerService.HttpResult r = null;
        for (String url : hit.owner().urls()) {
            r = peers.callUrl(url, hit.owner().fingerprint(), "POST", "/team/cluster/bind", body, null, 8);
            if (r.ok()) break;
        }
        if (r == null || !r.ok()) throw new IllegalStateException("归属节点拒绝绑定（HTTP " + (r == null ? 0 : r.status()) + "）");
        JsonNode j = JSON.readTree(r.body());
        String token = j.path("token").asText("");
        if (token.isEmpty()) throw new IllegalStateException("归属节点返回数据不完整");
        LiteClusterCodec.NodeInfo ownerInfo = LiteClusterCodec.nodeInfo(j.path("node"));
        if (ownerInfo == null) ownerInfo = hit.owner();
        peers.upsertFromBind(ownerInfo, token, tokenForPeer);
        String path = String.join(",", hit.path());
        saveRoute(key, ownerInfo, true, hit.connectionType(), hit.deviceName(), path, routeTtlMs);
        LiteClusterPeerService.Peer peer = peers.byNodeId(ownerInfo.nodeId());
        log.info("已与设备归属节点双向注册：{}（设备 {}，路径 {}）", ownerInfo.name(), key, path);
        return new Resolution(false, key, ownerInfo.nodeId(), ownerInfo.name(), peer == null ? ownerInfo.urls().get(0) : peer.baseUrl(),
                ownerInfo.fingerprint(), hit.connectionType(), hit.deviceName(), hit.status(), path, peer);
    }

    /** 服务端：处理对端节点凭 ticket 发起的双向注册。 */
    public Map<String, Object> handleBind(JsonNode req) {
        identity.ensure();
        String ticket = req == null ? "" : req.path("ticket").asText("").trim();
        String key = req.path("deviceKey").asText("").trim();
        LiteClusterCodec.NodeInfo joiner = LiteClusterCodec.nodeInfo(req.path("node"));
        String tokenForPeer = req.path("tokenForPeer").asText("").trim();
        if (ticket.isEmpty() || joiner == null || tokenForPeer.length() < 20) throw new IllegalArgumentException("绑定请求参数不完整");
        if (joiner.nodeId().equals(identity.nodeId())) throw new IllegalArgumentException("不能绑定本节点");
        String hash = LiteClusterCodec.sha256(ticket);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, origin_node_id, device_key, expires_at, used_at FROM lite_cluster_bind_ticket WHERE ticket_hash = ? ORDER BY id DESC LIMIT 1", hash);
        if (rows.isEmpty()) throw new IllegalArgumentException("绑定票据无效或已被使用");
        Map<String, Object> row = rows.get(0);
        long now = System.currentTimeMillis();
        if (row.get("used_at") != null) throw new IllegalArgumentException("绑定票据已被使用");
        if (((Number) row.get("expires_at")).longValue() < now) throw new IllegalArgumentException("绑定票据已过期");
        if (!joiner.nodeId().equals(String.valueOf(row.get("origin_node_id")))) throw new IllegalArgumentException("绑定票据与发起节点不匹配");
        if (key.isEmpty() || !key.equals(String.valueOf(row.get("device_key")))) throw new IllegalArgumentException("绑定票据与设备不匹配");
        long id = ((Number) row.get("id")).longValue();
        int used = jdbc.update("UPDATE lite_cluster_bind_ticket SET used_at = ? WHERE id = ? AND used_at IS NULL", now, id);
        if (used != 1) throw new IllegalArgumentException("绑定票据已被使用");
        String tokenReturned = LiteClusterCodec.randomToken();
        if (!devices.claimableLocally(key) || !devices.peerCanAccess(joiner.nodeId(), key))
            throw new IllegalArgumentException("设备不存在、未开启集群共享或该节点无权访问");
        peers.upsertFromBind(joiner, tokenForPeer, tokenReturned);
        log.info("节点 {} 已与设备 {} 完成双向注册", joiner.nodeId(), key);
        LiteClusterPeerService.Peer registered = peers.byNodeId(joiner.nodeId());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("node", LiteClusterCodec.nodeJson(peers.selfInfo()));
        out.put("token", tokenReturned);
        out.put("permission", registered == null ? LiteClusterPeerService.PERM_OPERATE : registered.permission());
        return out;
    }

    private String issueTicket(String originNodeId, String deviceKey) {
        byte[] b = new byte[24];
        RND.nextBytes(b);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        long now = System.currentTimeMillis();
        try {
            jdbc.update("DELETE FROM lite_cluster_bind_ticket WHERE expires_at < ?", now - 3600_000L);
            jdbc.update("INSERT INTO lite_cluster_bind_ticket (ticket_hash, origin_node_id, device_key, expires_at) VALUES (?,?,?,?)",
                    LiteClusterCodec.sha256(ticket), originNodeId, deviceKey, now + 60_000L);
        } catch (Exception e) { log.debug("保存绑定票据失败：{}", e.toString()); }
        return ticket;
    }

    // ------------------------------------------------------------------ 路由表

    public void saveRoute(String key, LiteClusterCodec.NodeInfo owner, boolean direct, String connectionType,
                          String deviceName, String path, long ttlMs) {
        long now = System.currentTimeMillis();
        long exp = now + Math.max(10_000L, ttlMs);
        LiteClusterPeerService.Peer known = peers.byNodeId(owner.nodeId());
        String ownerUrl = known != null && known.baseUrl() != null && !known.baseUrl().isBlank()
                ? known.baseUrl() : (owner.urls().isEmpty() ? null : owner.urls().get(0));
        List<Long> ids = jdbc.query("SELECT 1 FROM lite_cluster_route WHERE device_key = ?", (rs, i) -> rs.getLong(1), key);
        if (ids.isEmpty()) {
            jdbc.update("INSERT INTO lite_cluster_route (device_key, owner_node_id, owner_name, owner_url, owner_fingerprint, direct, connection_type, device_name, status, discovery_path, created_at, updated_at, verified_at, expires_at) "
                            + "VALUES (?,?,?,?,?,?,?,?, 'active', ?, ?, ?, ?, ?)",
                    key, owner.nodeId(), owner.name(), ownerUrl, owner.fingerprint(),
                    direct ? 1 : 0, connectionType, deviceName, path, now, now, now, exp);
        } else {
            jdbc.update("UPDATE lite_cluster_route SET owner_node_id=?, owner_name=?, owner_url=?, owner_fingerprint=?, direct=?, connection_type=?, device_name=?, status='active', discovery_path=?, updated_at=?, verified_at=?, expires_at=? WHERE device_key=?",
                    owner.nodeId(), owner.name(), ownerUrl, owner.fingerprint(),
                    direct ? 1 : 0, connectionType, deviceName, path, now, now, exp, key);
        }
        existsCache.remove(owner.nodeId() + "|" + key);
    }

    public RouteRow route(String key) {
        try {
            List<RouteRow> rows = jdbc.query(
                    "SELECT device_key, owner_node_id, owner_name, owner_url, owner_fingerprint, direct, connection_type, device_name, status, discovery_path, created_at, updated_at, verified_at, expires_at FROM lite_cluster_route WHERE device_key = ?",
                    (rs, i) -> new RouteRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                            rs.getInt(6) == 1, rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10),
                            rs.getLong(11), rs.getLong(12), rs.getLong(13), rs.getLong(14)), key);
            return rows.isEmpty() ? null : rows.get(0);
        } catch (Exception e) { return null; }
    }

    public void deleteRoute(String key) {
        try { jdbc.update("DELETE FROM lite_cluster_route WHERE device_key = ?", key); } catch (Exception ignored) { }
        existsCache.keySet().removeIf(k -> k.endsWith("|" + key));
    }

    public void markOwnerOffline(String nodeId) {
        try { jdbc.update("UPDATE lite_cluster_route SET status='stale', updated_at=? WHERE owner_node_id=?", System.currentTimeMillis(), nodeId); } catch (Exception ignored) { }
        existsCache.keySet().removeIf(k -> k.startsWith(nodeId + "|"));
    }

    public List<Map<String, Object>> listRoutes() {
        List<Map<String, Object>> out = new ArrayList<>();
        try {
            for (RouteRow r : jdbc.query("SELECT device_key, owner_node_id, owner_name, owner_url, owner_fingerprint, direct, connection_type, device_name, status, discovery_path, created_at, updated_at, verified_at, expires_at FROM lite_cluster_route ORDER BY updated_at DESC",
                    (rs, i) -> new RouteRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                            rs.getInt(6) == 1, rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10),
                            rs.getLong(11), rs.getLong(12), rs.getLong(13), rs.getLong(14)))) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("deviceKey", r.deviceKey());
                m.put("ownerNodeId", r.ownerNodeId());
                m.put("ownerName", r.ownerName());
                m.put("ownerUrl", r.ownerUrl());
                m.put("direct", r.direct());
                m.put("connectionType", r.connectionType());
                m.put("deviceName", r.deviceName());
                m.put("status", r.status());
                m.put("path", r.path());
                m.put("verifiedAt", r.verifiedAt());
                m.put("expiresAt", r.expiresAt());
                out.add(m);
            }
        } catch (Exception ignored) { }
        return out;
    }

    public int refreshAll() {
        int ok = 0;
        try {
            List<RouteRow> rows = jdbc.query("SELECT device_key, owner_node_id, owner_name, owner_url, owner_fingerprint, direct, connection_type, device_name, status, discovery_path, created_at, updated_at, verified_at, expires_at FROM lite_cluster_route",
                    (rs, i) -> new RouteRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                            rs.getInt(6) == 1, rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10),
                            rs.getLong(11), rs.getLong(12), rs.getLong(13), rs.getLong(14)));
            for (RouteRow r : rows) {
                LiteClusterPeerService.Peer p = peers.byNodeId(r.ownerNodeId());
                if (p == null || !p.online()) continue;
                LiteClusterDeviceService.RemoteStatus st = remoteStatus(p, r.deviceKey(), false);
                if (st == null) continue;   // 探测失败：保留路由，不误删
                if (st.exists()) {
                    long now = System.currentTimeMillis();
                    jdbc.update("UPDATE lite_cluster_route SET status='active', verified_at=?, updated_at=?, expires_at=? WHERE device_key=?",
                            now, now, now + routeTtlMs, r.deviceKey());
                    ok++;
                } else {
                    deleteRoute(r.deviceKey());
                }
            }
        } catch (Exception ignored) { }
        return ok;
    }

    // ------------------------------------------------------------------ exists 校验

    /** 归属校验：对端是否仍有该设备且共享开启。探测失败返回 true（未知不阻断投屏，交给实际代理请求判断）。 */
    public boolean exists(LiteClusterPeerService.Peer peer, String key, boolean useCache) {
        LiteClusterDeviceService.RemoteStatus st = remoteStatus(peer, key, useCache);
        return st == null || st.exists();
    }

    /**
     * 探测归属节点上的设备状态。
     * <p>返回 null 表示探测失败（超时/网络/鉴权），调用方不能把它当成“设备不存在/未共享”；
     * 只有对端明确返回 exists=false 才返回 missing()。
     */
    public LiteClusterDeviceService.RemoteStatus remoteStatus(LiteClusterPeerService.Peer peer, String key, boolean useCache) {
        String ck = peer.nodeId() + "|" + key;
        long now = System.currentTimeMillis();
        if (useCache) {
            CachedExists c = existsCache.get(ck);
            if (c != null && now - c.at() < EXISTS_CACHE_MS) return c.status();
        }
        LiteClusterPeerService.HttpResult r = peers.call(peer, "GET", "/team/cluster/device/" + enc(key) + "/exists", null, 3);
        if (!r.ok()) return null;
        try {
            JsonNode j = JSON.readTree(r.body());
            boolean exists = j.path("exists").asBoolean(false);
            boolean shared = j.has("shared") ? j.path("shared").asBoolean(exists) : exists;
            boolean busy = j.path("busy").asBoolean(false);
            LiteClusterDeviceService.RemoteStatus status = new LiteClusterDeviceService.RemoteStatus(exists, shared, busy,
                    j.path("status").asText(exists ? "ONLINE" : "OFFLINE"),
                    j.path("connectionType").asText("usb"), j.path("deviceName").asText(null));
            existsCache.put(ck, new CachedExists(status, now));
            return status;
        } catch (Exception e) {
            return null;
        }
    }

    public Map<String, Object> existsInfo(String key) {
        LiteClusterDeviceService.LocalDevice d = devices.localDeviceByKey(key);
        boolean shared = devices.isShared(key);
        boolean exists = shared && (devices.ownsLocal(key) || devices.isNativeLocalDevice(key));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("exists", exists);
        out.put("shared", shared);
        out.put("busy", d != null && d.busy());
        out.put("status", d == null ? (exists ? "ONLINE" : "OFFLINE") : d.status());
        out.put("connectionType", d == null ? "usb" : d.connectionType());
        out.put("deviceName", d == null ? key : d.name());
        return out;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
