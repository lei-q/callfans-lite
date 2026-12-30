package cn.callfans.admin.lite.cluster;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 集群离线/上线事件：本机设备变化推送、对端事件幂等落库与传播、节点离线派生设备离线、心跳快照对齐、离线记录查询。
 */
@Service
public class LiteClusterEventService {
    private static final Logger log = LoggerFactory.getLogger(LiteClusterEventService.class);
    private static final ObjectMapper JSON = LiteClusterCodec.json();

    public record EventMsg(String eventId, String kind, String targetId, String targetName, String ownerNodeId,
                           String ownerNodeName, String state, String reason, String detectedBy, long occurredAt,
                           Long deviceVersion, int ttl) {
        public EventMsg withTtl(int t) {
            return new EventMsg(eventId, kind, targetId, targetName, ownerNodeId, ownerNodeName, state, reason, detectedBy, occurredAt, deviceVersion, t);
        }
    }

    private final JdbcTemplate jdbc;
    private final LiteClusterPeerService peers;
    private final LiteClusterDeviceService devices;
    private final LiteClusterIdentity identity;
    private final int retentionDays;
    private final int maxRows;
    private final AtomicLong deviceVersion = new AtomicLong(1);
    private final ExecutorService pushPool = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "lite-cluster-event-push"); t.setDaemon(true); return t;
    });
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LiteClusterRouteService routes;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ClusterWsBridge wsBridge;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.beans.factory.ObjectProvider<cn.callfans.admin.lite.LiteScriptRunner> scriptRunnerProvider;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.beans.factory.ObjectProvider<cn.callfans.admin.lite.LiteStreamService> streamServiceProvider;

    public LiteClusterEventService(JdbcTemplate jdbc, LiteClusterPeerService peers, LiteClusterDeviceService devices,
                                   LiteClusterIdentity identity,
                                   @Value("${callfans.lite.cluster.event-retention-days:30}") int retentionDays,
                                   @Value("${callfans.lite.cluster.event-max-rows:5000}") int maxRows) {
        this.jdbc = jdbc;
        this.peers = peers;
        this.devices = devices;
        this.identity = identity;
        this.retentionDays = Math.max(1, retentionDays);
        this.maxRows = Math.max(100, maxRows);
    }

    @PreDestroy
    void shutdown() { pushPool.shutdownNow(); }

    public long deviceVersion() { return deviceVersion.get(); }

    public String deviceHash() { return devices.deviceHash(); }

    // ------------------------------------------------------------------ 本机变化

    /** 本机共享设备上线/离线/新增/删除时调用（由 LiteAdbDeviceService 触发）。 */
    public void onLocalDeviceChanged(String key, String name, String state, String reason) {
        if (key == null || key.isBlank()) return;
        // 未开启集群共享的本机设备状态变化不向对端广播，避免泄露设备序列号/名称或让对端建出幽灵引用
        if (!devices.isShared(key)) return;
        identity.ensure();
        long ver = deviceVersion.incrementAndGet();
        EventMsg e = new EventMsg(UUID.randomUUID().toString(), "DEVICE", key, name, identity.nodeId(), identity.name(),
                state, reason, identity.nodeId(), System.currentTimeMillis(), ver, 0);
        try { recordEvent(e); } catch (Exception ex) { log.debug("记录本机设备事件失败：{}", ex.toString()); }
        propagateAsync(e, null);
    }

    /** 本机设备开启/关闭集群共享：关闭时推 UNSHARED，重新开启推 ONLINE（share_on）。 */
    public void onLocalDeviceShareChanged(String key, String name, boolean shared) {
        if (key == null || key.isBlank()) return;
        identity.ensure();
        long ver = deviceVersion.incrementAndGet();
        EventMsg e = new EventMsg(UUID.randomUUID().toString(), "DEVICE", key, name, identity.nodeId(), identity.name(),
                shared ? "ONLINE" : "UNSHARED", shared ? "share_on" : "share_off", identity.nodeId(),
                System.currentTimeMillis(), ver, 0);
        try { recordEvent(e); } catch (Exception ex) { log.debug("记录设备共享变化失败：{}", ex.toString()); }
        propagateAsync(e, null);
        if (!shared) stopLocalDeviceWork(key);
    }

    /** 结束共享/强制断开时立即停止本机在该设备上的运行中任务和投屏会话。 */
    public void stopLocalDeviceWork(String key) {
        String addr = key;
        try { addr = devices.executionAddress(key); } catch (Exception ignored) { }
        try {
            var sr = scriptRunnerProvider == null ? null : scriptRunnerProvider.getIfAvailable();
            if (sr != null) {
                sr.cancelDevice(key);
                if (!Objects.equals(addr, key)) sr.cancelDevice(addr);
            }
        } catch (Exception ignored) { }
        try {
            var ss = streamServiceProvider == null ? null : streamServiceProvider.getIfAvailable();
            if (ss != null) {
                ss.resetSessions(addr);
                if (!Objects.equals(addr, key)) ss.resetSessions(key);
            }
        } catch (Exception ignored) { }
    }

    /** 关闭本机集群共享端口前，通知在线对端把所有本机共享设备标为 UNSHARED 并移除。 */
    public void propagateAllUnshared() {
        identity.ensure();
        for (LiteClusterDeviceService.LocalDevice d : devices.sharedLocalDevices()) {
            stopLocalDeviceWork(d.key());
            long ver = deviceVersion.incrementAndGet();
            EventMsg e = new EventMsg(UUID.randomUUID().toString(), "DEVICE", d.key(), d.name(), identity.nodeId(), identity.name(),
                    "UNSHARED", "cluster_off", identity.nodeId(), System.currentTimeMillis(), ver, 0);
            propagateAsync(e, null);
        }
    }

    private void handleUnshared(String ownerNodeId, String key, String name) {
        if (ownerNodeId != null && !ownerNodeId.equals(identity.nodeId())) {
            LiteClusterDeviceService.RefDevice old = devices.removeRef(ownerNodeId, key);
            if (wsBridge != null) {
                if (old != null) {
                    try { wsBridge.closeByDevice(old.id(), "设备已停止集群共享"); } catch (Exception ignored) { }
                }
            }
            // WiFi 直连投屏会话直接跑在本机 LiteStreamService 上，不经过 wsBridge，也必须一并关闭
            try {
                var ss = streamServiceProvider == null ? null : streamServiceProvider.getIfAvailable();
                if (ss != null) ss.resetSessions(key);
            } catch (Exception ignored) { }
        }
        if (routes != null) {
            LiteClusterRouteService.RouteRow r = routes.route(key);
            if (r != null && (ownerNodeId == null || ownerNodeId.equals(r.ownerNodeId()))) routes.deleteRoute(key);
        }
    }

    /** 节点离线/恢复（由心跳状态机调用）：本地记 NODE 事件；离线时把该节点的设备派生为离线事件。 */
    public void recordLocalNodeState(LiteClusterPeerService.Peer peer, boolean online, String reason) {
        identity.ensure();
        long now = System.currentTimeMillis();
        EventMsg node = new EventMsg(UUID.randomUUID().toString(), "NODE", peer.nodeId(), peer.name(), peer.nodeId(), peer.name(),
                online ? "ONLINE" : "OFFLINE", reason, identity.nodeId(), now, null, 0);
        boolean recorded;
        try { recorded = recordEvent(node); } catch (Exception ex) { recorded = false; }
        if (!online) {
            List<LiteClusterDeviceService.RefDevice> refs = devices.refsByNode(peer.nodeId());
            devices.markNodeRefsOffline(peer.nodeId());
            for (LiteClusterDeviceService.RefDevice r : refs) {
                if ("OFFLINE".equalsIgnoreCase(r.status())) continue;
                EventMsg dev = new EventMsg(UUID.randomUUID().toString(), "DEVICE", r.deviceKey(), r.name(), peer.nodeId(), peer.name(),
                        "OFFLINE", "node_offline", identity.nodeId(), now, null, 0);
                try { recordEvent(dev); } catch (Exception ignored) { }
                propagateAsync(dev, peer.nodeId());
            }
        }
        if (recorded) propagateAsync(node, online ? null : peer.nodeId());
    }

    // ------------------------------------------------------------------ 事件落库与配对

    private boolean eventExists(String eventId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM lite_cluster_event WHERE event_id = ?", Integer.class, eventId);
        return n != null && n > 0;
    }

    /** 写入一条事件（幂等）：OFFLINE 已开着不重复写；ONLINE 会回填最近一条未恢复 OFFLINE 的恢复时间/持续时长。 */
    boolean recordEvent(EventMsg e) {
        if (e == null || e.eventId() == null) return false;
        synchronized (this) {
            if (eventExists(e.eventId())) return false;
            if ("OFFLINE".equals(e.state())) {
                Integer open = jdbc.queryForObject("SELECT COUNT(*) FROM lite_cluster_event WHERE kind=? AND target_id=? AND state='OFFLINE' AND recovered_at IS NULL",
                        Integer.class, e.kind(), e.targetId());
                if (open != null && open > 0) return false;
            }
            jdbc.update("INSERT INTO lite_cluster_event (event_id, kind, target_id, target_name, owner_node_id, owner_node_name, state, reason, detected_by, occurred_at, detail) "
                            + "VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                    e.eventId(), e.kind(), e.targetId(), e.targetName(), e.ownerNodeId(), e.ownerNodeName(), e.state(), e.reason(),
                    e.detectedBy(), e.occurredAt(), e.deviceVersion() == null ? null : ("deviceVersion=" + e.deviceVersion()));
            if ("ONLINE".equals(e.state())) {
                List<Map<String, Object>> open = jdbc.queryForList(
                        "SELECT id, occurred_at FROM lite_cluster_event WHERE kind=? AND target_id=? AND state='OFFLINE' AND recovered_at IS NULL ORDER BY occurred_at DESC LIMIT 1",
                        e.kind(), e.targetId());
                if (!open.isEmpty()) {
                    long start = ((Number) open.get(0).get("occurred_at")).longValue();
                    jdbc.update("UPDATE lite_cluster_event SET recovered_at = ?, duration_ms = ? WHERE id = ?",
                            e.occurredAt(), Math.max(0, e.occurredAt() - start), open.get(0).get("id"));
                }
            }
            return true;
        }
    }

    public record SnapshotDevice(String deviceKey, String name, String connectionType, String status, Long deviceId) { }

    /** 心跳发现对端设备版本变化后，用对端设备快照对齐本地 ref，并补记状态变化事件。 */
    public void reconcileSnapshot(LiteClusterPeerService.Peer peer, JsonNode devicesArray) {
        if (peer == null || devicesArray == null || !devicesArray.isArray()) return;
        for (JsonNode n : devicesArray) {
            String key = n.path("deviceKey").asText("").trim();
            if (key.isEmpty()) continue;
            String status = n.path("status").asText("ONLINE");
            String name = n.path("name").asText(key);
            String type = n.path("connectionType").asText("usb");
            Long remoteId = n.hasNonNull("deviceId") ? n.get("deviceId").asLong() : null;
            String ip = n.hasNonNull("ip") ? n.get("ip").asText(null) : null;
            Integer port = n.hasNonNull("port") && n.get("port").canConvertToInt() ? n.get("port").asInt() : null;
            String model = n.hasNonNull("model") ? n.get("model").asText(null) : null;
            String brand = n.hasNonNull("brand") ? n.get("brand").asText(null) : null;
            String android = n.hasNonNull("android") ? n.get("android").asText(null) : null;
            boolean readonly = n.path("readonly").asBoolean(false);
            LiteClusterDeviceService.RefDevice old = devices.refByNodeAndKey(peer.nodeId(), key);
            devices.upsertRef(peer.nodeId(), key, remoteId, name, type, status, ip, port, model, brand, android, readonly);
            if (old != null && !Objects.equals(old.status(), status)) {
                EventMsg e = new EventMsg(UUID.randomUUID().toString(), "DEVICE", key, name, peer.nodeId(), peer.name(),
                        status, "snapshot", identity.nodeId(), System.currentTimeMillis(), null, 0);
                try { recordEvent(e); } catch (Exception ignored) { }
            }
        }
        // 快照里已不存在的设备（停止共享/被移除）：清理本机引用与路由
        Set<String> present = new HashSet<>();
        for (JsonNode n : devicesArray) {
            String key = n.path("deviceKey").asText("").trim();
            if (!key.isEmpty()) present.add(key);
        }
        for (LiteClusterDeviceService.RefDevice r : devices.refsByNode(peer.nodeId())) {
            if (!present.contains(r.deviceKey())) handleUnshared(peer.nodeId(), r.deviceKey(), r.name());
        }
    }

    // ------------------------------------------------------------------ 对端事件

    public static EventMsg parseEvent(JsonNode n) {
        if (n == null || !n.isObject()) return null;
        String eventId = n.path("eventId").asText("").trim();
        String kind = n.path("kind").asText("").trim().toUpperCase();
        String targetId = n.path("targetId").asText("").trim();
        String state = n.path("state").asText("").trim().toUpperCase();
        if (eventId.isEmpty() || eventId.length() > 64 || targetId.isEmpty() || targetId.length() > 128) return null;
        if (!"NODE".equals(kind) && !"DEVICE".equals(kind)) return null;
        if (!"ONLINE".equals(state) && !"OFFLINE".equals(state) && !"UNSHARED".equals(state)) return null;
        long occurredAt = n.path("occurredAt").asLong(System.currentTimeMillis());
        Integer ttl = n.hasNonNull("ttl") ? Math.max(0, Math.min(4, n.get("ttl").asInt())) : 0;
        Long version = n.hasNonNull("deviceVersion") ? n.get("deviceVersion").asLong() : null;
        return new EventMsg(eventId, kind, targetId, n.path("targetName").asText(null), n.path("ownerNodeId").asText(null),
                n.path("ownerNodeName").asText(null), state, n.path("reason").asText(""), n.path("detectedBy").asText(""), occurredAt, version, ttl);
    }

    public static ObjectNode toJson(EventMsg e) {
        ObjectNode n = JSON.createObjectNode();
        n.put("eventId", e.eventId());
        n.put("kind", e.kind());
        n.put("targetId", e.targetId());
        n.put("targetName", e.targetName());
        n.put("ownerNodeId", e.ownerNodeId());
        n.put("ownerNodeName", e.ownerNodeName());
        n.put("state", e.state());
        n.put("reason", e.reason());
        n.put("detectedBy", e.detectedBy());
        n.put("occurredAt", e.occurredAt());
        if (e.deviceVersion() != null) n.put("deviceVersion", e.deviceVersion());
        n.put("ttl", e.ttl());
        return n;
    }

    /** 对端推送事件过来：幂等落库 → 本地状态更新 → 继续向其它节点传播（TTL 递减）。 */
    public void handleIncomingEvents(LiteClusterPeerService.Peer caller, JsonNode events) {
        if (caller == null || events == null) return;
        // 只接受具备操作权限的对端推送的、且归属/目标确为该对端自身的事件，防止伪造他人事件清除设备或制造幽灵引用
        if (!LiteClusterPeerService.PERM_OPERATE.equalsIgnoreCase(caller.permission())) return;
        identity.ensure();
        Iterable<JsonNode> arr = events.isArray() ? events : List.of(events);
        for (JsonNode raw : arr) {
            EventMsg e = parseEvent(raw);
            if (e == null) continue;
            if ("DEVICE".equals(e.kind())) {
                if (e.ownerNodeId() == null || !e.ownerNodeId().equals(caller.nodeId())) continue;
            } else if (!e.targetId().equals(caller.nodeId())) {
                continue;
            }
            if (eventExists(e.eventId())) continue;
            if ("DEVICE".equals(e.kind())) {
                if ("UNSHARED".equals(e.state())) {
                    handleUnshared(e.ownerNodeId(), e.targetId(), e.targetName());
                    try { recordEvent(e); } catch (Exception ex) { log.debug("记录设备停止共享事件失败：{}", ex.toString()); }
                } else {
                    if (e.ownerNodeId() != null && !e.ownerNodeId().equals(identity.nodeId())) {
                        if ("ONLINE".equals(e.state()) && devices.refByNodeAndKey(e.ownerNodeId(), e.targetId()) == null) {
                            // 重新开启共享（share_on）：立即重建引用和影子行，详细基础信息随后由心跳快照补齐
                            devices.upsertRef(e.ownerNodeId(), e.targetId(), null, e.targetName(), null, "ONLINE");
                        } else {
                            devices.updateRefStatus(e.ownerNodeId(), e.targetId(), e.state());
                        }
                    }
                    try { recordEvent(e); } catch (Exception ex) { log.debug("记录设备事件失败：{}", ex.toString()); }
                }
                // 只直连推送，不再多跳转发
            } else {
                try { recordEvent(e); } catch (Exception ignored) { }
                if ("OFFLINE".equals(e.state())) {
                    List<LiteClusterDeviceService.RefDevice> refs = devices.refsByNode(e.targetId());
                    devices.markNodeRefsOffline(e.targetId());
                    long now = System.currentTimeMillis();
                    for (LiteClusterDeviceService.RefDevice r : refs) {
                        if ("OFFLINE".equalsIgnoreCase(r.status())) continue;
                        EventMsg dev = new EventMsg(UUID.randomUUID().toString(), "DEVICE", r.deviceKey(), r.name(), e.targetId(), e.targetName(),
                                "OFFLINE", "node_offline", identity.nodeId(), now, null, 0);
                        try { recordEvent(dev); } catch (Exception ignored) { }
                    }
                }
            }
        }
    }

    private void propagateAsync(EventMsg e, String excludeNodeId) {
        if (e == null) return;
        identity.ensure();
        // 只推给与本节点直连的在线对端（接收端不再转发）；事件 ID 幂等去重
        List<LiteClusterPeerService.Peer> targets = peers.onlinePeers();
        if (targets.isEmpty()) return;
        EventMsg out = e.withTtl(0);
        try {
            pushPool.submit(() -> {
                ObjectNode body = JSON.createObjectNode();
                ArrayNode arr = body.putArray("events");
                arr.add(toJson(out));
                String payload;
                try { payload = JSON.writeValueAsString(body); } catch (Exception ex) { return; }
                for (LiteClusterPeerService.Peer p : targets) {
                    if (p.nodeId().equals(excludeNodeId) || p.nodeId().equals(out.ownerNodeId())) continue;
                    if ("DEVICE".equals(out.kind()) && !devices.peerCanAccess(p.nodeId(), out.targetId())) continue;
                    LiteClusterPeerService.HttpResult r = peers.call(p, "POST", "/team/cluster/events", payload, 4);
                    if (!r.ok()) log.debug("推送事件到 {} 失败：{}", p.name(), r.status());
                }
            });
        } catch (Exception ex) { log.debug("提交事件推送任务失败：{}", ex.toString()); }
    }

    // ------------------------------------------------------------------ 查询

    public Map<String, Object> listEvents(String kind, String nodeId, String state, Long from, Long to, int page, int size) {
        int p = Math.max(1, page), sz = Math.max(1, Math.min(size <= 0 ? 20 : size, 100));
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (kind != null && !kind.isBlank()) { where.append(" AND kind = ?"); args.add(kind.trim().toUpperCase()); }
        if (nodeId != null && !nodeId.isBlank()) { where.append(" AND (owner_node_id = ? OR detected_by = ?)"); args.add(nodeId.trim()); args.add(nodeId.trim()); }
        if (state != null && !state.isBlank()) { where.append(" AND state = ?"); args.add(state.trim().toUpperCase()); }
        if (from != null) { where.append(" AND occurred_at >= ?"); args.add(from); }
        if (to != null) { where.append(" AND occurred_at <= ?"); args.add(to); }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM lite_cluster_event" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(sz);
        pageArgs.add((p - 1) * sz);
        List<Map<String, Object>> records = new ArrayList<>();
        jdbc.query("SELECT event_id, kind, target_id, target_name, owner_node_id, owner_node_name, state, reason, detected_by, occurred_at, recovered_at, duration_ms, detail "
                + "FROM lite_cluster_event" + where + " ORDER BY occurred_at DESC, id DESC LIMIT ? OFFSET ?", rs -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("eventId", rs.getString("event_id"));
            m.put("kind", rs.getString("kind"));
            m.put("targetId", rs.getString("target_id"));
            m.put("targetName", rs.getString("target_name"));
            m.put("ownerNodeId", rs.getString("owner_node_id"));
            m.put("ownerNodeName", rs.getString("owner_node_name"));
            m.put("state", rs.getString("state"));
            m.put("reason", rs.getString("reason"));
            m.put("detectedBy", rs.getString("detected_by"));
            m.put("occurredAt", rs.getLong("occurred_at"));
            m.put("recoveredAt", rs.getObject("recovered_at") == null ? null : rs.getLong("recovered_at"));
            m.put("durationMs", rs.getObject("duration_ms") == null ? null : rs.getLong("duration_ms"));
            m.put("detail", rs.getString("detail"));
            records.add(m);
        }, pageArgs.toArray());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("records", records);
        out.put("total", total == null ? 0 : total);
        out.put("page", p);
        out.put("size", sz);
        return out;
    }

    @Scheduled(fixedDelay = 6 * 3600_000L, initialDelay = 120_000L)
    public void cleanupOld() {
        try {
            long cutoff = System.currentTimeMillis() - retentionDays * 24L * 3600_000L;
            jdbc.update("DELETE FROM lite_cluster_event WHERE occurred_at < ?", cutoff);
            jdbc.update("DELETE FROM lite_cluster_event WHERE id NOT IN (SELECT id FROM lite_cluster_event ORDER BY occurred_at DESC, id DESC LIMIT ?)", maxRows);
        } catch (Exception e) { log.debug("清理离线记录失败：{}", e.toString()); }
    }

    /** 供测试/诊断：直接读取事件条数。 */
    int countEvents() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM lite_cluster_event", Integer.class);
        return n == null ? 0 : n;
    }
}
