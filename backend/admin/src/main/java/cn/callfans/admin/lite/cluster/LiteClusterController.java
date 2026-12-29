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
    private cn.callfans.social.api.config.api.service.workstation.IMatrixQueryService matrixQueryService;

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
        if (!(inv instanceof String s) || s.isBlank()) return err(400, "请粘贴节点邀请串");
        try {
            return ok(peers.join(s));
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
        if (removed) devices.removeNodeRefs(nodeId);
        if (audit != null) audit.recordLocal("cluster.removePeer", nodeId, removed ? "OK" : "节点不存在");
        return ok(Map.of("removed", removed));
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
    @GetMapping("/social/cluster/shared-sources")
    public Object sharedSources() {
        if (currentUserId() == null) return err(401, "请先登录");
        return ok(devices.sharedSourceNodes());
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
        String k = decode(key);
        if (!devices.setShared(k, b)) return err(400, "本机没有这个真机设备");
        LiteClusterDeviceService.LocalDevice d = devices.localDeviceByKey(k);
        events.onLocalDeviceShareChanged(k, d == null ? k : d.name(), b);
        if (audit != null) audit.recordLocal("cluster.deviceShare", k + " -> " + b, "OK");
        return ok(Map.of("deviceKey", k, "shared", b));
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
        if (auth(token) == null) return err(401, "节点身份无效");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("nodeId", identity.nodeId());
        out.put("version", events.deviceVersion());
        out.put("hash", events.deviceHash());
        List<Map<String, Object>> list = new ArrayList<>();
        for (LiteClusterDeviceService.LocalDevice d : devices.sharedLocalDevices()) list.add(d.toMap());
        out.put("devices", list);
        return ResponseEntity.ok(out);
    }

    @GetMapping("/team/cluster/local-devices")
    public ResponseEntity<Map<String, Object>> localDevices(@RequestHeader(value = "X-Cluster-Token", required = false) String token) {
        if (auth(token) == null) return err(401, "节点身份无效");
        List<Map<String, Object>> list = new ArrayList<>();
        for (LiteClusterDeviceService.LocalDevice d : devices.sharedLocalDevices()) list.add(d.toMap());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("code", 200);
        out.put("devices", list);
        return ResponseEntity.ok(out);
    }

    @GetMapping("/team/cluster/device/{key:.+}/exists")
    public ResponseEntity<Map<String, Object>> exists(@RequestHeader(value = "X-Cluster-Token", required = false) String token,
                                                      @PathVariable String key) {
        if (auth(token) == null) return err(401, "节点身份无效");
        return ResponseEntity.ok(routes.existsInfo(decode(key)));
    }

    /** 对端获取本机共享设备的完整详情（矩阵右侧详情面板实时查询归属节点用）。 */
    @GetMapping("/team/cluster/device/{key:.+}/detail")
    public ResponseEntity<?> remoteDeviceDetail(@PathVariable String key,
                                                @RequestHeader(value = "X-Cluster-Token", required = false) String token) {
        if (auth(token) == null) return err(401, "节点身份无效");
        if (matrixQueryService == null) return err(503, "设备详情服务不可用");
        String k = decode(key);
        Long localId = devices.findSharedLocalDeviceId(k);
        if (localId == null) return err(404, "设备不存在或未共享");
        try {
            return ResponseEntity.ok(matrixQueryService.getDeviceDetail(String.valueOf(localId)));
        } catch (Exception e) {
            log.warn("获取共享设备详情失败 {}：{}", k, e.toString());
            return err(404, e.getMessage() == null ? "设备不存在" : e.getMessage());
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
