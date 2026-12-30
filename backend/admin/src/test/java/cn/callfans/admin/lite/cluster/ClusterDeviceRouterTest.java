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

        // 本机 adb 已持有该序列号（WiFi 直连场景）：仍必须识别为远端引用并走归属节点，不能绕过 ACL/只读校验
        when(routes.resolveOwner("LOCAL-USB")).thenReturn(new LiteClusterRouteService.Resolution(false, "LOCAL-USB", peerA.nodeId(),
                peerA.name(), peerA.baseUrl(), peerA.fingerprint(), "usb", "Local", "ONLINE", "node-d-0004,node-a-0001", peerA));
        devices.upsertRef("node-a-0001", "LOCAL-USB", 8L, "Local", "usb", "ONLINE");
        long localRef = devices.refByNodeAndKey("node-a-0001", "LOCAL-USB").id();
        ClusterDeviceRouter.RemoteTarget localOwnedRemote = router.resolve(localRef);
        assertNotNull(localOwnedRemote);
        assertTrue(localOwnedRemote.resolvable());
        assertEquals("node-a-0001", localOwnedRemote.peer().nodeId());

        // 本机原生离线设备：交给原有逻辑报离线
        ClusterTestSupport.localDevice(jdbc, "NATIVE-OFF", "Native Offline", "LOCAL_USB", "OFFLINE");
        Long nativeId = jdbc.queryForObject("SELECT id FROM mobile_device WHERE device_code='NATIVE-OFF'", Long.class);
        assertNull(router.resolve(nativeId));

        // 云机设备不走集群路由
        jdbc.update("INSERT INTO mobile_device (device_code, device_name, asset_source, device_status, is_real_phone, deleted) VALUES ('cloud-1','Cloud','CLOUD_PHONE','ONLINE','0',0)");
        Long cloudId = jdbc.queryForObject("SELECT id FROM mobile_device WHERE device_code='cloud-1'", Long.class);
        assertNull(router.resolve(cloudId));

        // USB/ARM 共享设备直接代理，不做同步 exists 探测（避免对端忙/超时导致“不可达”）
        verify(routes, never()).remoteStatus(eq(peerA), eq("USB-1"), anyBoolean());
        assertFalse(t.busy());
        assertFalse(t.missing());

        // WiFi 共享设备才探测 busy / 是否仍共享
        when(routes.resolveOwner("WIFI-1")).thenReturn(new LiteClusterRouteService.Resolution(false, "WIFI-1", peerA.nodeId(),
                peerA.name(), peerA.baseUrl(), peerA.fingerprint(), "wifi", "WiFi 手机", "ONLINE", "node-d-0004,node-a-0001", peerA));
        devices.upsertRef("node-a-0001", "WIFI-1", 9L, "WiFi 手机", "wifi", "ONLINE");
        long wifiRef = devices.refByNodeAndKey("node-a-0001", "WIFI-1").id();
        when(routes.remoteStatus(eq(peerA), eq("WIFI-1"), anyBoolean()))
                .thenReturn(new cn.callfans.admin.lite.cluster.LiteClusterDeviceService.RemoteStatus(true, true, true, "ONLINE", "wifi", "WiFi 手机"));
        ClusterDeviceRouter.RemoteTarget busy = router.resolve(wifiRef);
        assertNotNull(busy);
        assertTrue(busy.resolvable());
        assertTrue(busy.busy(), "归属节点报告忙碌时业务层应禁止 WiFi 直连（走中继）");
        assertFalse(busy.missing());
        when(routes.remoteStatus(eq(peerA), eq("WIFI-1"), anyBoolean()))
                .thenReturn(new cn.callfans.admin.lite.cluster.LiteClusterDeviceService.RemoteStatus(false, false, false, "OFFLINE", "wifi", "WiFi 手机"));
        ClusterDeviceRouter.RemoteTarget gone = router.resolve(wifiRef);
        assertNotNull(gone);
        assertTrue(gone.resolvable(), "仍能解析到归属节点，由代理过滤器返回明确的“已结束共享”提示");
        assertTrue(gone.missing());
        // 探测失败（null）不能当成设备不存在
        when(routes.remoteStatus(eq(peerA), eq("WIFI-1"), anyBoolean())).thenReturn(null);
        ClusterDeviceRouter.RemoteTarget unknown = router.resolve(wifiRef);
        assertTrue(unknown.resolvable());
        assertFalse(unknown.missing());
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
        // 控制/剪贴板必须走归属节点代理，确保只读共享与节点权限校验生效
        assertFalse(ClusterDeviceRouter.allowsWifiDirect("/input"));
        assertFalse(ClusterDeviceRouter.allowsWifiDirect("/clipboard"));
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
