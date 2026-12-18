package cn.callfans.admin.lite.cluster;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ClusterDeviceRouterTest {
    @Test
    void resolvesRemoteRefNativeLocalAndPulledDevices() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterIdentity identity = new LiteClusterIdentity(jdbc, "leiq-mac", "node-d-0004");
        LiteClusterPeerService peers = mock(LiteClusterPeerService.class);
        LiteClusterDeviceService devices = new LiteClusterDeviceService(jdbc, peers, identity);
        devices.setAdbForTest(ClusterTestSupport.adb(Set.of("LOCAL-USB")));
        LiteClusterRouteService routes = mock(LiteClusterRouteService.class);
        ClusterDeviceRouter router = new ClusterDeviceRouter(jdbc, devices, routes);

        LiteClusterPeerService.Peer peerA = new LiteClusterPeerService.Peer(1, "node-a-0001", "jingao-mac", "https://172.25.59.1:13202",
                ClusterTestSupport.fp('a'), "tok", "operate", "active", true, 0L, 5, null, null, 0L);
        when(routes.resolveOwner("USB-1")).thenReturn(new LiteClusterRouteService.Resolution(false, "USB-1", peerA.nodeId(),
                peerA.name(), peerA.baseUrl(), peerA.fingerprint(), "usb", "Pixel 8", "ONLINE", "node-d-0004,node-a-0001", peerA));

        // 远端设备虚拟引用
        devices.upsertRef("node-a-0001", "USB-1", 7L, "Pixel 8", "usb", "ONLINE");
        long refId = devices.refByNodeAndKey("node-a-0001", "USB-1").id();
        ClusterDeviceRouter.RemoteTarget t = router.resolve(refId);
        assertNotNull(t);
        assertTrue(t.resolvable());
        assertEquals("USB-1", t.deviceKey());
        assertEquals("usb", t.connectionType());
        assertEquals("node-a-0001", t.peer().nodeId());

        // 本机 adb 已持有：按本机处理（不走集群）
        devices.upsertRef("node-a-0001", "LOCAL-USB", 8L, "Local", "usb", "ONLINE");
        long localRef = devices.refByNodeAndKey("node-a-0001", "LOCAL-USB").id();
        assertNull(router.resolve(localRef));

        // 本机原生离线设备：交给原有逻辑报离线
        ClusterTestSupport.localDevice(jdbc, "NATIVE-OFF", "Native Offline", "LOCAL_USB", "OFFLINE");
        Long nativeId = jdbc.queryForObject("SELECT id FROM mobile_device WHERE device_code='NATIVE-OFF'", Long.class);
        assertNull(router.resolve(nativeId));

        // 从主机拉取到本机的设备副本：归属远端节点
        ClusterTestSupport.localDevice(jdbc, "USB-1", "Pulled Pixel", "LOCAL_USB", "ONLINE");
        Long pulledId = jdbc.queryForObject("SELECT id FROM mobile_device WHERE device_code='USB-1'", Long.class);
        jdbc.update("INSERT INTO lite_team_pulled (host_url, type, host_id, local_id, pulled_at) VALUES ('https://host:13202','device',7,?,?)", pulledId, System.currentTimeMillis());
        ClusterDeviceRouter.RemoteTarget pulled = router.resolve(pulledId);
        assertNotNull(pulled);
        assertTrue(pulled.resolvable());
        assertEquals("USB-1", pulled.deviceKey());

        // 云机设备不走集群路由
        jdbc.update("INSERT INTO mobile_device (device_code, device_name, asset_source, device_status, is_real_phone, deleted) VALUES ('cloud-1','Cloud','CLOUD_PHONE','ONLINE','0',0)");
        Long cloudId = jdbc.queryForObject("SELECT id FROM mobile_device WHERE device_code='cloud-1'", Long.class);
        assertNull(router.resolve(cloudId));

        // busy / 已关闭共享：归属节点返回状态后，Router 标记 busy；exists=false 视为不可达
        when(routes.remoteStatus(eq(peerA), eq("USB-1"), anyBoolean()))
                .thenReturn(new cn.callfans.admin.lite.cluster.LiteClusterDeviceService.RemoteStatus(true, true, true, "ONLINE", "usb", "Pixel 8"));
        ClusterDeviceRouter.RemoteTarget busy = router.resolve(refId);
        assertNotNull(busy);
        assertTrue(busy.busy(), "归属节点报告忙碌时业务层应禁止 WiFi 直连（走中继）");
        when(routes.remoteStatus(eq(peerA), eq("USB-1"), anyBoolean()))
                .thenReturn(new cn.callfans.admin.lite.cluster.LiteClusterDeviceService.RemoteStatus(false, false, false, "OFFLINE", "usb", "Pixel 8"));
        ClusterDeviceRouter.RemoteTarget gone = router.resolve(refId);
        assertNotNull(gone);
        assertFalse(gone.resolvable(), "设备未共享/不存在时返回不可达，代理过滤器给 502");
    }

    @Test
    void viewPermissionAndWifiDirectSuffixAndTicketRegistry() {
        assertTrue(LiteClusterPeerService.methodAllowed("view", "GET", "/screen"));
        assertTrue(LiteClusterPeerService.methodAllowed("view", "HEAD", "/screen"));
        assertFalse(LiteClusterPeerService.methodAllowed("view", "POST", "/input"));
        assertFalse(LiteClusterPeerService.methodAllowed("view", "POST", "/action"));
        assertFalse(LiteClusterPeerService.methodAllowed("view", "DELETE", "/files"));
        assertTrue(LiteClusterPeerService.methodAllowed("view", "POST", "/stream-ticket"));
        assertTrue(LiteClusterPeerService.methodAllowed("operate", "POST", "/input"));

        assertTrue(ClusterDeviceRouter.allowsWifiDirect("/screen"));
        assertTrue(ClusterDeviceRouter.allowsWifiDirect("/stream-ticket"));
        assertTrue(ClusterDeviceRouter.allowsWifiDirect("/input"));
        assertFalse(ClusterDeviceRouter.allowsWifiDirect("/files/upload"));
        assertFalse(ClusterDeviceRouter.allowsWifiDirect("/apk"));

        ClusterTicketRegistry reg = new ClusterTicketRegistry();
        LiteClusterPeerService.Peer p = new LiteClusterPeerService.Peer(1, "n1", "A", "https://a:13202", ClusterTestSupport.fp('a'),
                "tok", "operate", "active", true, 0L, 0, null, null, 0L);
        reg.putCluster("ticket-1", 42L, p, "USB-1", 720, 30);
        assertNull(reg.take("ticket-1", 99L), "设备 id 不匹配不消费");
        var rt = reg.take("ticket-1", 42L);
        assertNotNull(rt);
        assertEquals("USB-1", rt.deviceKey());
        assertEquals("tok", rt.token());
        assertEquals("ticket-1", rt.ownerTicket());
        assertNull(reg.take("ticket-1", 42L), "一次性票据");
    }
}
