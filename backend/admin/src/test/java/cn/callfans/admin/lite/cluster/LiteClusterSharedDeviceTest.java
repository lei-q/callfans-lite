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
        assertEquals("ONLINE", row.get("device_status"));
        assertEquals("192.168.1.5", row.get("device_ip"));
        assertEquals("14", row.get("system_version"));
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
}
