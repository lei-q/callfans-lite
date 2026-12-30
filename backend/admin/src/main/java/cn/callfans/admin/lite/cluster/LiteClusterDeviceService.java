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
                              boolean shared, boolean busy, boolean readonly) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("deviceKey", key);
            m.put("name", name);
            m.put("connectionType", connectionType);
            m.put("status", status);
            // 19 位雪花 ID 超过 JS Number 安全范围：接口输出统一用字符串，前端拼投屏地址/接口路径不丢精度
            m.put("deviceId", String.valueOf(deviceId));
            m.put("ip", ip);
            m.put("port", port);
            m.put("model", model);
            m.put("brand", brand);
            m.put("android", android);
            m.put("shared", shared);
            m.put("busy", busy);
            m.put("readonly", readonly);
            return m;
        }
    }

    public record RefDevice(long id, String nodeId, String deviceKey, Long remoteDeviceId, String name,
                            String connectionType, String status, Long lastSeenAt, boolean readonly) { }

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
    /** 最近一次读取本机设备列表/单设备失败的时间：供快照接口返回 503，避免把读取失败当成“没有设备”清空对端引用。 */
    private final java.util.concurrent.atomic.AtomicLong lastLocalReadErrorAt = new java.util.concurrent.atomic.AtomicLong();

    private void markLocalReadError(String what, Exception e) {
        lastLocalReadErrorAt.set(System.currentTimeMillis());
        log.warn("{}失败：{}", what, e.toString());
    }

    /** 最近 5 秒内本机设备读取是否失败过。 */
    public boolean localReadFailedRecently() {
        long at = lastLocalReadErrorAt.get();
        return at > 0 && System.currentTimeMillis() - at < 5000L;
    }

    public LiteClusterDeviceService(JdbcTemplate jdbc, LiteClusterPeerService peers, LiteClusterIdentity identity) {
        this.jdbc = jdbc;
        this.peers = peers;
        this.identity = identity;
    }

    /** 该节点 id 是否就是本机节点。 */
    public boolean isSelfNode(String nodeId) {
        if (nodeId == null) return false;
        identity.ensure();
        return nodeId.equals(identity.nodeId());
    }

    private LiteAdbDeviceService adb() {
        if (adbForTest != null) return adbForTest;
        return adbProvider == null ? null : adbProvider.getIfAvailable();
    }

    /** 单测用：注入/替换 adb 服务。 */
    public void setAdbForTest(LiteAdbDeviceService adb) { this.adbForTest = adb; }

    public boolean adbAvailable() { return adb() != null; }

    /**
     * 应用启动后把已有共享引用补齐成影子行（升级后/重启后无需等心跳快照）。
     * 放到 ApplicationReadyEvent 的独立守护线程里执行：这段会写 mobile_device（旧库/旧进程占用时 SQLite 可能等锁），
     * 绝不能占住 Spring 主线程导致 Tomcat 端口迟迟不启动、桌面端 150 秒提示“后端未就绪”。
     */
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    void scheduleMaterializeExistingRefs() {
        Thread t = new Thread(() -> {
            long t0 = System.currentTimeMillis();
            try {
                materializeExistingRefs();
                long ms = System.currentTimeMillis() - t0;
                if (ms > 2000) log.info("启动补齐共享设备影子行耗时 {}ms", ms);
            } catch (Exception e) {
                log.warn("启动补齐共享设备影子行失败：{}", e.toString());
            }
        }, "lite-cluster-shadows");
        t.setDaemon(true);
        t.start();
    }

    /** 同步补齐（供测试和后台线程调用）。同时清理已没有引用对应的孤儿影子行（历史遗留/删除节点残留）。 */
    synchronized void materializeExistingRefs() {
        try {
            for (RefDevice r : allRefs()) {
                syncShadowDevice(r.id(), r.deviceKey(), r.name(), r.status(), null, null, null, null, null);
            }
            int orphan = jdbc.update("DELETE FROM mobile_device WHERE asset_source=? AND id NOT IN (SELECT id FROM lite_cluster_device_ref)", ASSET_SOURCE_SHARED);
            if (orphan > 0) log.info("清理孤儿共享设备影子行 {} 条", orphan);
        } catch (Exception e) {
            log.debug("补齐共享设备影子行失败：{}", e.toString());
        }
    }

    /** 该设备是否允许集群共享（没有记录默认共享；过期共享按已关闭处理）。 */
    public boolean isShared(String key) {
        if (key == null) return false;
        try {
            List<int[]> rows = new ArrayList<>();
            Long[] expires = new Long[1];
            jdbc.query("SELECT shared, expires_at FROM lite_cluster_device_share WHERE device_key = ?", rs -> {
                rows.add(new int[]{rs.getInt(1)});
                expires[0] = rs.getObject(2) == null ? null : ((Number) rs.getObject(2)).longValue();
            }, key);
            if (rows.isEmpty()) return true;
            if (rows.get(0)[0] == 0) return false;
            return expires[0] == null || expires[0] > System.currentTimeMillis();
        } catch (Exception e) {
            markLocalReadError("读取设备共享状态 " + key, e);
            return false;
        }
    }

    /** 设备共享到期时间（毫秒时间戳）；永久共享或未设置返回 null。 */
    public Long shareExpiresAt(String key) {
        if (key == null || key.isBlank()) return null;
        try {
            List<Long> rows = jdbc.query("SELECT expires_at FROM lite_cluster_device_share WHERE device_key = ?",
                    (rs, i) -> rs.getObject(1) == null ? null : ((Number) rs.getObject(1)).longValue(), key);
            return rows.isEmpty() ? null : rows.get(0);
        } catch (Exception e) {
            return null;
        }
    }

    /** 共享设备是否设置为只读（远端只能看投屏，不能控制或执行任务）。 */
    public boolean isDeviceReadOnly(String key) {
        if (key == null || key.isBlank()) return false;
        try {
            List<Integer> rows = jdbc.query("SELECT readonly FROM lite_cluster_device_share WHERE device_key = ?",
                    (rs, i) -> rs.getInt(1), key);
            return !rows.isEmpty() && rows.get(0) != 0;
        } catch (Exception e) {
            markLocalReadError("读取设备只读标记 " + key, e);
            return true;
        }
    }

    /** 设置设备是否共享给集群（永久）；返回是否写入成功。 */
    public boolean setShared(String key, boolean shared) {
        return setShared(key, shared, null, isDeviceReadOnly(key));
    }

    /** 设置设备是否共享给集群；expiresAtMs 非空表示到期后自动停止共享。 */
    public boolean setShared(String key, boolean shared, Long expiresAtMs) {
        return setShared(key, shared, expiresAtMs, isDeviceReadOnly(key));
    }

    /** 设置设备共享状态、有效期与只读标记。 */
    public boolean setShared(String key, boolean shared, Long expiresAtMs, boolean readOnly) {
        if (key == null || key.isBlank()) return false;
        try {
            // 确认是本机可共享设备（真机或 ARM/盒机）
            if (!hasRealDeviceRow(key)) return false;
            long now = System.currentTimeMillis();
            boolean effectiveShared = shared && (expiresAtMs == null || expiresAtMs > now);
            Long exp = effectiveShared && expiresAtMs != null ? expiresAtMs : null;
            jdbc.update("INSERT OR REPLACE INTO lite_cluster_device_share (device_key, shared, expires_at, readonly, updated_at) VALUES (?,?,?,?,?)",
                    key, effectiveShared ? 1 : 0, exp, readOnly ? 1 : 0, now);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 批量共享/取消共享；返回成功写入的数量。 */
    public int setSharedBatch(Collection<String> keys, boolean shared, Long expiresAtMs) {
        return setSharedBatch(keys, shared, expiresAtMs, false);
    }

    public int setSharedBatch(Collection<String> keys, boolean shared, Long expiresAtMs, boolean readOnly) {
        int n = 0;
        if (keys == null) return 0;
        for (String k : new LinkedHashSet<>(keys)) {
            boolean ro = readOnly || isDeviceReadOnly(k);
            if (setShared(k, shared, expiresAtMs, ro)) n++;
        }
        return n;
    }

    // ------------------------------------------------------------------ 节点级设备范围

    /** 对端节点是否被允许访问某台共享设备（默认全部允许；限定范围时仅允许列表内设备）。 */
    public boolean peerCanAccess(String peerNodeId, String deviceKey) {
        if (deviceKey == null) return false;
        if (peerNodeId == null || peerNodeId.isBlank() || peerNodeId.equals(identity.nodeId())) return true;
        try {
            List<Integer> scope = jdbc.query("SELECT device_scope_all FROM lite_cluster_peer WHERE node_id = ?",
                    (rs, i) -> rs.getInt(1), peerNodeId);
            if (scope.isEmpty() || scope.get(0) != 0) return true;
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM lite_cluster_peer_device WHERE node_id = ? AND device_key = ?",
                    Integer.class, peerNodeId, deviceKey);
            return n != null && n > 0;
        } catch (Exception e) {
            markLocalReadError("读取对端设备范围 " + peerNodeId, e);
            return false;
        }
    }

    public boolean peerScopeAll(String nodeId) {
        if (nodeId == null) return true;
        try {
            List<Integer> scope = jdbc.query("SELECT device_scope_all FROM lite_cluster_peer WHERE node_id = ?",
                    (rs, i) -> rs.getInt(1), nodeId);
            return scope.isEmpty() || scope.get(0) != 0;
        } catch (Exception e) { return true; }
    }

    /**
     * 设置对端节点的设备范围：scopeAll=true 表示可访问全部共享设备；
     * 否则只允许 deviceKeys 列表中的设备。
     */
    public synchronized void setPeerDeviceScope(String nodeId, boolean scopeAll, Collection<String> deviceKeys) {
        if (nodeId == null || nodeId.isBlank()) throw new IllegalArgumentException("缺少节点 ID");
        jdbc.update("UPDATE lite_cluster_peer SET device_scope_all = ?, updated_at = ? WHERE node_id = ?",
                scopeAll ? 1 : 0, System.currentTimeMillis(), nodeId);
        jdbc.update("DELETE FROM lite_cluster_peer_device WHERE node_id = ?", nodeId);
        if (!scopeAll && deviceKeys != null) {
            for (String key : new LinkedHashSet<>(deviceKeys)) {
                if (key == null || key.isBlank()) continue;
                jdbc.update("INSERT OR IGNORE INTO lite_cluster_peer_device (node_id, device_key) VALUES (?,?)", nodeId, key);
            }
        }
    }

    /** 某节点允许访问的设备 key 列表（不限范围时返回 null 表示全部）。 */
    public List<String> peerDeviceKeys(String nodeId) {
        if (peerScopeAll(nodeId)) return null;
        List<String> out = new ArrayList<>();
        try {
            jdbc.query("SELECT device_key FROM lite_cluster_peer_device WHERE node_id = ? ORDER BY device_key",
                    rs -> { out.add(rs.getString(1)); }, nodeId);
        } catch (Exception ignored) { }
        return out;
    }

    /** 某节点可见的本机共享设备（过滤设备范围 + 共享开关/有效期）。 */
    public List<LocalDevice> sharedLocalDevicesForPeer(String peerNodeId) {
        List<LocalDevice> out = new ArrayList<>();
        for (LocalDevice d : sharedLocalDevices()) {
            if (peerCanAccess(peerNodeId, d.key())) out.add(d);
        }
        return out;
    }

    /** 集群忙碌判定：有运行/排队任务，或有活跃实时投屏/剪贴板会话（ARM 设备按实际执行地址判断）。 */
    public boolean isBusy(String key) {
        if (key == null) return false;
        try {
            String addr = executionAddress(key);
            var runner = runnerProvider == null ? null : runnerProvider.getIfAvailable();
            if (runner != null && (runner.isDeviceBusy(key) || (!addr.equals(key) && runner.isDeviceBusy(addr)))) return true;
            var streams = streamProvider == null ? null : streamProvider.getIfAvailable();
            if (streams != null && (streams.hasActiveStream(key) || (!addr.equals(key) && streams.hasActiveStream(addr)))) return true;
            var clipboard = clipboardProvider == null ? null : clipboardProvider.getIfAvailable();
            return clipboard != null && (clipboard.hasActiveSession(key) || (!addr.equals(key) && clipboard.hasActiveSession(addr)));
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

    /** ARM 共享设备 key 前缀：带本机节点前缀，避免两台节点本地自增 id 撞车。 */
    public static final String ARM_KEY_PREFIX = "arm-";

    private String armKeyPrefix() {
        identity.ensure();
        String node = identity.nodeId();
        String shortNode = node.length() > 8 ? node.substring(0, 8) : node;
        return ARM_KEY_PREFIX + shortNode + "-";
    }

    public String armDeviceKey(long deviceId) {
        return armKeyPrefix() + deviceId;
    }

    /** 解析 ARM 共享 key 里的本机 mobile_device.id；不是本机节点生成的 ARM key 返回 null。 */
    public Long parseArmKey(String key) {
        String prefix = armKeyPrefix();
        if (key == null || !key.startsWith(prefix)) return null;
        String suffix = key.substring(prefix.length());
        // mobile_device.id 是 19 位雪花 ID（如 2077602031437783043），不能用 18 位上限把它判成非本机 key，
        // 否则归属节点的 exists/findSharedLocalDeviceId/executionAddress 全部失效，对端会报“归属节点不可达”。
        if (suffix.isEmpty() || !suffix.matches("\\d{1,19}")) return null;
        try { return Long.parseLong(suffix); } catch (NumberFormatException e) { return null; }
    }

    /** 本机可共享的 ARM/盒机设备行（排除云机：云机走 WebRTC 投屏，不属于 adb 共享口径）。 */
    private Map<String, Object> armLocalRow(long id) {
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT d.id, d.device_code, d.device_name, d.device_status, d.device_ip, d.device_port, d.deployed, "
                            + "COALESCE(d.model_name, d.model, d.device_mode) AS model, d.brand, d.system_version, s.chip_code "
                            + "FROM mobile_device d LEFT JOIN mobile_arm_server s ON s.id = d.arm_id "
                            + "WHERE d.id=? AND d.deleted=0 AND d.asset_source='LOCAL_ARM' AND d.deployed=1 "
                            + "AND COALESCE(d.device_ip,'')<>'' AND COALESCE(UPPER(s.chip_code),'')<>'CLOUD_PHONE'",
                    id);
            return rows.isEmpty() ? null : rows.get(0);
        } catch (Exception e) {
            markLocalReadError("读取本机 ARM 设备 " + id, e);
            return null;
        }
    }

    /** 设备在归属节点上执行任务/投屏时使用的地址：ARM/盒机为 device_ip:port，真机就是 device_code 本身。 */
    public String executionAddress(String key) {
        Long armId = parseArmKey(key);
        if (armId == null) return key;
        Map<String, Object> row = armLocalRow(armId);
        if (row == null) return key;
        String ip = String.valueOf(row.get("device_ip")).trim();
        String port = row.get("device_port") == null || String.valueOf(row.get("device_port")).isBlank()
                ? "5555" : String.valueOf(row.get("device_port")).trim();
        return ip + ":" + port;
    }

    /** 本机 adb 当前真正在线的序列号（可能比 DB 更新）。 */
    public boolean ownsLocal(String key) {
        if (key == null || key.isBlank()) return false;
        Long armId = parseArmKey(key);
        if (armId != null) return armLocalRow(armId) != null;
        LiteAdbDeviceService adb = adb();
        if (adb != null) return adb.ownedSerials().contains(key);
        for (LocalDevice d : localDevices()) if (d.key().equals(key) && "ONLINE".equalsIgnoreCase(d.status())) return true;
        return false;
    }

    public List<LocalDevice> localDevices() {
        List<LocalDevice> out = new ArrayList<>();
        Map<String, Boolean> shareFlags = new HashMap<>();
        boolean shareFlagsReadOk = true;
        try {
            long now = System.currentTimeMillis();
            jdbc.query("SELECT device_key, shared, expires_at FROM lite_cluster_device_share", rs -> {
                boolean on = rs.getInt(2) != 0;
                if (on && rs.getObject(3) != null && ((Number) rs.getObject(3)).longValue() <= now) on = false;
                shareFlags.put(rs.getString(1), on);
            });
        } catch (Exception e) {
            shareFlagsReadOk = false;
            markLocalReadError("读取设备共享开关", e);
        }
        final boolean shareOk = shareFlagsReadOk;
        try {
            jdbc.query("SELECT id, device_code, device_name, asset_source, device_status, device_ip, device_port, "
                            + "COALESCE(model_name, model, device_mode) AS model, brand, system_version "
                            + "FROM mobile_device WHERE deleted = 0 AND ("
                            + "(asset_source IN ('LOCAL_USB','LOCAL_LAN') AND is_real_phone = '1') OR "
                            + "(asset_source = 'LOCAL_ARM' AND deployed = 1 AND COALESCE(device_ip,'')<>'' "
                            + "AND COALESCE((SELECT UPPER(s.chip_code) FROM mobile_arm_server s WHERE s.id = mobile_device.arm_id),'')<>'CLOUD_PHONE')) "
                            + "ORDER BY id",
                    rs -> {
                        String src = String.valueOf(rs.getString("asset_source"));
                        Object port = rs.getObject("device_port");
                        Integer portNum = parseInt(port);
                        if ("LOCAL_ARM".equalsIgnoreCase(src)) {
                            long id = rs.getLong("id");
                            String key = armDeviceKey(id);
                            String name = rs.getString("device_name");
                            if (name == null || name.isBlank()) name = rs.getString("device_ip");
                            out.add(new LocalDevice(key, name, "arm", rs.getString("device_status"), id,
                                    rs.getString("device_ip"), portNum != null ? portNum : 5555,
                                    rs.getString("model"), rs.getString("brand"), rs.getString("system_version"),
                                    shareOk && shareFlags.getOrDefault(key, true), isBusy(key), isDeviceReadOnly(key)));
                            return;
                        }
                        String key = rs.getString("device_code");
                        if (key == null || key.isBlank()) return;
                        out.add(new LocalDevice(key, rs.getString("device_name"), "LOCAL_LAN".equalsIgnoreCase(src) ? "wifi" : "usb",
                                rs.getString("device_status"), rs.getLong("id"), rs.getString("device_ip"),
                                portNum, rs.getString("model"), rs.getString("brand"),
                                rs.getString("system_version"), shareOk && shareFlags.getOrDefault(key, true), isBusy(key), isDeviceReadOnly(key)));
                    });
        } catch (Exception e) {
            markLocalReadError("读取本机共享设备列表", e);
        }
        return out;
    }

    /** 按设备 key 精确查询单台本机设备（exists/心跳等高频调用不再全量扫描所有设备）。 */
    public LocalDevice localDeviceByKey(String key) {
        if (key == null || key.isBlank()) return null;
        Long armId = parseArmKey(key);
        if (armId != null) {
            Map<String, Object> row = armLocalRow(armId);
            if (row == null) return null;
            String name = row.get("device_name") == null ? null : String.valueOf(row.get("device_name"));
            if (name == null || name.isBlank()) name = row.get("device_ip") == null ? key : String.valueOf(row.get("device_ip"));
            Integer port = parseInt(row.get("device_port"));
            return new LocalDevice(key, name, "arm", row.get("device_status") == null ? null : String.valueOf(row.get("device_status")),
                    armId, row.get("device_ip") == null ? null : String.valueOf(row.get("device_ip")),
                    port == null ? 5555 : port,
                    row.get("model") == null ? null : String.valueOf(row.get("model")),
                    row.get("brand") == null ? null : String.valueOf(row.get("brand")),
                    row.get("system_version") == null ? null : String.valueOf(row.get("system_version")),
                    isShared(key), isBusy(key), isDeviceReadOnly(key));
        }
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id, device_code, device_name, asset_source, device_status, device_ip, device_port, "
                            + "COALESCE(model_name, model, device_mode) AS model, brand, system_version "
                            + "FROM mobile_device WHERE deleted=0 AND is_real_phone='1' "
                            + "AND asset_source IN ('LOCAL_USB','LOCAL_LAN') AND device_code=? ORDER BY id LIMIT 1", key);
            if (rows.isEmpty()) return null;
            Map<String, Object> r = rows.get(0);
            return new LocalDevice(key, r.get("device_name") == null ? null : String.valueOf(r.get("device_name")),
                    "LOCAL_LAN".equalsIgnoreCase(String.valueOf(r.get("asset_source"))) ? "wifi" : "usb",
                    r.get("device_status") == null ? null : String.valueOf(r.get("device_status")),
                    ((Number) r.get("id")).longValue(),
                    r.get("device_ip") == null ? null : String.valueOf(r.get("device_ip")),
                    parseInt(r.get("device_port")),
                    r.get("model") == null ? null : String.valueOf(r.get("model")),
                    r.get("brand") == null ? null : String.valueOf(r.get("brand")),
                    r.get("system_version") == null ? null : String.valueOf(r.get("system_version")),
                    isShared(key), isBusy(key), isDeviceReadOnly(key));
        } catch (Exception e) {
            markLocalReadError("按 key 查询本机设备 " + key, e);
            return null;
        }
    }

    /** 本机是否有这个设备的原生记录。 */
    public boolean isNativeLocalDevice(String key) {
        if (key == null) return false;
        Long armId = parseArmKey(key);
        if (armId != null) return armLocalRow(armId) != null;
        try {
            Integer total = jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE deleted=0 AND is_real_phone='1' AND asset_source IN ('LOCAL_USB','LOCAL_LAN') AND device_code=?", Integer.class, key);
            return total != null && total > 0;
        } catch (Exception e) { return false; }
    }

    /** 本机是否有该 key 的可共享设备记录（真机或 ARM/盒机）。 */
    public boolean hasRealDeviceRow(String key) {
        return isNativeLocalDevice(key);
    }

    public Long findLocalDeviceId(String key) {
        if (key == null) return null;
        Long armId = parseArmKey(key);
        if (armId != null) return armLocalRow(armId) == null ? null : armId;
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
        // 摘要只反映共享清单与在线状态；busy 会随任务/投屏频繁变化，放进去会导致每次心跳都触发全量快照同步
        for (LocalDevice d : list) sb.append(d.key()).append(':').append(d.status()).append(d.readonly() ? ":ro" : "").append('|');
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
        upsertRef(nodeId, deviceKey, remoteDeviceId, name, connectionType, status, null, null, null, null, null, false);
    }

    /** 同步远端设备引用，并把完整基础信息镜像到 mobile_device（挂合成“集群共享设备”节点，供矩阵/设备管理展示）。 */
    public void upsertRef(String nodeId, String deviceKey, Long remoteDeviceId, String name, String connectionType, String status,
                          String ip, Integer port, String model, String brand, String android) {
        upsertRef(nodeId, deviceKey, remoteDeviceId, name, connectionType, status, ip, port, model, brand, android, false);
    }

    public synchronized void upsertRef(String nodeId, String deviceKey, Long remoteDeviceId, String name, String connectionType, String status,
                          String ip, Integer port, String model, String brand, String android, boolean readonly) {
        if (nodeId == null || deviceKey == null) return;
        long now = System.currentTimeMillis();
        List<Long> ids = jdbc.query("SELECT id FROM lite_cluster_device_ref WHERE node_id=? AND device_key=?", (rs, i) -> rs.getLong(1), nodeId, deviceKey);
        long refId;
        if (ids.isEmpty()) {
            Long max = jdbc.queryForObject("SELECT COALESCE(MAX(id), 0) FROM lite_cluster_device_ref", Long.class);
            refId = Math.max(REF_ID_BASE, (max == null ? 0L : max) + 1);
            jdbc.update("INSERT INTO lite_cluster_device_ref (id, node_id, device_key, remote_device_id, name, connection_type, status, last_seen_at, readonly) VALUES (?,?,?,?,?,?,?,?,?)",
                    refId, nodeId, deviceKey, remoteDeviceId, trim(name, 120), connectionType, status, now, readonly ? 1 : 0);
        } else {
            refId = ids.get(0);
            jdbc.update("UPDATE lite_cluster_device_ref SET remote_device_id = COALESCE(?, remote_device_id), name = COALESCE(?, name), connection_type = COALESCE(?, connection_type), status = ?, last_seen_at = ?, readonly = ? WHERE id = ?",
                    remoteDeviceId, trim(name, 120), connectionType, status, now, readonly ? 1 : 0, refId);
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
                jdbc.update("INSERT INTO mobile_device (id, con_idx, device_code, device_name, device_aliases, device_mode, model, model_name, brand, manufacturer, device_category, "
                                + "device_ip, device_port, conn_ip, system_version, device_status, create_time, creator_id, deleted, is_real_phone, serial_number, asset_source, "
                                + "arm_id, node_id, node_ip, deployed, is_lock, remark, risk_status, is_bind_account, relation_status, battery, device_no) "
                                + "VALUES (?,?,?,?,?,?,?,?,?,?,?, ?,?,?,?,?, datetime('now','localtime'), '1', 0, '1', ?, ?, ?,?,?, 1, '0', '', 'NONE', 'UNUSED', 'UNUSED', '100%', '')",
                        shadowId, nextSharedConIdx(), deviceKey, nm, nm, model, model, model, brand, brand, category,
                        ip, portStr, ip, android, st, deviceKey, ASSET_SOURCE_SHARED, SHARED_ARM_ID, SHARED_NODE_ID, "");
            } else {
                jdbc.update("UPDATE mobile_device SET con_idx=CASE WHEN COALESCE(con_idx,0)=0 THEN ? ELSE con_idx END, "
                                + "device_code=?, device_name=COALESCE(?, device_name), device_aliases=COALESCE(?, device_aliases), "
                                + "device_status=?, device_ip=COALESCE(?, device_ip), device_port=COALESCE(?, device_port), conn_ip=COALESCE(?, conn_ip), "
                                + "model=COALESCE(?, model), model_name=COALESCE(?, model_name), brand=COALESCE(?, brand), manufacturer=COALESCE(?, manufacturer), "
                                + "device_category=COALESCE(?, device_category), system_version=COALESCE(?, system_version), device_mode=COALESCE(?, device_mode), "
                                + "serial_number=?, is_real_phone='1', asset_source=?, arm_id=?, node_id=?, deleted=0, update_time=datetime('now','localtime') WHERE id=?",
                        nextSharedConIdx(), deviceKey, nm, nm, st, ip, portStr, ip, model, model, brand, brand, category, android, model,
                        deviceKey, ASSET_SOURCE_SHARED, SHARED_ARM_ID, SHARED_NODE_ID, shadowId);
            }
        } catch (Exception e) {
            log.debug("同步共享设备影子记录失败 {}：{}", deviceKey, e.toString());
        }
    }

    /** 集群共享设备在“集群共享设备”分组内的连续编号（用于矩阵/投屏矩阵的 #编号）。 */
    private int nextSharedConIdx() {
        Integer max = jdbc.queryForObject("SELECT COALESCE(MAX(con_idx),0) FROM mobile_device WHERE asset_source=?", Integer.class, ASSET_SOURCE_SHARED);
        return (max == null ? 0 : max) + 1;
    }

    /** 共享设备影子行的显示编号；非共享设备或没有记录返回 null。 */
    public Integer sharedDeviceConIdx(long id) {
        try {
            List<Integer> rows = jdbc.query("SELECT con_idx FROM mobile_device WHERE id=? AND asset_source=?",
                    (rs, i) -> rs.getObject(1) == null ? null : rs.getInt(1), id, ASSET_SOURCE_SHARED);
            return rows.isEmpty() ? null : rows.get(0);
        } catch (Exception e) { return null; }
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
            List<RefDevice> rows = jdbc.query("SELECT id, node_id, device_key, remote_device_id, name, connection_type, status, last_seen_at, readonly FROM lite_cluster_device_ref WHERE id=?",
                    (rs, i) -> new RefDevice(rs.getLong(1), rs.getString(2), rs.getString(3),
                            rs.getObject(4) == null ? null : ((Number) rs.getObject(4)).longValue(), rs.getString(5), rs.getString(6), rs.getString(7),
                            rs.getObject(8) == null ? null : ((Number) rs.getObject(8)).longValue(), rs.getInt(9) != 0), id);
            return rows.isEmpty() ? null : rows.get(0);
        } catch (Exception e) { return null; }
    }

    public List<RefDevice> refsByNode(String nodeId) {
        List<RefDevice> out = new ArrayList<>();
        try {
            jdbc.query("SELECT id, node_id, device_key, remote_device_id, name, connection_type, status, last_seen_at, readonly FROM lite_cluster_device_ref WHERE node_id=?",
                    rs -> {
                        out.add(new RefDevice(rs.getLong(1), rs.getString(2), rs.getString(3),
                                rs.getObject(4) == null ? null : ((Number) rs.getObject(4)).longValue(), rs.getString(5), rs.getString(6), rs.getString(7),
                                rs.getObject(8) == null ? null : ((Number) rs.getObject(8)).longValue(), rs.getInt(9) != 0));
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

    public synchronized void removeNodeRefs(String nodeId) {
        try {
            List<Long> ids = jdbc.queryForList("SELECT id FROM lite_cluster_device_ref WHERE node_id=?", Long.class, nodeId);
            deleteShadowDevices(ids);
        } catch (Exception ignored) { }
        try { jdbc.update("DELETE FROM lite_cluster_device_ref WHERE node_id=?", nodeId); } catch (Exception ignored) { }
    }

    public synchronized RefDevice removeRef(String nodeId, String key) {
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
            Long exp = shareExpiresAt(d.key());
            if (exp != null && d.shared()) m.put("shareExpiresAt", exp);
            m.put("readonly", isDeviceReadOnly(d.key()));
            if (!d.shared()) m.put("taskNote", "设备已关闭集群共享");
            out.add(m);
        }
        Map<String, LiteClusterPeerService.Peer> peerMap = new HashMap<>();
        for (LiteClusterPeerService.Peer p : peers.activePeers()) peerMap.put(p.nodeId(), p);
        Map<String, Map<String, Object>> routes = new HashMap<>();
        try {
            for (Map<String, Object> r : jdbc.queryForList("SELECT device_key, direct, discovery_path, status, verified_at, expires_at FROM lite_cluster_route")) {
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
            m.put("deviceId", String.valueOf(r.id()));       // 前端继续用 /social/lite/device/{id}/...；统一字符串避免 JS 精度丢失
            m.put("refId", r.id());
            m.put("remoteDeviceId", r.remoteDeviceId() == null ? null : String.valueOf(r.remoteDeviceId()));
            m.put("ownerNodeId", r.nodeId());
            m.put("ownerName", p == null ? r.nodeId() : p.name());
            m.put("ownerOnline", p != null && p.online());
            m.put("self", false);
            Map<String, Object> route = routes.get(r.deviceKey());
            m.put("routeType", route == null ? "none" : (route.get("direct") != null && ((Number) route.get("direct")).intValue() == 1 ? "direct" : "cached"));
            m.put("routePath", route == null ? null : route.get("discovery_path"));
            m.put("routeVerifiedAt", route == null ? null : route.get("verified_at"));
            m.put("routeExpiresAt", route == null ? null : route.get("expires_at"));
            m.put("lastSeenAt", r.lastSeenAt());
            m.put("readonly", r.readonly());
            m.put("remoteTaskHint", "任务将在设备归属节点执行；脚本内不要依赖归属节点的账号/任务数据回调");
            out.add(m);
        }
        return out;
    }

    public List<RefDevice> allRefs() {
        List<RefDevice> out = new ArrayList<>();
        try {
            jdbc.query("SELECT id, node_id, device_key, remote_device_id, name, connection_type, status, last_seen_at, readonly FROM lite_cluster_device_ref ORDER BY id",
                    rs -> {
                        out.add(new RefDevice(rs.getLong(1), rs.getString(2), rs.getString(3),
                                rs.getObject(4) == null ? null : ((Number) rs.getObject(4)).longValue(), rs.getString(5), rs.getString(6), rs.getString(7),
                                rs.getObject(8) == null ? null : ((Number) rs.getObject(8)).longValue(), rs.getInt(9) != 0));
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

    // ------------------------------------------------------------------ 任务执行地址别名

    /**
     * 把任务里的设备地址（可能是 arm key / shadows 的 device_code / device_ip、device_ip:5555 或设备 id）
     * 解析成远端共享引用在 lite_cluster_device_ref 里的规范 device_key。
     * 任务调度链路（SystemTask / 派单）对非真机习惯用 {@code deviceIp:5555}，而共享引用按 arm-key 路由，
     * 不统一成同一个 key 会找不到归属节点，任务被误当成本机任务执行而失败。找不到返回 null。
     */
    public String resolveSharedKeyForPhone(String phone) {
        if (phone == null || phone.isBlank()) return null;
        String p = phone.trim();
        try {
            List<String> rows = jdbc.query(
                    "SELECT r.device_key FROM lite_cluster_device_ref r JOIN mobile_device d ON d.id = r.id "
                            + "WHERE d.asset_source = ? AND d.deleted = 0 AND ("
                            + "r.device_key = ? OR d.device_code = ? OR d.serial_number = ? OR CAST(d.id AS TEXT) = ? "
                            + "OR d.device_ip = ? OR (COALESCE(d.device_ip,'') || ':' || COALESCE(NULLIF(TRIM(d.device_port),''),'5555')) = ?) "
                            + "ORDER BY r.id LIMIT 1",
                    (rs, i) -> rs.getString(1),
                    ASSET_SOURCE_SHARED, p, p, p, p, p, p);
            return rows.isEmpty() ? null : rows.get(0);
        } catch (Exception e) {
            markLocalReadError("解析共享设备任务地址 " + p, e);
            return null;
        }
    }

    /**
     * 归属节点侧：把对端传来的任务设备地址解析成本机规范 key（arm key 或真机 device_code）。
     * 支持 arm key、ip:port、设备 id；本机没有该设备或非可共享设备返回 null。
     */
    public String resolveLocalKeyForPhone(String phone) {
        if (phone == null || phone.isBlank()) return null;
        String p = phone.trim();
        if (hasRealDeviceRow(p)) return p;
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT d.id, d.device_code, d.asset_source FROM mobile_device d "
                            + "LEFT JOIN mobile_arm_server s ON s.id = d.arm_id "
                            + "WHERE d.deleted = 0 AND ("
                            + "(d.asset_source IN ('LOCAL_USB','LOCAL_LAN') AND d.is_real_phone = '1' AND (d.device_code = ? OR d.serial_number = ?)) OR "
                            + "(d.asset_source = 'LOCAL_ARM' AND d.deployed = 1 AND COALESCE(d.device_ip,'') <> '' "
                            + "AND COALESCE(UPPER(s.chip_code),'') <> 'CLOUD_PHONE' AND ("
                            + "CAST(d.id AS TEXT) = ? OR d.device_ip = ? "
                            + "OR (d.device_ip || ':' || COALESCE(NULLIF(TRIM(d.device_port),''),'5555')) = ?))"
                            + ") ORDER BY d.id LIMIT 1", p, p, p, p, p);
            if (rows.isEmpty()) return null;
            Map<String, Object> r = rows.get(0);
            String src = String.valueOf(r.get("asset_source"));
            if ("LOCAL_ARM".equalsIgnoreCase(src)) return armDeviceKey(((Number) r.get("id")).longValue());
            return String.valueOf(r.get("device_code"));
        } catch (Exception e) {
            markLocalReadError("解析本机任务设备地址 " + p, e);
            return null;
        }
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

    /** 公共能力：从 key 解析 ARM 设备 id（只有本机节点生成的 key 才有效）。 */
    public Long resolveArmId(String key) {
        return parseArmKey(key);
    }

    /** SQLite 的 device_port 列是 varchar，JDBC 可能返回 String 而不是 Number，需要兼容解析。 */
    private static Integer parseInt(Object value) {
        if (value == null) return null;
        if (value instanceof Number n) return n.intValue();
        String s = String.valueOf(value).trim();
        if (s.isEmpty()) return null;
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return null; }
    }

    private static String trim(String s, int max) {
        if (s == null) return null;
        String v = s.trim();
        return v.length() > max ? v.substring(0, max) : v;
    }
}
