package cn.callfans.admin.lite.cluster;

import cn.callfans.admin.lite.LiteAdbDeviceService;
import cn.callfans.admin.lite.team.LiteTeamCodec;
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

    /** 本机是否有这个设备的原生记录（不是从团队主机「拉到本机」的副本）。 */
    public boolean isNativeLocalDevice(String key) {
        if (key == null) return false;
        try {
            Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE deleted=0 AND is_real_phone='1' AND asset_source IN ('LOCAL_USB','LOCAL_LAN') AND device_code=?", Integer.class, key);
            if (total == null || total == 0) return false;
            return !isPulledOrphan(key);
        } catch (Exception e) { return false; }
    }

    /** 本机是否有该 key 的真机记录（可能是拉取到本机的副本）。 */
    public boolean hasRealDeviceRow(String key) {
        if (key == null) return false;
        try {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE deleted=0 AND is_real_phone='1' AND asset_source IN ('LOCAL_USB','LOCAL_LAN') AND device_code=?", Integer.class, key);
            return n != null && n > 0;
        } catch (Exception e) { return false; }
    }

    /** 本机是否只有从团队主机拉取的设备副本（真正设备在别的节点）。 */
    public boolean isPulledOrphan(String key) {
        try {
            Integer nativeCount = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM mobile_device d WHERE d.deleted=0 AND d.is_real_phone='1' AND d.asset_source IN ('LOCAL_USB','LOCAL_LAN') AND d.device_code=? "
                            + "AND NOT EXISTS (SELECT 1 FROM lite_team_pulled p WHERE p.type='device' AND p.local_id=d.id)", Integer.class, key);
            if (nativeCount != null && nativeCount > 0) return false;
            Integer pulled = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM mobile_device d JOIN lite_team_pulled p ON p.type='device' AND p.local_id=d.id WHERE d.deleted=0 AND d.device_code=?", Integer.class, key);
            return pulled != null && pulled > 0;
        } catch (Exception e) {
            return false;
        }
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
        return LiteTeamCodec.sha256Hex(sb.toString()).substring(0, 16);
    }

    public int deviceCount() { return sharedDeviceCount(); }

    // ------------------------------------------------------------------ 远端设备引用

    /** 远端设备虚拟引用 id 的起始值：远高于本机 mobile_device 自增 id，避免和本机设备 id 撞车（< 2^53，前端 number 安全）。 */
    public static final long REF_ID_BASE = 1_000_000_000_000L;

    public void upsertRef(String nodeId, String deviceKey, Long remoteDeviceId, String name, String connectionType, String status) {
        if (nodeId == null || deviceKey == null) return;
        long now = System.currentTimeMillis();
        List<Long> ids = jdbc.query("SELECT id FROM lite_cluster_device_ref WHERE node_id=? AND device_key=?", (rs, i) -> rs.getLong(1), nodeId, deviceKey);
        if (ids.isEmpty()) {
            Long max = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM lite_cluster_device_ref", Long.class);
            long newId = Math.max(REF_ID_BASE, (max == null ? 0L : max) + 1);
            jdbc.update("INSERT INTO lite_cluster_device_ref (id, node_id, device_key, remote_device_id, name, connection_type, status, last_seen_at) VALUES (?,?,?,?,?,?,?,?)",
                    newId, nodeId, deviceKey, remoteDeviceId, trim(name, 120), connectionType, status, now);
        } else {
            jdbc.update("UPDATE lite_cluster_device_ref SET remote_device_id = COALESCE(?, remote_device_id), name = COALESCE(?, name), connection_type = COALESCE(?, connection_type), status = ?, last_seen_at = ? WHERE id = ?",
                    remoteDeviceId, trim(name, 120), connectionType, status, now, ids.get(0));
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
    }

    public void markNodeRefsOffline(String nodeId) {
        try { jdbc.update("UPDATE lite_cluster_device_ref SET status='OFFLINE' WHERE node_id=? AND COALESCE(status,'')<>'OFFLINE'", nodeId); } catch (Exception ignored) { }
    }

    public void removeNodeRefs(String nodeId) {
        try { jdbc.update("DELETE FROM lite_cluster_device_ref WHERE node_id=?", nodeId); } catch (Exception ignored) { }
    }

    public RefDevice removeRef(String nodeId, String key) {
        RefDevice old = refByNodeAndKey(nodeId, key);
        try { jdbc.update("DELETE FROM lite_cluster_device_ref WHERE node_id=? AND device_key=?", nodeId, key); } catch (Exception ignored) { }
        return old;
    }

    /** 本机从团队主机拉取到本机的设备副本 id（收到远端停止共享事件时也要断开这些 id 的投屏会话）。 */
    public List<Long> pulledLocalDeviceIds(String key) {
        if (key == null) return List.of();
        try {
            return jdbc.queryForList("SELECT d.id FROM mobile_device d JOIN lite_team_pulled p ON p.type='device' AND p.local_id=d.id "
                    + "WHERE d.deleted=0 AND d.device_code=?", Long.class, key);
        } catch (Exception e) { return List.of(); }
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

    private static String trim(String s, int max) {
        if (s == null) return null;
        String v = s.trim();
        return v.length() > max ? v.substring(0, max) : v;
    }
}
