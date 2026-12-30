package cn.callfans.admin.lite.cluster;

import cn.callfans.commons.utils.SecurityUtils;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 集群控制面：
 * <ul>
 *   <li>{@code /social/cluster/**}：本机页面调用（需登录）；</li>
 *   <li>{@code /team/cluster/**}：节点之间调用（集群 HTTPS 端口 13202，只放行 /team/**，X-Cluster-Token 鉴权）。</li>
 * </ul>
 */
@RestController
public class LiteClusterController {
    private static final Logger log = LoggerFactory.getLogger(LiteClusterController.class);

    private final LiteClusterIdentity identity;
    private final LiteClusterPeerService peers;
    private final LiteClusterRouteService routes;
    private final LiteClusterDeviceService devices;
    private final LiteClusterEventService events;
    private final LiteClusterServer server;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LiteClusterAuditService audit;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LiteClusterNotify clusterNotify;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.social.api.config.api.service.workstation.IMatrixQueryService matrixQueryService;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LiteClusterHeartbeatJob heartbeatJob;
    @org.springframework.beans.factory.annotation.Value("${callfans.app.version:}")
    private String appVersion;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.beans.factory.ObjectProvider<cn.callfans.admin.social.controller.device.MobileController> mobileControllerProvider;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ClusterWsBridge wsBridge;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ClusterTicketRegistry ticketRegistry;

    public LiteClusterController(LiteClusterIdentity identity, LiteClusterPeerService peers, LiteClusterRouteService routes,
                                 LiteClusterDeviceService devices, LiteClusterEventService events, LiteClusterServer server) {
        this.identity = identity;
        this.peers = peers;
        this.routes = routes;
        this.devices = devices;
        this.events = events;
        this.server = server;
    }

    private static Long currentUserId() {
        try { return SecurityUtils.getUserId(); } catch (Exception e) { return null; }
    }

    private static Map<String, Object> ok(Object data) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", 200);
        m.put("msg", "ok");
        m.put("data", data);
        return m;
    }

    private static ResponseEntity<Map<String, Object>> err(int code, String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("msg", msg);
        return ResponseEntity.status(code >= 400 && code < 600 ? code : 400).body(m);
    }

    // ───────────────────────── 本机页面 API ─────────────────────────

    @GetMapping("/social/cluster/status")
    public Object status() {
        if (currentUserId() == null) return err(401, "请先登录");
        LiteClusterCodec.NodeInfo self = peers.selfInfo();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("nodeId", self.nodeId());
        out.put("name", self.name());
        out.put("urls", self.urls());
        out.put("fingerprint", self.fingerprint());
        out.put("clusterEnabled", server.isEnabled());
        out.put("onlinePeers", peers.onlinePeers().size());
        out.put("totalPeers", peers.activePeers().size());
        out.put("sharedDevices", devices.deviceCount());
        out.put("routes", routes.listRoutes().size());
        out.put("deviceVersion", events.deviceVersion());
        out.put("deviceHash", events.deviceHash());
        out.put("appVersion", appVersion == null ? "" : appVersion);
        return ok(out);
    }

    @PostMapping("/social/cluster/node")
    public Object rename(@RequestBody(required = false) Map<String, Object> body) {
        if (currentUserId() == null) return err(401, "请先登录");
        Object n = body == null ? null : body.get("name");
        if (!(n instanceof String s) || s.isBlank()) return err(400, "请填写节点名称");
        return ok(Map.of("name", identity.rename(s)));
    }

    @PostMapping("/social/cluster/invite")
    public Object invite(@RequestBody(required = false) Map<String, Object> body) {
        Long uid = currentUserId();
        if (uid == null) return err(401, "请先登录");
        Long hours = null;
        if (body != null && body.get("hours") instanceof Number num) hours = num.longValue();
        try {
            LiteClusterPeerService.InviteView v = peers.createInvite(uid, hours);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("code", v.code());
            out.put("invite", v.invite());
            out.put("expiresAt", v.expiresAt());
            out.put("nodeId", v.nodeId());
            out.put("nodeName", v.nodeName());
            out.put("urls", v.urls());
            out.put("fingerprint", v.fingerprint());
            return ok(out);
        } catch (IllegalStateException | IllegalArgumentException e) {
            return err(400, e.getMessage());
        } catch (Exception e) {
            log.warn("生成集群邀请失败：{}", e.toString());
            return err(500, "生成集群邀请失败：" + e.getMessage());
        }
    }

    @PostMapping("/social/cluster/join")
    public Object join(@RequestBody(required = false) Map<String, Object> body) {
        if (currentUserId() == null) return err(401, "请先登录");
        Object inv = body == null ? null : body.get("invite");
        boolean manual = body != null && body.get("url") instanceof String && body.get("code") instanceof String;
        if (!manual && (!(inv instanceof String s) || s.isBlank())) return err(400, "请粘贴节点邀请串或填写地址/指纹/邀请码");
        try {
            Map<String, Object> joined = manual
                    ? peers.joinManual(String.valueOf(body.get("url")), String.valueOf(body.get("fingerprint") == null ? "" : body.get("fingerprint")),
                            String.valueOf(body.get("code")))
                    : peers.join((String) inv);
            if (heartbeatJob != null && joined != null && joined.get("nodeId") != null) {
                heartbeatJob.syncNow(String.valueOf(joined.get("nodeId")));
            }
            return ok(joined);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return err(400, e.getMessage());
        } catch (Exception e) {
            log.warn("加入集群节点失败：{}", e.toString());
            return err(500, "加入集群节点失败");
        }
    }

    @GetMapping("/social/cluster/peers")
    public Object peers() {
        if (currentUserId() == null) return err(401, "请先登录");
        return ok(peers.listView());
    }

    @DeleteMapping("/social/cluster/peers/{nodeId}")
    public Object removePeer(@PathVariable String nodeId) {
        if (currentUserId() == null) return err(401, "请先登录");
        boolean removed = peers.remove(nodeId);
        if (removed) {
            devices.removeNodeRefs(nodeId);
            if (wsBridge != null) wsBridge.closeByNode(nodeId, "节点已从集群移除");
            if (ticketRegistry != null) ticketRegistry.removeByNode(nodeId);
        }
        if (audit != null) audit.recordLocal("cluster.removePeer", nodeId, removed ? "OK" : "节点不存在");
        if (removed && clusterNotify != null) {
            clusterNotify.notify(cn.callfans.mobile.api.enums.NotifyScene.CLUSTER_PEER_REMOVED,
                    "已移除集群节点", "节点 " + nodeId + " 已从本机集群移除，其设备访问与令牌已失效",
                    Map.of("nodeId", nodeId));
        }
        return ok(Map.of("removed", removed));
    }

    /** 立即探测节点并拉取一次共享设备快照（节点面板「立即同步/重连」）。 */
    @PostMapping("/social/cluster/peers/{nodeId}/sync")
    public Object syncPeer(@PathVariable String nodeId) {
        if (currentUserId() == null) return err(401, "请先登录");
        if (heartbeatJob == null) return err(503, "心跳服务不可用");
        LiteClusterPeerService.Peer p = peers.byNodeId(nodeId);
        if (p == null || !"active".equals(p.status())) return err(404, "节点不存在");
        heartbeatJob.syncNow(nodeId);
        if (audit != null) audit.recordLocal("cluster.syncPeer", nodeId, "TRIGGERED");
        return ok(Map.of("nodeId", nodeId, "triggered", true));
    }

    @PostMapping("/social/cluster/peers/{nodeId}/permission")
    public Object permission(@PathVariable String nodeId, @RequestBody(required = false) Map<String, Object> body) {
        if (currentUserId() == null) return err(401, "请先登录");
        Object p = body == null ? null : body.get("permission");
        if (!(p instanceof String s)) return err(400, "缺少 permission");
        try {
            peers.updatePermission(nodeId, s);
            if (audit != null) audit.recordLocal("cluster.permission", nodeId + " -> " + s, "OK");
            return ok(Map.of("nodeId", nodeId, "permission", s));
        } catch (IllegalArgumentException e) {
            return err(400, e.getMessage());
        }
    }

    /** 设备管理来源节点筛选选项（当前集群共享设备按来源节点聚合）。 */
    /** 查看/设置某节点可访问的本机设备范围。 */
    @GetMapping("/social/cluster/peers/{nodeId}/devices")
    public Object peerDevices(@PathVariable String nodeId) {
        if (currentUserId() == null) return err(401, "请先登录");
        LiteClusterPeerService.Peer p = peers.byNodeId(nodeId);
        if (p == null || !"active".equals(p.status())) return err(404, "节点不存在");
        boolean scopeAll = devices.peerScopeAll(nodeId);
        List<String> allowed = devices.peerDeviceKeys(nodeId);
        List<Map<String, Object>> list = new ArrayList<>();
        for (LiteClusterDeviceService.LocalDevice d : devices.sharedLocalDevices()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("deviceKey", d.key());
            m.put("name", d.name());
            m.put("connectionType", d.connectionType());
            m.put("readonly", devices.isDeviceReadOnly(d.key()));
            m.put("allowed", scopeAll || (allowed != null && allowed.contains(d.key())));
            list.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("nodeId", nodeId);
        out.put("scopeAll", scopeAll);
        out.put("devices", list);
        return ok(out);
    }

    @PostMapping("/social/cluster/peers/{nodeId}/devices")
    public Object setPeerDevices(@PathVariable String nodeId, @RequestBody(required = false) Map<String, Object> body) {
        if (currentUserId() == null) return err(401, "请先登录");
        LiteClusterPeerService.Peer p = peers.byNodeId(nodeId);
        if (p == null || !"active".equals(p.status())) return err(404, "节点不存在");
        boolean scopeAll = body == null || !(body.get("scopeAll") instanceof Boolean b) || b;
        List<String> keys = new ArrayList<>();
        Object raw = body == null ? null : body.get("deviceKeys");
        if (raw instanceof java.util.Collection<?> col) {
            for (Object o : col) if (o != null && !String.valueOf(o).isBlank()) keys.add(String.valueOf(o));
        }
        try {
            devices.setPeerDeviceScope(nodeId, scopeAll, keys);
        } catch (Exception e) {
            return err(400, e.getMessage());
        }
        if (heartbeatJob != null) heartbeatJob.syncNow(nodeId);
        if (audit != null) audit.recordLocal("cluster.peerDeviceScope", nodeId + " scopeAll=" + scopeAll, "OK " + keys.size());
        return ok(Map.of("nodeId", nodeId, "scopeAll", scopeAll, "deviceCount", keys.size()));
    }

    @GetMapping("/social/cluster/shared-sources")
    public Object sharedSources() {
        if (currentUserId() == null) return err(401, "请先登录");
        return ok(devices.sharedSourceNodes());
    }

    /** 批量开启/关闭共享。 */
    @PostMapping("/social/cluster/devices/share-batch")
    public Object setDeviceShareBatch(@RequestBody(required = false) Map<String, Object> body) {
        if (currentUserId() == null) return err(401, "请先登录");
        Object flag = body == null ? null : body.get("shared");
        if (!(flag instanceof Boolean b)) return err(400, "缺少 shared（true/false）");
        Object rawKeys = body.get("deviceKeys");
        if (!(rawKeys instanceof java.util.Collection<?> col)) return err(400, "缺少 deviceKeys");
        List<String> keys = new ArrayList<>();
        for (Object o : col) if (o != null && !String.valueOf(o).isBlank()) keys.add(String.valueOf(o));
        if (keys.isEmpty()) return err(400, "没有选择设备");
        Long expiresAt = parseExpiresAt(body.get("expiresAt"));
        boolean readOnly = body.get("readOnly") instanceof Boolean ro && ro;
        int n = devices.setSharedBatch(keys, b, expiresAt, readOnly);
        for (String k : new LinkedHashSet<>(keys)) {
            LiteClusterDeviceService.LocalDevice d = devices.localDeviceByKey(k);
            if (d == null) continue; // 本机不存在该设备，不能广播幽灵设备事件
            events.onLocalDeviceShareChanged(k, d.name() == null || d.name().isBlank() ? k : d.name(), b);
        }
        if (audit != null) audit.recordLocal("cluster.deviceShareBatch", keys.size() + " -> " + b, "OK " + n);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("updated", n);
        out.put("shared", b);
        out.put("readonly", readOnly);
        if (expiresAt != null && b) out.put("shareExpiresAt", expiresAt);
        return ok(out);
    }

    /** 强制断开对端在当前共享设备上的运行中任务/投屏/剪贴板会话（不取消共享）。 */
    @PostMapping("/social/cluster/devices/{key:.+}/kick")
    public Object kickDeviceSessions(@PathVariable String key) {
        if (currentUserId() == null) return err(401, "请先登录");
        String k = decode(key);
        if (!devices.isNativeLocalDevice(k)) return err(400, "本机没有这个设备");
        events.stopLocalDeviceWork(k);
        if (audit != null) audit.recordLocal("cluster.deviceKick", k, "OK");
        return ok(Map.of("deviceKey", k, "stopped", true));
    }

    private static Long parseExpiresAt(Object raw) {
        if (raw == null) return null;
        if (raw instanceof Number n) return n.longValue() > 0 ? n.longValue() : null;
        try {
            long v = Long.parseLong(String.valueOf(raw).trim());
            return v > 0 ? v : null;
        } catch (Exception e) { return null; }
    }

    /** 导出最近 5000 条审计记录 CSV（带 BOM，Excel 可直接打开）。 */
    @GetMapping("/social/cluster/audit/export")
    public ResponseEntity<?> exportAudit(@RequestParam(required = false) String nodeId) {
        if (currentUserId() == null) return err(401, "请先登录");
        if (audit == null) return err(503, "审计服务不可用");
        Map<String, Object> page = audit.list(nodeId, 1, 100);
        int total = page.get("total") instanceof Number n ? n.intValue() : 0;
        int pages = Math.max(1, (total + 99) / 100);
        StringBuilder sb = new StringBuilder();
        sb.append("\uFEFF时间,节点ID,节点名称,操作,目标,结果\n");
        for (int p = 1; p <= Math.min(pages, 50); p++) {
            Map<String, Object> pg = audit.list(nodeId, p, 100);
            Object recs = pg.get("records");
            if (!(recs instanceof List<?> list)) continue;
            for (Object o : list) {
                if (!(o instanceof Map<?, ?> m)) continue;
                long at = m.get("occurredAt") instanceof Number n ? n.longValue() : 0L;
                String time = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date(at));
                sb.append(csv(time)).append(',')
                        .append(csv(m.get("nodeId"))).append(',')
                        .append(csv(m.get("nodeName"))).append(',')
                        .append(csv(m.get("action"))).append(',')
                        .append(csv(m.get("target"))).append(',')
                        .append(csv(m.get("result"))).append('\n');
            }
        }
        byte[] bytes = sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header("Content-Type", "text/csv;charset=UTF-8")
                .header("Content-Disposition", "attachment; filename=\"cluster-audit.csv\"")
                .body(bytes);
    }

    private static String csv(Object v) {
        if (v == null) return "";
        String s = String.valueOf(v);
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    @GetMapping("/social/cluster/audit")
    public Object clusterAudit(@RequestParam(required = false) String nodeId,
                               @RequestParam(defaultValue = "1") int page,
                               @RequestParam(defaultValue = "20") int size) {
        if (currentUserId() == null) return err(401, "请先登录");
        return ok(audit == null ? Map.of("records", List.of(), "total", 0, "page", 1, "size", 20) : audit.list(nodeId, page, size));
    }

    @GetMapping("/social/cluster/routes")
    public Object routes() {
        if (currentUserId() == null) return err(401, "请先登录");
        return ok(routes.listRoutes());
    }

    @PostMapping("/social/cluster/routes/refresh")
    public Object refreshRoutes() {
        if (currentUserId() == null) return err(401, "请先登录");
        return ok(Map.of("refreshed", routes.refreshAll()));
    }

    @GetMapping("/social/cluster/devices")
    public Object clusterDevices() {
        if (currentUserId() == null) return err(401, "请先登录");
        return ok(devices.aggregate());
    }

    @PostMapping("/social/cluster/devices/{key:.+}/share")
    public Object setDeviceShare(@PathVariable String key, @RequestBody(required = false) Map<String, Object> body) {
        if (currentUserId() == null) return err(401, "请先登录");
        Object flag = body == null ? null : body.get("shared");
        if (!(flag instanceof Boolean b)) return err(400, "缺少 shared（true/false）");
        Long expiresAt = parseExpiresAt(body == null ? null : body.get("expiresAt"));
        boolean readOnly = body != null && body.get("readOnly") instanceof Boolean ro ? ro : devices.isDeviceReadOnly(decode(key));
        String k = decode(key);
        if (!devices.setShared(k, b, expiresAt, readOnly)) return err(400, "本机没有这个真机设备");
        LiteClusterDeviceService.LocalDevice d = devices.localDeviceByKey(k);
        events.onLocalDeviceShareChanged(k, d == null ? k : d.name(), b);
        if (audit != null) audit.recordLocal("cluster.deviceShare", k + " -> " + b + (expiresAt == null ? "" : " until=" + expiresAt), "OK");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("deviceKey", k);
        out.put("shared", b);
        out.put("readonly", readOnly);
        if (expiresAt != null && b) out.put("shareExpiresAt", expiresAt);
        return ok(out);
    }

    @GetMapping("/social/cluster/events")
    public Object clusterEvents(@RequestParam(required = false) String kind,
                                @RequestParam(required = false) String nodeId,
                                @RequestParam(required = false) String state,
                                @RequestParam(required = false) Long from,
                                @RequestParam(required = false) Long to,
                                @RequestParam(defaultValue = "1") int page,
                                @RequestParam(defaultValue = "20") int size) {
        if (currentUserId() == null) return err(401, "请先登录");
        return ok(events.listEvents(kind, nodeId, state, from, to, page, size));
    }

    @PostMapping("/social/cluster/off")
    public Object off() {
        if (currentUserId() == null) return err(401, "请先登录");
        try { events.propagateAllUnshared(); } catch (Exception ignored) { }
        server.disable();
        identity.setEnabled(false);
        return ok(Map.of("clusterEnabled", false));
    }

    @GetMapping("/social/cluster/discover")
    public Object discover() {
        if (currentUserId() == null) return err(401, "请先登录");
        return ok(discovery == null ? List.of() : discovery.snapshot());
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LiteClusterDiscovery discovery;

    // ───────────────────────── 节点间 API（/team/cluster/**） ─────────────────────────

    private LiteClusterPeerService.Peer auth(String token) {
        try { return peers.authenticate(token); } catch (Exception e) { return null; }
    }

    @PostMapping("/team/cluster/join")
    public ResponseEntity<Map<String, Object>> joinRemote(@RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        try {
            if (!server.isEnabled()) return err(404, "本节点没有开启集群共享");
            String code = body == null ? null : body.path("code").asText(null);
            LiteClusterCodec.NodeInfo joiner = LiteClusterCodec.nodeInfo(body == null ? null : body.path("node"));
            String tokenForPeer = body == null ? null : body.path("tokenForPeer").asText(null);
            return ResponseEntity.ok(peers.handleJoin(code, joiner, tokenForPeer));
        } catch (IllegalArgumentException e) {
            return err(409, e.getMessage());
        } catch (Exception e) {
            log.warn("节点加入处理失败：{}", e.toString());
            return err(500, "节点加入处理失败");
        }
    }

    @PostMapping("/team/cluster/leave")
    public Map<String, Object> leaveRemote(@RequestHeader(value = "X-Cluster-Token", required = false) String token) {
        LiteClusterPeerService.Peer p = auth(token);
        peers.leave(token);
        if (p != null) { try { devices.removeNodeRefs(p.nodeId()); } catch (Exception ignored) { } }
        if (audit != null && p != null) audit.recordPeer(p, "cluster.leave", "本节点", "OK");
        return Map.of("code", 200);
    }

    @GetMapping("/team/cluster/heartbeat")
    public ResponseEntity<Map<String, Object>> heartbeat(@RequestHeader(value = "X-Cluster-Token", required = false) String token) {
        LiteClusterPeerService.Peer p = auth(token);
        if (p == null) return err(401, "节点身份无效");
        LiteClusterCodec.NodeInfo self = peers.selfInfo();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("nodeId", self.nodeId());
        out.put("name", self.name());
        out.put("ts", System.currentTimeMillis());
        out.put("deviceVersion", events.deviceVersion());
        out.put("deviceHash", events.deviceHash());
        out.put("deviceCount", devices.deviceCount());
        out.put("clusterEnabled", server.isEnabled());
        out.put("urls", self.urls());
        out.put("appVersion", appVersion == null ? "" : appVersion);
        return ResponseEntity.ok(out);
    }

    @PostMapping("/team/cluster/lookup")
    public ResponseEntity<Map<String, Object>> lookup(@RequestHeader(value = "X-Cluster-Token", required = false) String token,
                                                      @RequestBody(required = false) JsonNode body) {
        LiteClusterPeerService.Peer p = auth(token);
        if (p == null) return err(401, "节点身份无效");
        try {
            return ResponseEntity.ok(routes.handleLookup(body, p));
        } catch (Exception e) {
            log.warn("查链处理失败：{}", e.toString());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("code", 200);
            out.put("found", false);
            out.put("msg", "查链失败");
            return ResponseEntity.ok(out);
        }
    }

    @PostMapping("/team/cluster/bind")
    public ResponseEntity<Map<String, Object>> bind(@RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        try {
            Map<String, Object> resp = routes.handleBind(body);
            if (audit != null && body != null) {
                LiteClusterCodec.NodeInfo joiner = LiteClusterCodec.nodeInfo(body.path("node"));
                audit.record(joiner == null ? null : joiner.nodeId(), joiner == null ? "unknown" : joiner.name(),
                        "cluster.bind", body.path("deviceKey").asText(""), "OK");
            }
            return ResponseEntity.ok(resp);
        } catch (IllegalArgumentException e) {
            return err(409, e.getMessage());
        } catch (Exception e) {
            log.warn("设备绑定处理失败：{}", e.toString());
            return err(500, "绑定失败");
        }
    }

    @GetMapping("/team/cluster/devices")
    public ResponseEntity<Map<String, Object>> remoteDevices(@RequestHeader(value = "X-Cluster-Token", required = false) String token) {
        LiteClusterPeerService.Peer caller = auth(token);
        if (caller == null) return err(401, "节点身份无效");
        // 读取本机设备失败时返回 503，避免把空/残缺快照发给对端导致对端清空全部共享设备引用
        if (devices.localReadFailedRecently()) return err(503, "本机设备列表读取失败，请稍后重试");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("nodeId", identity.nodeId());
        out.put("version", events.deviceVersion());
        out.put("hash", events.deviceHash());
        List<Map<String, Object>> list = new ArrayList<>();
        for (LiteClusterDeviceService.LocalDevice d : devices.sharedLocalDevicesForPeer(caller.nodeId())) list.add(d.toMap());
        if (devices.localReadFailedRecently()) return err(503, "本机设备列表读取失败，请稍后重试");
        out.put("devices", list);
        return ResponseEntity.ok(out);
    }

    @GetMapping("/team/cluster/local-devices")
    public ResponseEntity<Map<String, Object>> localDevices(@RequestHeader(value = "X-Cluster-Token", required = false) String token) {
        LiteClusterPeerService.Peer caller = auth(token);
        if (caller == null) return err(401, "节点身份无效");
        List<Map<String, Object>> list = new ArrayList<>();
        for (LiteClusterDeviceService.LocalDevice d : devices.sharedLocalDevicesForPeer(caller.nodeId())) list.add(d.toMap());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("devices", list);
        return ResponseEntity.ok(out);
    }

    @GetMapping("/team/cluster/device/{key:.+}/exists")
    public ResponseEntity<Map<String, Object>> exists(@RequestHeader(value = "X-Cluster-Token", required = false) String token,
                                                      @PathVariable String key) {
        LiteClusterPeerService.Peer caller = auth(token);
        if (caller == null) return err(401, "节点身份无效");
        String k = decode(key);
        if (!devices.peerCanAccess(caller.nodeId(), k)) {
            return ResponseEntity.ok(Map.of("code", 200, "exists", false, "shared", false, "busy", false));
        }
        // 本机设备读取失败时返回 503，不能当成 exists=false 让对端误以为设备已结束共享
        Map<String, Object> info = routes.existsInfo(k);
        if (devices.localReadFailedRecently()) return err(503, "本机设备列表读取失败，请稍后重试");
        return ResponseEntity.ok(info);
    }

    /** 对端获取本机共享设备的完整详情（矩阵右侧详情面板实时查询归属节点用）。 */
    @GetMapping("/team/cluster/device/{key:.+}/detail")
    public ResponseEntity<?> remoteDeviceDetail(@PathVariable String key,
                                                @RequestHeader(value = "X-Cluster-Token", required = false) String token) {
        LiteClusterPeerService.Peer caller = auth(token);
        if (caller == null) return err(401, "节点身份无效");
        if (matrixQueryService == null) return err(503, "设备详情服务不可用");
        String k = decode(key);
        if (!devices.peerCanAccess(caller.nodeId(), k)) return err(403, "该节点无权访问此设备");
        if (devices.localReadFailedRecently()) return err(503, "本机设备读取失败，请稍后重试");
        Long localId = devices.findSharedLocalDeviceId(k);
        if (devices.localReadFailedRecently()) return err(503, "本机设备读取失败，请稍后重试");
        if (localId == null) return err(404, "设备不存在或未共享");
        try {
            return ResponseEntity.ok(matrixQueryService.getDeviceDetail(String.valueOf(localId)));
        } catch (Exception e) {
            log.warn("获取共享设备详情失败 {}：{}", k, e.toString());
            return err(404, e.getMessage() == null ? "设备不存在" : e.getMessage());
        }
    }

    /** 集群排障：返回本机最近任务/任务日志状态与失败原因（只给已认证集群节点，不含脚本敏感参数）。 */
    @GetMapping("/team/cluster/diagnostics/tasks")
    public ResponseEntity<Map<String, Object>> diagnosticsTasks(@RequestHeader(value = "X-Cluster-Token", required = false) String token,
                                                                @RequestParam(defaultValue = "15") int limit) {
        if (auth(token) == null) return err(401, "节点身份无效");
        if (jdbc == null) return err(503, "数据库不可用");
        int n = Math.max(1, Math.min(limit, 50));
        try {
            List<Map<String, Object>> tasks = jdbc.queryForList(
                    "SELECT id, title, task_status, device_id, device_ip, rpa_job_id, program_id, create_time, update_time, task_data "
                            + "FROM social_system_task WHERE deleted=0 ORDER BY create_time DESC, id DESC LIMIT ?", n);
            for (Map<String, Object> t : tasks) {
                Object raw = t.remove("task_data");
                String asyncError = null;
                if (raw != null) {
                    try {
                        JsonNode data = new com.fasterxml.jackson.databind.ObjectMapper().readTree(String.valueOf(raw));
                        asyncError = data.path("_async_error").asText(null);
                    } catch (Exception ignored) { }
                }
                t.put("asyncError", asyncError);
            }
            List<Map<String, Object>> logs = jdbc.queryForList(
                    "SELECT id, system_task_id, task_status, device_id, device_ip, rpa_job_id, rpa_task_id, fail_reason, "
                            + "substr(COALESCE(ai_log,''),1,600) AS ai_log, create_time, update_time "
                            + "FROM social_system_task_log WHERE deleted=0 ORDER BY id DESC LIMIT ?", n * 3);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("code", 200);
            out.put("tasks", tasks);
            out.put("logs", logs);
            return ResponseEntity.ok(out);
        } catch (Exception e) {
            return err(500, "读取诊断数据失败：" + e.getClass().getSimpleName());
        }
    }

    /** 归属节点代执行任务完成后回调：复用本地任务回调链路推进任务/日志终态（幂等）。 */
    @PostMapping("/team/cluster/rpa/callback")
    public ResponseEntity<Map<String, Object>> rpaCallback(@RequestHeader(value = "X-Cluster-Token", required = false) String token,
                                                           @RequestBody(required = false) JsonNode body) {
        LiteClusterPeerService.Peer cbPeer = auth(token);
        if (cbPeer == null) return err(401, "节点身份无效");
        if (!LiteClusterPeerService.PERM_OPERATE.equalsIgnoreCase(cbPeer.permission())) return err(403, "该节点是只读权限，不能回传任务终态");
        cn.callfans.admin.social.controller.device.MobileController mobileController =
                mobileControllerProvider == null ? null : mobileControllerProvider.getIfAvailable();
        if (mobileController == null) return err(503, "任务回调服务不可用");
        String jobId = body == null ? "" : body.path("rpaJobId").asText("").trim();
        String state = body == null ? "" : body.path("state").asText("").trim();
        if (jobId.isEmpty() || state.isEmpty()) return err(400, "缺少 rpaJobId 或 state");
        try {
            cn.callfans.admin.social.controller.device.req.RpaTaskCallbackReq req =
                    new cn.callfans.admin.social.controller.device.req.RpaTaskCallbackReq();
            req.setRpaJobId(jobId);
            req.setState(state);
            if (body.hasNonNull("endTime")) req.setEndTime(body.path("endTime").asLong());
            mobileController.rpaTaskCallback(req);
            return ResponseEntity.ok(Map.of("code", 200, "msg", "ok"));
        } catch (Exception e) {
            log.warn("处理集群任务完成回调失败 {}：{}", jobId, e.toString());
            return err(500, "处理任务回调失败");
        }
    }

    @PostMapping("/team/cluster/events")
    public ResponseEntity<Map<String, Object>> events(@RequestHeader(value = "X-Cluster-Token", required = false) String token,
                                                      @RequestBody(required = false) JsonNode body) {
        LiteClusterPeerService.Peer p = auth(token);
        if (p == null) return err(401, "节点身份无效");
        try {
            if (body != null) events.handleIncomingEvents(p, body.path("events"));
            return ResponseEntity.ok(Map.of("code", 200));
        } catch (Exception e) {
            log.warn("处理节点事件失败：{}", e.toString());
            return ResponseEntity.ok(Map.of("code", 200));
        }
    }

    private static String decode(String s) {
        try { return URLDecoder.decode(s, StandardCharsets.UTF_8); } catch (Exception e) { return s; }
    }
}
