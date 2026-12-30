package cn.callfans.admin.lite.cluster;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** 集群共享设备影子行同步：矩阵/设备管理可见的 mobile_device 记录随共享引用同步与清理。 */
class LiteClusterSharedDeviceTest {

    private LiteClusterDeviceService service(JdbcTemplate jdbc) {
        LiteClusterIdentity identity = new LiteClusterIdentity(jdbc, "self", "self-node-0001");
        LiteClusterPeerService peers = mock(LiteClusterPeerService.class);
        return new LiteClusterDeviceService(jdbc, peers, identity);
    }

    @Test
    void upsertRefMaterializesShadowDeviceAndRemovesItOnUnshare() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterDeviceService devices = service(jdbc);

        devices.upsertRef("node-a", "PX-1", 101L, "Pixel 8", "usb", "ONLINE",
                "192.168.1.5", 5555, "Pixel 8", "Google", "14");
        LiteClusterDeviceService.RefDevice ref = devices.refByNodeAndKey("node-a", "PX-1");
        assertNotNull(ref);

        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM mobile_device WHERE id=?", ref.id());
        assertEquals("PX-1", row.get("device_code"));
        assertEquals("Pixel 8", row.get("device_name"));
        assertEquals("CLUSTER_SHARED", row.get("asset_source"));
        assertEquals("1", String.valueOf(row.get("is_real_phone")));
        assertEquals("PX-1", row.get("serial_number"), "共享设备影子行 serial_number 必须是集群 device key（任务 phones_run 用）");
        assertEquals("ONLINE", row.get("device_status"));
        assertEquals("192.168.1.5", row.get("device_ip"));
        assertEquals("14", row.get("system_version"));
        assertEquals(1, ((Number) row.get("con_idx")).intValue(), "共享设备影子行要有显示编号");
        assertEquals(LiteClusterDeviceService.SHARED_ARM_ID, ((Number) row.get("arm_id")).longValue());
        assertEquals(LiteClusterDeviceService.SHARED_NODE_ID, ((Number) row.get("node_id")).longValue());

        Map<String, Object> arm = jdbc.queryForMap("SELECT * FROM mobile_arm_server WHERE id=?", LiteClusterDeviceService.SHARED_ARM_ID);
        assertEquals("集群共享设备", arm.get("arm_name"));
        Map<String, Object> node = jdbc.queryForMap("SELECT * FROM mobile_arm_node WHERE id=?", LiteClusterDeviceService.SHARED_NODE_ID);
        assertEquals("集群共享设备", node.get("node_name"));

        devices.updateRefStatus("node-a", "PX-1", "OFFLINE");
        assertEquals("OFFLINE", jdbc.queryForObject("SELECT device_status FROM mobile_device WHERE id=?", String.class, ref.id()));

        devices.markNodeRefsOffline("node-a");
        assertEquals("OFFLINE", jdbc.queryForObject("SELECT device_status FROM mobile_device WHERE id=?", String.class, ref.id()));

        devices.removeRef("node-a", "PX-1");
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE id=?", Integer.class, ref.id()));
    }

    @Test
    void localDeviceWithSameSerialWinsOverSharedShadow() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterDeviceService devices = service(jdbc);
        jdbc.update("INSERT INTO mobile_device (device_code, device_name, asset_source, device_status, is_real_phone, deleted, creator_id) "
                + "VALUES ('PX-2','Local','LOCAL_USB','ONLINE','1',0,'1')");

        devices.upsertRef("node-a", "PX-2", 102L, "Remote", "usb", "ONLINE");
        LiteClusterDeviceService.RefDevice ref = devices.refByNodeAndKey("node-a", "PX-2");
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE id=?", Integer.class, ref.id()),
                "同序列号已有本机真机时不展示远端副本");

        jdbc.update("DELETE FROM mobile_device WHERE device_code='PX-2'");
        devices.upsertRef("node-a", "PX-2", 102L, "Remote", "usb", "ONLINE");
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE id=?", Integer.class, ref.id()));
    }

    @Test
    void armBoxDeviceIsShareableAndResolvesExecutionAddress() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterDeviceService devices = service(jdbc);
        jdbc.update("INSERT INTO mobile_arm_server (id, arm_name, arm_state, address, chip_code, deleted) VALUES (343,'aibox-67','ONLINE','172.25.0.67','AIBOX_L02',0)");
        jdbc.update("INSERT INTO mobile_device (id, device_code, device_name, asset_source, device_status, device_ip, device_port, model_name, brand, system_version, is_real_phone, deleted, deployed, arm_id) "
                + "VALUES (5001,'0','172.25.55.1','LOCAL_ARM','ONLINE','172.25.55.1',5555,'Pixel 8','Google','15',NULL,0,1,343)");
        jdbc.update("INSERT INTO mobile_arm_server (id, arm_name, arm_state, address, chip_code, deleted) VALUES (392,'cloud','ONLINE','10.0.0.1','CLOUD_PHONE',0)");
        jdbc.update("INSERT INTO mobile_device (id, device_code, device_name, asset_source, device_status, device_ip, device_port, is_real_phone, deleted, deployed, arm_id) "
                + "VALUES (5002,'P6B2','cloud-1','LOCAL_ARM','ONLINE','10.128.58.14',5555,NULL,0,1,392)");

        String key = devices.armDeviceKey(5001);
        assertTrue(key.startsWith("arm-"));
        assertEquals(5001L, devices.parseArmKey(key));
        assertNull(devices.parseArmKey("arm-othernode-5001"), "其他节点的 ARM key 不能被当成本机设备");

        List<LiteClusterDeviceService.LocalDevice> locals = devices.localDevices();
        assertEquals(1, locals.size(), "ARM 盒机设备可共享，云机（WebRTC）不进入 adb 共享列表");
        LiteClusterDeviceService.LocalDevice arm = locals.get(0);
        assertEquals(key, arm.key());
        assertEquals("arm", arm.connectionType());
        assertEquals("172.25.55.1", arm.ip());
        assertEquals(5555, arm.port());
        assertTrue(arm.shared());
        assertEquals("172.25.55.1:5555", devices.executionAddress(key));
        assertEquals("PX-KEY", devices.executionAddress("PX-KEY"), "真机 key 原样作为执行地址");
        assertTrue(devices.hasRealDeviceRow(key));
        assertTrue(devices.isNativeLocalDevice(key));
        assertEquals(Long.valueOf(5001L), devices.findLocalDeviceId(key));
        assertTrue(devices.setShared(key, false));
        assertFalse(devices.isShared(key));
        assertTrue(devices.sharedLocalDevices().isEmpty());
        assertEquals(1, devices.localDevices().size(), "关闭共享只是不对外共享，本机设备仍在列表");
    }

    @Test
    void snowflakeArmDeviceKeyWith19DigitsIsRecognizedOnOwner() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterDeviceService devices = service(jdbc);
        long armId = 2077602031437783043L; // 19 位雪花 ID，超过 int64 安全位数限制前的 18 位规则曾导致全部 ARM 共享失效
        jdbc.update("INSERT INTO mobile_arm_server (id, arm_name, arm_state, address, chip_code, deleted) VALUES (343,'aibox-59','ONLINE','172.25.59.4','AIBOX_L02',0)");
        jdbc.update("INSERT INTO mobile_device (id, device_code, device_name, asset_source, device_status, device_ip, device_port, model_name, brand, system_version, is_real_phone, deleted, deployed, arm_id) "
                + "VALUES (?, '4','172.25.59.4','LOCAL_ARM','ONLINE','172.25.59.4','5555','AIBOX','AIBOX','12',NULL,0,1,343)", armId);

        String key = devices.armDeviceKey(armId);
        assertEquals("arm-self-nod-" + armId, key);
        assertEquals(Long.valueOf(armId), devices.parseArmKey(key), "19 位雪花 ID 必须能解析回本机 ARM 设备");
        assertEquals(Long.valueOf(armId), devices.findLocalDeviceId(key));
        assertEquals(Long.valueOf(armId), devices.findSharedLocalDeviceId(key));
        assertTrue(devices.hasRealDeviceRow(key));
        assertTrue(devices.claimableLocally(key));
        assertEquals("172.25.59.4:5555", devices.executionAddress(key));
        LiteClusterDeviceService.LocalDevice d = devices.localDeviceByKey(key);
        assertNotNull(d);
        assertEquals("arm", d.connectionType());
        assertEquals("ONLINE", d.status());

        // 集群共享页打开本机 ARM 投屏：19 位 deviceId 必须以字符串返回，避免 JS 丢精度
        List<Map<String, Object>> agg = devices.aggregate();
        assertEquals(1, agg.size());
        assertEquals(key, agg.get(0).get("deviceKey"));
        assertTrue(agg.get(0).get("deviceId") instanceof String);
        assertEquals(String.valueOf(armId), agg.get(0).get("deviceId"));

        // 归属节点 /team/cluster/device/{key}/exists 必须返回 exists=true
        LiteClusterIdentity identity = new LiteClusterIdentity(jdbc, "self", "self-node-0001");
        LiteClusterPeerService peers = mock(LiteClusterPeerService.class);
        LiteClusterRouteService routes = new LiteClusterRouteService(jdbc, peers, devices, identity, 3, 2000, 6000, 4, 600_000L);
        Map<String, Object> exists = routes.existsInfo(key);
        assertEquals(Boolean.TRUE, exists.get("exists"));
        assertEquals(Boolean.TRUE, exists.get("shared"));
    }

    @Test
    void materializeExistingRefsBackfillsNumbersForManyRefs() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterDeviceService devices = service(jdbc);
        long now = System.currentTimeMillis();
        for (int i = 0; i < 80; i++) {
            long id = LiteClusterDeviceService.REF_ID_BASE + i + 1;
            jdbc.update("INSERT INTO lite_cluster_device_ref (id, node_id, device_key, name, connection_type, status, last_seen_at) VALUES (?,?,?,?,?,?,?)",
                    id, "node-a", "arm-nodea-" + i, "Dev " + i, "arm", "ONLINE", now);
        }
        long t0 = System.currentTimeMillis();
        devices.materializeExistingRefs();
        long cost = System.currentTimeMillis() - t0;
        assertTrue(cost < 5000, "启动补齐影子行不应卡住，耗时 " + cost + "ms");
        assertEquals(80, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE asset_source='CLUSTER_SHARED' AND con_idx IS NOT NULL", Integer.class));
        assertEquals(80, jdbc.queryForObject("SELECT COUNT(DISTINCT con_idx) FROM mobile_device WHERE asset_source='CLUSTER_SHARED'", Integer.class));

        // 历史遗留/删除节点残留的孤儿影子行应被清理
        jdbc.update("INSERT INTO mobile_device (id, device_code, device_name, asset_source, device_status, is_real_phone, deleted) VALUES (?,?,?,?,?,?,0)",
                LiteClusterDeviceService.REF_ID_BASE + 9999, "orphan-key", "orphan", "CLUSTER_SHARED", "ONLINE", "1");
        devices.materializeExistingRefs();
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE id=?", Integer.class,
                LiteClusterDeviceService.REF_ID_BASE + 9999));
    }

    @Test
    void peerDeviceScopeAndReadOnlyShareAreEnforced() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterDeviceService devices = service(jdbc);
        long now = System.currentTimeMillis();
        jdbc.update("INSERT INTO lite_cluster_peer (node_id, name, base_url, fingerprint, token_out, token_in_hash, permission, status, online, joined_at, updated_at) "
                + "VALUES ('peer-a','A','https://a:13202','fp','tok','hash','operate','active',1,?,?)", now, now);
        jdbc.update("INSERT INTO mobile_arm_server (id, arm_name, arm_state, address, chip_code, deleted) VALUES (343,'aibox-67','ONLINE','172.25.0.67','AIBOX_L02',0)");
        jdbc.update("INSERT INTO mobile_device (id, device_code, device_name, asset_source, device_status, device_ip, device_port, is_real_phone, deleted, deployed, arm_id) "
                + "VALUES (7001,'0','172.25.55.1','LOCAL_ARM','ONLINE','172.25.55.1',5555,NULL,0,1,343)");
        String key = devices.armDeviceKey(7001);
        assertTrue(devices.peerCanAccess("peer-a", key));
        devices.setPeerDeviceScope("peer-a", false, List.of("other-key"));
        assertFalse(devices.peerCanAccess("peer-a", key));
        assertEquals(0, devices.sharedLocalDevicesForPeer("peer-a").size());
        devices.setPeerDeviceScope("peer-a", false, List.of(key));
        assertTrue(devices.peerCanAccess("peer-a", key));
        assertNull(devices.peerDeviceKeys("peer-a") == null ? null : (devices.peerDeviceKeys("peer-a").contains(key) ? null : "missing"));
        devices.setPeerDeviceScope("peer-a", true, List.of());
        assertTrue(devices.peerCanAccess("peer-a", key));

        assertFalse(devices.isDeviceReadOnly(key));
        assertTrue(devices.setShared(key, true, null, true));
        assertTrue(devices.isDeviceReadOnly(key));
        assertTrue(devices.setShared(key, false, null, false));
        assertFalse(devices.isDeviceReadOnly(key));
    }

    @Test
    void shareExpiryAndBatchShareWork() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterDeviceService devices = service(jdbc);
        jdbc.update("INSERT INTO mobile_arm_server (id, arm_name, arm_state, address, chip_code, deleted) VALUES (343,'aibox-67','ONLINE','172.25.0.67','AIBOX_L02',0)");
        jdbc.update("INSERT INTO mobile_device (id, device_code, device_name, asset_source, device_status, device_ip, device_port, is_real_phone, deleted, deployed, arm_id) "
                + "VALUES (6001,'0','172.25.55.1','LOCAL_ARM','ONLINE','172.25.55.1',5555,NULL,0,1,343)");
        String key = devices.armDeviceKey(6001);
        long future = System.currentTimeMillis() + 3600_000L;
        assertTrue(devices.setShared(key, true, future));
        assertTrue(devices.isShared(key));
        assertEquals(Long.valueOf(future), devices.shareExpiresAt(key));
        // 过期共享自动按关闭处理
        jdbc.update("UPDATE lite_cluster_device_share SET expires_at=? WHERE device_key=?", System.currentTimeMillis() - 1000, key);
        assertFalse(devices.isShared(key));
        // 批量共享
        assertEquals(1, devices.setSharedBatch(List.of(key), true, future));
        assertTrue(devices.isShared(key));
        assertEquals(1, devices.setSharedBatch(List.of(key), false, null));
        assertFalse(devices.isShared(key));
    }

    @Test
    void resolvesSharedTaskPhoneAliasesInBothDirections() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterDeviceService devices = service(jdbc);
        long armId = 2077602031437783043L;
        String armKey = "arm-7cddd595-" + armId;
        devices.upsertRef("node-owner-01", armKey, armId, "aibox-59", "arm", "ONLINE",
                "172.25.59.4", 5555, "AIBOX", "AIBOX", "12");
        LiteClusterDeviceService.RefDevice ref = devices.refByNodeAndKey("node-owner-01", armKey);

        // 发起节点：任务里的 ip:5555 / ip / 设备 id / arm key 都能映射回共享引用 key
        assertEquals(armKey, devices.resolveSharedKeyForPhone("172.25.59.4:5555"));
        assertEquals(armKey, devices.resolveSharedKeyForPhone("172.25.59.4"));
        assertEquals(armKey, devices.resolveSharedKeyForPhone(String.valueOf(ref.id())));
        assertEquals(armKey, devices.resolveSharedKeyForPhone(armKey));
        assertNull(devices.resolveSharedKeyForPhone("172.25.60.9:5555"));

        // 归属节点：本机 ARM 设备用 arm key / ip:port / id 都能解析回规范 key
        JdbcTemplate ownerDb = ClusterTestSupport.db();
        LiteClusterDeviceService owner = service(ownerDb);
        ownerDb.update("INSERT INTO mobile_arm_server (id, arm_name, arm_state, address, chip_code, deleted) VALUES (343,'aibox-59','ONLINE','172.25.59.4','AIBOX_L02',0)");
        ownerDb.update("INSERT INTO mobile_device (id, device_code, device_name, asset_source, device_status, device_ip, device_port, model_name, brand, system_version, is_real_phone, deleted, deployed, arm_id) "
                + "VALUES (?, '4','172.25.59.4','LOCAL_ARM','ONLINE','172.25.59.4','5555','AIBOX','AIBOX','12',NULL,0,1,343)", armId);
        String ownerKey = owner.armDeviceKey(armId);
        assertEquals(ownerKey, owner.resolveLocalKeyForPhone(ownerKey));
        assertEquals(ownerKey, owner.resolveLocalKeyForPhone("172.25.59.4:5555"));
        assertEquals(ownerKey, owner.resolveLocalKeyForPhone("172.25.59.4"));
        assertNull(owner.resolveLocalKeyForPhone("172.25.60.9:5555"));
    }

    @Test
    void removeNodeRefsCleansAllShadowsAndSharedLookupsWork() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterDeviceService devices = service(jdbc);
        devices.upsertRef("node-a", "PX-3", 103L, "A", "usb", "ONLINE");
        devices.upsertRef("node-b", "PX-4", 104L, "B", "wifi", "OFFLINE");
        LiteClusterDeviceService.RefDevice a = devices.refByNodeAndKey("node-a", "PX-3");
        LiteClusterDeviceService.RefDevice b = devices.refByNodeAndKey("node-b", "PX-4");

        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE asset_source='CLUSTER_SHARED'", Integer.class));
        assertEquals(2, devices.sharedSourceNodes().size());
        assertEquals(List.of(String.valueOf(a.id())), devices.sharedDeviceIdsBySource("node-a"));
        assertTrue(devices.isSharedDeviceId(a.id()));
        assertEquals(List.of(String.valueOf(a.id()), String.valueOf(b.id())),
                devices.sharedIdsAmong(List.of(a.id(), 999L, b.id())));
        assertNotNull(devices.sharedInfoByIds(List.of(a.id())).get(a.id()));

        devices.removeNodeRefs("node-a");
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE id=?", Integer.class, a.id()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE id=?", Integer.class, b.id()));
    }

    @Test
    void realPhoneFlagAcceptsLiteOneAndPlatformTrue() {
        cn.callfans.mobile.api.entities.MobileDevice d = new cn.callfans.mobile.api.entities.MobileDevice();
        for (String v : new String[]{"1", "true", "TRUE"}) {
            d.setIsRealPhone(v);
            assertTrue(d.isRealPhoneFlag(), v);
        }
        for (String v : new String[]{null, "", "0", "false"}) {
            d.setIsRealPhone(v);
            assertFalse(d.isRealPhoneFlag(), String.valueOf(v));
        }
    }
}
