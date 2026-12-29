package cn.callfans.admin.lite.cluster;

import cn.callfans.admin.lite.LiteAdbDeviceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 本机共享设备清单、设备摘要、远端设备虚拟引用（lite_cluster_device_ref）与聚合视图。
 * 设备全局键 = 序列号（USB 序列号 / WiFi 的 ip:port），与 RPA 任务 phones_run 使用同一个值。
 */
@Service
public class LiteClusterDeviceService {
    private static final Logger log = LoggerFactory.getLogger(LiteClusterDeviceService.class);

    public record LocalDevice(String key, String name, String connectionType, String status, long deviceId,
                              String ip, Integer port, String model, String brand, String android,
                              boolean shared, boolean busy) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("deviceKey", key);
            m.put("name", name);
            m.put("connectionType", connectionType);
            m.put("status", status);
            m.put("deviceId", deviceId);
            m.put("ip", ip);
            m.put("port", port);
            m.put("model", model);
            m.put("brand", brand);
            m.put("android", android);
            m.put("shared", shared);
            m.put("busy", busy);
            return m;
        }
    }

    public record RefDevice(long id, String nodeId, String deviceKey, Long remoteDeviceId, String name,
                            String connectionType, String status, Long lastSeenAt) { }

    /** 归属节点返回的设备状态（exists / busy 等）。 */
    public record RemoteStatus(boolean exists, boolean shared, boolean busy, String status, String connectionType, String deviceName) {
        public static RemoteStatus missing() { return new RemoteStatus(false, false, false, "OFFLINE", "usb", null); }
    }

    private final JdbcTemplate jdbc;
    private final LiteClusterPeerService peers;
    private final LiteClusterIdentity identity;
    /** 用 ObjectProvider 延迟获取，避免与 LiteAdbDeviceService → LiteClusterEventService 形成构造期循环依赖。 */
    @Autowired(required = false)
    private org.springframework.beans.factory.ObjectProvider<LiteAdbDeviceService> adbProvider;
    @Autowired(required = false)
    private org.springframework.beans.factory.ObjectProvider<cn.callfans.admin.lite.LiteScriptRunner> runnerProvider;
    @Autowired(required = false)
    private org.springframework.beans.factory.ObjectProvider<cn.callfans.admin.lite.LiteStreamService> streamProvider;
    @Autowired(required = false)
    private org.springframework.beans.factory.ObjectProvider<cn.callfans.admin.lite.LiteClipboardService> clipboardProvider;
    private LiteAdbDeviceService adbForTest;

    public LiteClusterDeviceService(JdbcTemplate jdbc, LiteClusterPeerService peers, LiteClusterIdentity identity) {
        this.jdbc = jdbc;
        this.peers = peers;
        this.identity = identity;
    }

    private LiteAdbDeviceService adb() {
        if (adbForTest != null) return adbForTest;
        return adbProvider == null ? null : adbProvider.getIfAvailable();
    }

    /** 单测用：注入/替换 adb 服务。 */
    public void setAdbForTest(LiteAdbDeviceService adb) { this.adbForTest = adb; }

    public boolean adbAvailable() { return adb() != null; }

    /** 应用启动时把已有共享引用补齐成影子行（升级后/重启后无需等心跳快照）。 */
    @jakarta.annotation.PostConstruct
    void materializeExistingRefs() {
        try {
            for (RefDevice r : allRefs()) {
                syncShadowDevice(r.id(), r.deviceKey(), r.name(), r.status(), null, null, null, null, null);
            }
        } catch (Exception ignored) { }
    }

    /** 该设备是否允许集群共享（没有记录默认共享）。 */
    public boolean isShared(String key) {
        if (key == null) return false;
        try {
            List<Integer> rows = jdbc.query("SELECT shared FROM lite_cluster_device_share WHERE device_key = ?",
                    (rs, i) -> rs.getInt(1), key);
            return rows.isEmpty() || rows.get(0) != 0;
        } catch (Exception e) {
            return true;
        }
    }

    /** 设置设备是否共享给集群；返回是否写入成功。 */
    public boolean setShared(String key, boolean shared) {
        if (key == null || key.isBlank()) return false;
        try {
            // 确认是本机真机设备
            if (!hasRealDeviceRow(key)) return false;
            jdbc.update("INSERT OR REPLACE INTO lite_cluster_device_share (device_key, shared, updated_at) VALUES (?,?,?)",
                    key, shared ? 1 : 0, System.currentTimeMillis());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 集群忙碌判定：有运行/排队任务，或有活跃实时投屏/剪贴板会话。 */
    public boolean isBusy(String key) {
        if (key == null) return false;
        try {
            var runner = runnerProvider == null ? null : runnerProvider.getIfAvailable();
            if (runner != null && runner.isDeviceBusy(key)) return true;
            var streams = streamProvider == null ? null : streamProvider.getIfAvailable();
            if (streams != null && streams.hasActiveStream(key)) return true;
            var clipboard = clipboardProvider == null ? null : clipboardProvider.getIfAvailable();
            return clipboard != null && clipboard.hasActiveSession(key);
        } catch (Exception e) {
            return false;
        }
    }

    /** 本机可对外声称归属的设备：共享开启，且本机 adb 在线或本机原生（非拉取副本）设备记录。 */
    public boolean claimableLocally(String key) {
        if (key == null || !isShared(key)) return false;
        return ownsLocal(key) || isNativeLocalDevice(key);
    }

    /** 本机当前允许集群共享的设备。 */
    public List<LocalDevice> sharedLocalDevices() {
        List<LocalDevice> out = new ArrayList<>();
        for (LocalDevice d : localDevices()) if (d.shared()) out.add(d);
        return out;
    }

    public int sharedDeviceCount() { return sharedLocalDevices().size(); }

    /** 集群 API 用：只找已共享的本机设备 id。 */
    public Long findSharedLocalDeviceId(String key) {
        return isShared(key) ? findLocalDeviceId(key) : null;
    }

    // ------------------------------------------------------------------ 本机设备

    /** 本机 adb 当前真正在线的序列号（可能比 DB 更新）。 */
    public boolean ownsLocal(String key) {
        if (key == null || key.isBlank()) return false;
        LiteAdbDeviceService adb = adb();
        if (adb != null) return adb.ownedSerials().contains(key);
        for (LocalDevice d : localDevices()) if (d.key().equals(key) && "ONLINE".equalsIgnoreCase(d.status())) return true;
        return false;
    }

    public List<LocalDevice> localDevices() {
        List<LocalDevice> out = new ArrayList<>();
        Map<String, Boolean> shareFlags = new HashMap<>();
        try {
            jdbc.query("SELECT device_key, shared FROM lite_cluster_device_share", rs -> {
                shareFlags.put(rs.getString(1), rs.getInt(2) != 0);
            });
        } catch (Exception ignored) { }
        try {
            jdbc.query("SELECT id, device_code, device_name, asset_source, device_status, device_ip, device_port, model, brand, system_version "
                            + "FROM mobile_device WHERE deleted = 0 AND is_real_phone = '1' AND asset_source IN ('LOCAL_USB','LOCAL_LAN') ORDER BY id",
                    rs -> {
                        String src = String.valueOf(rs.getString("asset_source"));
                        String key = rs.getString("device_code");
                        if (key == null || key.isBlank()) return;
                        Object port = rs.getObject("device_port");
                        out.add(new LocalDevice(key, rs.getString("device_name"), "LOCAL_LAN".equalsIgnoreCase(src) ? "wifi" : "usb",
                                rs.getString("device_status"), rs.getLong("id"), rs.getString("device_ip"),
                                port == null ? null : ((Number) port).intValue(), rs.getString("model"), rs.getString("brand"),
                                rs.getString("system_version"), shareFlags.getOrDefault(key, true), isBusy(key)));
                    });
        } catch (Exception e) {
            log.debug("读取本机共享设备失败：{}", e.toString());
        }
        return out;
    }

    public LocalDevice localDeviceByKey(String key) {
        if (key == null) return null;
        for (LocalDevice d : localDevices()) if (d.key().equals(key)) return d;
        return null;
    }

    /** 本机是否有这个设备的原生记录。 */
    public boolean isNativeLocalDevice(String key) {
        if (key == null) return false;
        try {
            Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE deleted=0 AND is_real_phone='1' AND asset_source IN ('LOCAL_USB','LOCAL_LAN') AND device_code=?", Integer.class, key);
            return total != null && total > 0;
        } catch (Exception e) { return false; }
    }

    /** 本机是否有该 key 的真机记录。 */
    public boolean hasRealDeviceRow(String key) {
        if (key == null) return false;
        try {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE deleted=0 AND is_real_phone='1' AND asset_source IN ('LOCAL_USB','LOCAL_LAN') AND device_code=?", Integer.class, key);
            return n != null && n > 0;
        } catch (Exception e) { return false; }
    }

    public Long findLocalDeviceId(String key) {
        if (key == null) return null;
        try {
            List<Long> ids = jdbc.queryForList(
                    "SELECT id FROM mobile_device WHERE deleted=0 AND is_real_phone='1' AND asset_source IN ('LOCAL_USB','LOCAL_LAN') AND device_code=? ORDER BY id LIMIT 1",
                    Long.class, key);
            return ids.isEmpty() ? null : ids.get(0);
        } catch (Exception e) { return null; }
    }

    public Map<String, Object> localSnapshot() {
        List<Map<String, Object>> arr = new ArrayList<>();
        for (LocalDevice d : sharedLocalDevices()) arr.add(d.toMap());
        return Map.of("devices", arr);
    }

    public String deviceHash() {
        List<LocalDevice> list = new ArrayList<>(sharedLocalDevices());
        list.sort(Comparator.comparing(LocalDevice::key));
        StringBuilder sb = new StringBuilder();
        for (LocalDevice d : list) sb.append(d.key()).append(':').append(d.status()).append(':').append(d.busy() ? '1' : '0').append('|');
        return LiteClusterCodec.sha256Hex(sb.toString()).substring(0, 16);
    }

    public int deviceCount() { return sharedDeviceCount(); }

    // ------------------------------------------------------------------ 远端设备引用

    /** 远端设备虚拟引用 id 的起始值：远高于本机 mobile_device 自增 id，避免和本机设备 id 撞车（< 2^53，前端 number 安全）。 */
    public static final long REF_ID_BASE = 1_000_000_000_000L;
    /** 集群共享设备的影子记录统一挂到固定的“集群共享设备”合成芯片/节点下，只用于矩阵/设备管理展示。 */
    public static final long SHARED_ARM_ID = 900_000_000_000_001L;
    public static final long SHARED_NODE_ID = 900_000_000_000_002L;
    public static final String ASSET_SOURCE_SHARED = "CLUSTER_SHARED";
    public static final String SHARED_GROUP_NAME = "集群共享设备";

    public void upsertRef(String nodeId, String deviceKey, Long remoteDeviceId, String name, String connectionType, String status) {
        upsertRef(nodeId, deviceKey, remoteDeviceId, name, connectionType, status, null, null, null, null, null);
    }

    /** 同步远端设备引用，并把完整基础信息镜像到 mobile_device（挂合成“集群共享设备”节点，供矩阵/设备管理展示）。 */
    public void upsertRef(String nodeId, String deviceKey, Long remoteDeviceId, String name, String connectionType, String status,
                          String ip, Integer port, String model, String brand, String android) {
        if (nodeId == null || deviceKey == null) return;
        long now = System.currentTimeMillis();
        List<Long> ids = jdbc.query("SELECT id FROM lite_cluster_device_ref WHERE node_id=? AND device_key=?", (rs, i) -> rs.getLong(1), nodeId, deviceKey);
        long refId;
        if (ids.isEmpty()) {
            Long max = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM lite_cluster_device_ref", Long.class);
            refId = Math.max(REF_ID_BASE, (max == null ? 0L : max) + 1);
            jdbc.update("INSERT INTO lite_cluster_device_ref (id, node_id, device_key, remote_device_id, name, connection_type, status, last_seen_at) VALUES (?,?,?,?,?,?,?,?)",
                    refId, nodeId, deviceKey, remoteDeviceId, trim(name, 120), connectionType, status, now);
        } else {
            refId = ids.get(0);
            jdbc.update("UPDATE lite_cluster_device_ref SET remote_device_id = COALESCE(?, remote_device_id), name = COALESCE(?, name), connection_type = COALESCE(?, connection_type), status = ?, last_seen_at = ? WHERE id = ?",
                    remoteDeviceId, trim(name, 120), connectionType, status, now, refId);
        }
        syncShadowDevice(refId, deviceKey, name, status, ip, port, model, brand, android);
    }

    private void ensureSharedPoolRows() {
        Integer arm = jdbc.queryForObject("SELECT COUNT(*) FROM mobile_arm_server WHERE id=?", Integer.class, SHARED_ARM_ID);
        if (arm == null || arm == 0) {
            jdbc.update("INSERT INTO mobile_arm_server (id, arm_name, arm_state, address, create_time, chip_code, node_user, node_passwd, arm_port, arm_area, creator_id, description, deleted) "
                            + "VALUES (?,?, 'ONLINE', '', datetime('now','localtime'), NULL, '', '', '0', '', '1', ?, 0)",
                    SHARED_ARM_ID, SHARED_GROUP_NAME, "Lite 集群共享设备聚合分组");
        }
        Integer node = jdbc.queryForObject("SELECT COUNT(*) FROM mobile_arm_node WHERE id=?", Integer.class, SHARED_NODE_ID);
        if (node == null || node == 0) {
            jdbc.update("INSERT INTO mobile_arm_node (id, node_name, node_code, node_address, node_state, image_num, is_lock, arm_id, create_time, deleted) "
                            + "VALUES (?, ?, 999999, ?, 'ONLINE', 0, 0, ?, datetime('now','localtime'), 0)",
                    SHARED_NODE_ID, SHARED_GROUP_NAME, SHARED_GROUP_NAME, SHARED_ARM_ID);
        }
    }

    /**
     * 把远端共享设备镜像成一行 mobile_device（id = 引用 id），使矩阵、设备管理、任务选设备等现有链路直接可见。
     * 同一序列号已有本机真机时本机优先，不生成远端影子行。
     */
    private void syncShadowDevice(long shadowId, String deviceKey, String name, String status,
                                  String ip, Integer port, String model, String brand, String android) {
        if (deviceKey == null || deviceKey.isBlank()) return;
        try {
            Integer local = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM mobile_device WHERE deleted=0 AND asset_source IN ('LOCAL_USB','LOCAL_LAN') AND device_code=? AND id<>?",
                    Integer.class, deviceKey, shadowId);
            if (local != null && local > 0) {
                jdbc.update("DELETE FROM mobile_device WHERE id=? AND asset_source=?", shadowId, ASSET_SOURCE_SHARED);
                return;
            }
            ensureSharedPoolRows();
            String st = status == null || status.isBlank() ? "OFFLINE" : status.trim().toUpperCase(Locale.ROOT);
            String nm = name == null || name.isBlank() ? deviceKey : name.trim();
            String portStr = port == null ? null : String.valueOf(port);
            String category = brand != null && !brand.isBlank() ? brand : model;
            Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE id=?", Integer.class, shadowId);
            if (exists == null || exists == 0) {
                jdbc.update("INSERT INTO mobile_device (id, device_code, device_name, device_aliases, device_mode, model, model_name, brand, manufacturer, device_category, "
                                + "device_ip, device_port, conn_ip, system_version, device_status, create_time, creator_id, deleted, is_real_phone, serial_number, asset_source, "
                                + "arm_id, node_id, node_ip, deployed, is_lock, remark, risk_status, is_bind_account, relation_status, battery, device_no) "
                                + "VALUES (?,?,?,?,?,?,?,?,?,?, ?,?,?,?,?, datetime('now','localtime'), '1', 0, '1', ?, ?, ?,?,?, 1, '0', '', 'NONE', 'UNUSED', 'UNUSED', '100%', '')",
                        shadowId, deviceKey, nm, nm, model, model, model, brand, brand, category,
                        ip, portStr, ip, android, st, deviceKey, ASSET_SOURCE_SHARED, SHARED_ARM_ID, SHARED_NODE_ID, "");
            } else {
                jdbc.update("UPDATE mobile_device SET device_code=?, device_name=COALESCE(?, device_name), device_aliases=COALESCE(?, device_aliases), "
                                + "device_status=?, device_ip=COALESCE(?, device_ip), device_port=COALESCE(?, device_port), conn_ip=COALESCE(?, conn_ip), "
                                + "model=COALESCE(?, model), model_name=COALESCE(?, model_name), brand=COALESCE(?, brand), manufacturer=COALESCE(?, manufacturer), "
                                + "device_category=COALESCE(?, device_category), system_version=COALESCE(?, system_version), device_mode=COALESCE(?, device_mode), "
                                + "serial_number=?, is_real_phone='1', asset_source=?, arm_id=?, node_id=?, deleted=0, update_time=datetime('now','localtime') WHERE id=?",
                        deviceKey, nm, nm, st, ip, portStr, ip, model, model, brand, brand, category, android, model,
                        deviceKey, ASSET_SOURCE_SHARED, SHARED_ARM_ID, SHARED_NODE_ID, shadowId);
            }
        } catch (Exception e) {
            log.debug("同步共享设备影子记录失败 {}：{}", deviceKey, e.toString());
        }
    }

    private void deleteShadowDevices(java.util.Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) return;
        for (Long id : ids) {
            if (id == null) continue;
            try { jdbc.update("DELETE FROM mobile_device WHERE id=? AND asset_source=?", id, ASSET_SOURCE_SHARED); } catch (Exception ignored) { }
        }
    }

    public RefDevice refById(long id) {
        try {
            List<RefDevice> rows = jdbc.query("SELECT id, node_id, device_key, remote_device_id, name, connection_type, status, last_seen_at FROM lite_cluster_device_ref WHERE id=?",
                    (rs, i) -> new RefDevice(rs.getLong(1), rs.getString(2), rs.getString(3),
                            rs.getObject(4) == null ? null : ((Number) rs.getObject(4)).longValue(), rs.getString(5), rs.getString(6), rs.getString(7),
                            rs.getObject(8) == null ? null : ((Number) rs.getObject(8)).longValue()), id);
            return rows.isEmpty() ? null : rows.get(0);
        } catch (Exception e) { return null; }
    }

    public List<RefDevice> refsByNode(String nodeId) {
        List<RefDevice> out = new ArrayList<>();
        try {
            jdbc.query("SELECT id, node_id, device_key, remote_device_id, name, connection_type, status, last_seen_at FROM lite_cluster_device_ref WHERE node_id=?",
                    rs -> {
                        out.add(new RefDevice(rs.getLong(1), rs.getString(2), rs.getString(3),
                                rs.getObject(4) == null ? null : ((Number) rs.getObject(4)).longValue(), rs.getString(5), rs.getString(6), rs.getString(7),
                                rs.getObject(8) == null ? null : ((Number) rs.getObject(8)).longValue()));
                    }, nodeId);
        } catch (Exception ignored) { }
        return out;
    }

    public RefDevice refByNodeAndKey(String nodeId, String key) {
        for (RefDevice r : refsByNode(nodeId)) if (r.deviceKey().equals(key)) return r;
        return null;
    }

    public void updateRefStatus(String nodeId, String key, String status) {
        try { jdbc.update("UPDATE lite_cluster_device_ref SET status=?, last_seen_at=? WHERE node_id=? AND device_key=?", status, System.currentTimeMillis(), nodeId, key); } catch (Exception ignored) { }
        try {
            List<Long> ids = jdbc.queryForList("SELECT id FROM lite_cluster_device_ref WHERE node_id=? AND device_key=?", Long.class, nodeId, key);
            if (!ids.isEmpty()) {
                jdbc.update("UPDATE mobile_device SET device_status=?, update_time=datetime('now','localtime') WHERE id=? AND asset_source=?",
                        status == null ? "OFFLINE" : status.trim().toUpperCase(Locale.ROOT), ids.get(0), ASSET_SOURCE_SHARED);
            }
        } catch (Exception ignored) { }
    }

    public void markNodeRefsOffline(String nodeId) {
        try { jdbc.update("UPDATE mobile_device SET device_status='OFFLINE', update_time=datetime('now','localtime') WHERE asset_source=? AND id IN (SELECT id FROM lite_cluster_device_ref WHERE node_id=?)", ASSET_SOURCE_SHARED, nodeId); } catch (Exception ignored) { }
        try { jdbc.update("UPDATE lite_cluster_device_ref SET status='OFFLINE' WHERE node_id=? AND COALESCE(status,'')<>'OFFLINE'", nodeId); } catch (Exception ignored) { }
    }

    public void removeNodeRefs(String nodeId) {
        try {
            List<Long> ids = jdbc.queryForList("SELECT id FROM lite_cluster_device_ref WHERE node_id=?", Long.class, nodeId);
            deleteShadowDevices(ids);
        } catch (Exception ignored) { }
        try { jdbc.update("DELETE FROM lite_cluster_device_ref WHERE node_id=?", nodeId); } catch (Exception ignored) { }
    }

    public RefDevice removeRef(String nodeId, String key) {
        RefDevice old = refByNodeAndKey(nodeId, key);
        try { jdbc.update("DELETE FROM lite_cluster_device_ref WHERE node_id=? AND device_key=?", nodeId, key); } catch (Exception ignored) { }
        if (old != null) deleteShadowDevices(List.of(old.id()));
        return old;
    }

    /** 本机出现了同序列号的真机：本机优先，移除远端影子行（引用保留用于路由判断）。 */
    public void hideShadowForLocalDevice(String deviceKey) {
        if (deviceKey == null || deviceKey.isBlank()) return;
        try {
            jdbc.update("DELETE FROM mobile_device WHERE asset_source=? AND device_code=?", ASSET_SOURCE_SHARED, deviceKey);
        } catch (Exception ignored) { }
    }

    /** 聚合视图：本机设备 + 远端引用（带归属节点名称/在线状态与路由类型）。 */
    public List<Map<String, Object>> aggregate() {
        identity.ensure();
        List<Map<String, Object>> out = new ArrayList<>();
        String selfId = identity.nodeId(), selfName = identity.name();
        for (LocalDevice d : localDevices()) {
            Map<String, Object> m = d.toMap();
            m.put("ownerNodeId", selfId);
            m.put("ownerName", selfName);
            m.put("self", true);
            m.put("refId", null);
            m.put("routeType", "local");
            if (!d.shared()) m.put("taskNote", "设备已关闭集群共享");
            out.add(m);
        }
        Map<String, LiteClusterPeerService.Peer> peerMap = new HashMap<>();
        for (LiteClusterPeerService.Peer p : peers.activePeers()) peerMap.put(p.nodeId(), p);
        Map<String, Map<String, Object>> routes = new HashMap<>();
        try {
            for (Map<String, Object> r : jdbc.queryForList("SELECT device_key, direct, discovery_path, status FROM lite_cluster_route")) {
                routes.put(String.valueOf(r.get("device_key")), r);
            }
        } catch (Exception ignored) { }
        for (RefDevice r : allRefs()) {
            LiteClusterPeerService.Peer p = peerMap.get(r.nodeId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("deviceKey", r.deviceKey());
            m.put("name", r.name());
            m.put("connectionType", r.connectionType());
            m.put("status", r.status());
            m.put("deviceId", r.id());       // 前端继续用 /social/lite/device/{id}/...
            m.put("refId", r.id());
            m.put("remoteDeviceId", r.remoteDeviceId());
            m.put("ownerNodeId", r.nodeId());
            m.put("ownerName", p == null ? r.nodeId() : p.name());
            m.put("ownerOnline", p != null && p.online());
            m.put("self", false);
            Map<String, Object> route = routes.get(r.deviceKey());
            m.put("routeType", route == null ? "none" : (route.get("direct") != null && ((Number) route.get("direct")).intValue() == 1 ? "direct" : "cached"));
            m.put("routePath", route == null ? null : route.get("discovery_path"));
            m.put("lastSeenAt", r.lastSeenAt());
            m.put("remoteTaskHint", "任务将在设备归属节点执行；脚本内不要依赖归属节点的账号/任务数据回调");
            out.add(m);
        }
        return out;
    }

    public List<RefDevice> allRefs() {
        List<RefDevice> out = new ArrayList<>();
        try {
            jdbc.query("SELECT id, node_id, device_key, remote_device_id, name, connection_type, status, last_seen_at FROM lite_cluster_device_ref ORDER BY node_id, name",
                    rs -> {
                        out.add(new RefDevice(rs.getLong(1), rs.getString(2), rs.getString(3),
                                rs.getObject(4) == null ? null : ((Number) rs.getObject(4)).longValue(), rs.getString(5), rs.getString(6), rs.getString(7),
                                rs.getObject(8) == null ? null : ((Number) rs.getObject(8)).longValue()));
                    });
        } catch (Exception ignored) { }
        return out;
    }

    /** 共享设备展示扩展信息（来源节点、在线状态）。 */
    public record SharedInfo(long deviceId, String nodeId, String ownerNodeName, String deviceKey, boolean ownerOnline,
                             String connectionType, Long lastSeenAt) { }

    public Map<Long, SharedInfo> sharedInfoByIds(Collection<Long> ids) {
        Map<Long, SharedInfo> out = new HashMap<>();
        if (ids == null || ids.isEmpty()) return out;
        try {
            StringBuilder ph = new StringBuilder();
            List<Object> args = new ArrayList<>();
            for (Long id : ids) {
                if (id == null) continue;
                if (ph.length() > 0) ph.append(',');
                ph.append('?');
                args.add(id);
            }
            if (args.isEmpty()) return out;
            jdbc.query("SELECT r.id, r.node_id, r.device_key, COALESCE(p.name, r.node_id) AS owner_name, COALESCE(p.online, 0) AS online, "
                            + "r.connection_type, r.last_seen_at "
                            + "FROM lite_cluster_device_ref r LEFT JOIN lite_cluster_peer p ON p.node_id = r.node_id WHERE r.id IN (" + ph + ")",
                    rs -> {
                        long id = rs.getLong(1);
                        Object seen = rs.getObject(7);
                        out.put(id, new SharedInfo(id, rs.getString(2), rs.getString(4), rs.getString(3), rs.getInt(5) == 1,
                                rs.getString(6), seen == null ? null : ((Number) seen).longValue()));
                    }, args.toArray());
        } catch (Exception ignored) { }
        return out;
    }

    /** 设备管理筛选用：当前共享设备来源节点列表。 */
    public List<Map<String, Object>> sharedSourceNodes() {
        List<Map<String, Object>> out = new ArrayList<>();
        try {
            jdbc.query("SELECT r.node_id, COALESCE(p.name, r.node_id) AS node_name, COUNT(*) AS cnt "
                            + "FROM lite_cluster_device_ref r LEFT JOIN lite_cluster_peer p ON p.node_id = r.node_id "
                            + "GROUP BY r.node_id, COALESCE(p.name, r.node_id) ORDER BY node_name",
                    rs -> {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("nodeId", rs.getString(1));
                        m.put("nodeName", rs.getString(2));
                        m.put("deviceCount", rs.getInt(3));
                        out.add(m);
                    });
        } catch (Exception ignored) { }
        return out;
    }

    /** 按来源节点 id 或节点名匹配共享设备 id（设备管理来源节点筛选）。 */
    public List<String> sharedDeviceIdsBySource(String source) {
        List<String> out = new ArrayList<>();
        if (source == null || source.isBlank()) return out;
        String key = source.trim();
        try {
            jdbc.query("SELECT r.id FROM lite_cluster_device_ref r LEFT JOIN lite_cluster_peer p ON p.node_id = r.node_id "
                            + "WHERE r.node_id = ? OR COALESCE(p.name, r.node_id) = ?",
                    rs -> { out.add(String.valueOf(rs.getLong(1))); }, key, key);
        } catch (Exception ignored) { }
        return out;
    }

    public boolean isSharedDeviceId(long deviceId) {
        try {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM lite_cluster_device_ref WHERE id=?", Integer.class, deviceId);
            return n != null && n > 0;
        } catch (Exception e) { return false; }
    }

    /** 冲突/拦截用：从给定 id 中找出属于共享设备的 id。 */
    public List<String> sharedIdsAmong(Collection<?> ids) {
        List<String> out = new ArrayList<>();
        if (ids == null) return out;
        for (Object o : ids) {
            if (o == null) continue;
            try {
                long id = Long.parseLong(String.valueOf(o).trim());
                if (isSharedDeviceId(id)) out.add(String.valueOf(id));
            } catch (Exception ignored) { }
        }
        return out;
    }

    private static String trim(String s, int max) {
        if (s == null) return null;
        String v = s.trim();
        return v.length() > max ? v.substring(0, max) : v;
    }
}
