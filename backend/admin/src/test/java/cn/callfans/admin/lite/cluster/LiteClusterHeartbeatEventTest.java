package cn.callfans.admin.lite.cluster;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LiteClusterHeartbeatEventTest {
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = LiteClusterCodec.json();

    @Test
    void eventPairingComputesRecoveryDurationAndIncomingEventsAreIdempotent() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterIdentity identity = new LiteClusterIdentity(jdbc, "self-node", "node-self-001");
        LiteClusterPeerService peers = mock(LiteClusterPeerService.class);
        when(peers.onlinePeers()).thenReturn(List.of());
        LiteClusterDeviceService devices = new LiteClusterDeviceService(jdbc, peers, identity);
        devices.setAdbForTest(ClusterTestSupport.adb(Set.of()));
        LiteClusterEventService events = new LiteClusterEventService(jdbc, peers, devices, identity, 30, 5000);

        events.onLocalDeviceChanged("USB-1", "Pixel 8", "OFFLINE", "adb_disconnected");
        events.onLocalDeviceChanged("USB-1", "Pixel 8", "ONLINE", "adb_connected");
        Map<String, Object> page = events.listEvents("DEVICE", null, null, null, null, 1, 20);
        List<Map<String, Object>> recs = (List<Map<String, Object>>) page.get("records");
        assertEquals(2, recs.size());
        Map<String, Object> online = recs.get(0);
        assertEquals("ONLINE", online.get("state"));
        Map<String, Object> offline = recs.get(1);
        assertEquals("OFFLINE", offline.get("state"));
        assertNotNull(offline.get("recoveredAt"), "恢复时间回填在离线记录上");
        assertNotNull(offline.get("durationMs"));
        assertTrue(((Number) offline.get("durationMs")).longValue() >= 0);

        // 对端节点离线事件：落库 + 派生设备离线；重复推送幂等
        devices.upsertRef("node-remote", "USB-9", 1L, "远程手机", "usb", "ONLINE");
        LiteClusterPeerService.Peer caller = new LiteClusterPeerService.Peer(1, "node-remote", "remote", "https://r:13202",
                ClusterTestSupport.fp('r'), "x", "operate", "active", true, 0L, 0, null, null, 0L);
        ObjectNode ev = JSON.createObjectNode();
        ev.put("eventId", "ev-node-offline-1");
        ev.put("kind", "NODE");
        ev.put("targetId", "node-remote");
        ev.put("targetName", "remote");
        ev.put("ownerNodeId", "node-remote");
        ev.put("ownerNodeName", "remote");
        ev.put("state", "OFFLINE");
        ev.put("reason", "heartbeat_timeout");
        ev.put("detectedBy", "node-self-001");
        ev.put("occurredAt", System.currentTimeMillis());
        ev.put("ttl", 1);
        ArrayNode arr = JSON.createArrayNode().add(ev);
        events.handleIncomingEvents(caller, arr);
        assertEquals("OFFLINE", devices.refByNodeAndKey("node-remote", "USB-9").status());
        Map<String, Object> devPage = events.listEvents("DEVICE", "node-remote", "OFFLINE", null, null, 1, 20);
        assertEquals(1, ((Number) devPage.get("total")).intValue());
        // 重复推送不重复写
        events.handleIncomingEvents(caller, arr);
        assertEquals(1, ((Number) events.listEvents("DEVICE", "node-remote", "OFFLINE", null, null, 1, 20).get("total")).intValue());
        assertEquals(1, ((Number) events.listEvents("NODE", "node-remote", "OFFLINE", null, null, 1, 20).get("total")).intValue());
    }

    @Test
    void deviceShareOffHidesDeviceEmitsUnsharedAndBusyFlagWorks() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterIdentity identity = new LiteClusterIdentity(jdbc, "self-node", "node-self-001");
        LiteClusterPeerService peers = mock(LiteClusterPeerService.class);
        when(peers.onlinePeers()).thenReturn(List.of());
        when(peers.identity()).thenReturn(identity);
        LiteClusterDeviceService devices = new LiteClusterDeviceService(jdbc, peers, identity);
        devices.setAdbForTest(ClusterTestSupport.adb(Set.of("USB-1")));
        ClusterTestSupport.localDevice(jdbc, "USB-1", "Pixel 8", "LOCAL_USB", "ONLINE");
        LiteClusterEventService events = new LiteClusterEventService(jdbc, peers, devices, identity, 30, 5000);

        assertTrue(devices.isShared("USB-1"));
        assertEquals(1, devices.sharedLocalDevices().size());
        String hash1 = devices.deviceHash();
        assertTrue(devices.setShared("USB-1", false));
        assertFalse(devices.isShared("USB-1"));
        assertFalse(devices.claimableLocally("USB-1"));
        assertEquals(0, devices.sharedLocalDevices().size());
        assertNotEquals(hash1, devices.deviceHash(), "共享开关变化应改变设备摘要让对端对齐快照");
        assertFalse((Boolean) devices.aggregate().get(0).get("shared"));
        events.onLocalDeviceShareChanged("USB-1", "Pixel 8", false);
        Map<String, Object> unshared = events.listEvents("DEVICE", null, "UNSHARED", null, null, 1, 20);
        assertEquals(1, ((Number) unshared.get("total")).intValue());

        // 对端收到 UNSHARED 事件后删除本机引用
        devices.upsertRef("node-remote", "USB-9", 1L, "远程设备", "usb", "ONLINE");
        LiteClusterPeerService.Peer caller = new LiteClusterPeerService.Peer(1, "node-remote", "remote", "https://r:13202",
                ClusterTestSupport.fp('r'), "x", "operate", "active", true, 0L, 0, null, null, 0L);
        ObjectNode ev = JSON.createObjectNode();
        ev.put("eventId", "ev-unshared-1");
        ev.put("kind", "DEVICE");
        ev.put("targetId", "USB-9");
        ev.put("targetName", "远程设备");
        ev.put("ownerNodeId", "node-remote");
        ev.put("state", "UNSHARED");
        ev.put("reason", "share_off");
        ev.put("detectedBy", "node-remote");
        ev.put("occurredAt", System.currentTimeMillis());
        ev.put("ttl", 0);
        events.handleIncomingEvents(caller, JSON.createArrayNode().add(ev));
        assertNull(devices.refByNodeAndKey("node-remote", "USB-9"), "收到 UNSHARED 后清除对端设备引用");

        // busy 判定：脚本运行中 / 投屏会话 / 剪贴板会话
        org.springframework.beans.factory.ObjectProvider<cn.callfans.admin.lite.LiteScriptRunner> runnerProv = mock(org.springframework.beans.factory.ObjectProvider.class);
        cn.callfans.admin.lite.LiteScriptRunner runner = mock(cn.callfans.admin.lite.LiteScriptRunner.class);
        when(runner.isDeviceBusy("USB-1")).thenReturn(false);
        when(runnerProv.getIfAvailable()).thenReturn(runner);
        org.springframework.test.util.ReflectionTestUtils.setField(devices, "runnerProvider", runnerProv);
        assertFalse(devices.isBusy("USB-1"));
        when(runner.isDeviceBusy("USB-1")).thenReturn(true);
        assertTrue(devices.isBusy("USB-1"), "脚本任务运行/排队时设备忙碌");
        when(runner.isDeviceBusy("USB-1")).thenReturn(false);
        org.springframework.beans.factory.ObjectProvider<cn.callfans.admin.lite.LiteStreamService> streamProv = mock(org.springframework.beans.factory.ObjectProvider.class);
        cn.callfans.admin.lite.LiteStreamService stream = mock(cn.callfans.admin.lite.LiteStreamService.class);
        when(stream.hasActiveStream("USB-1")).thenReturn(true);
        when(streamProv.getIfAvailable()).thenReturn(stream);
        org.springframework.test.util.ReflectionTestUtils.setField(devices, "streamProvider", streamProv);
        assertTrue(devices.isBusy("USB-1"), "实时投屏会话也算忙碌");
    }

    @Test
    void heartbeatMarksPeerOfflineAfterThreeFailuresAndRecoversOnSuccess() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterIdentity identity = new LiteClusterIdentity(jdbc, "self-node", "node-self-001");
        LiteClusterPeerService peers = mock(LiteClusterPeerService.class);
        when(peers.identity()).thenReturn(identity);
        when(peers.onlinePeers()).thenReturn(List.of());
        LiteClusterDeviceService devices = new LiteClusterDeviceService(jdbc, peers, identity);
        devices.setAdbForTest(ClusterTestSupport.adb(Set.of()));
        LiteClusterEventService events = new LiteClusterEventService(jdbc, peers, devices, identity, 30, 5000);
        LiteClusterRouteService routes = mock(LiteClusterRouteService.class);

        LiteClusterPeerService.Peer initial = new LiteClusterPeerService.Peer(1, "node-remote", "remote", "https://r:13202",
                ClusterTestSupport.fp('r'), "tok", "operate", "active", true, System.currentTimeMillis(), 5, null, null, System.currentTimeMillis());
        AtomicReference<LiteClusterPeerService.Peer> current = new AtomicReference<>(initial);
        when(peers.activePeers()).thenAnswer(inv -> List.of(current.get()));
        when(peers.byNodeId("node-remote")).thenAnswer(inv -> current.get());
        doAnswer(inv -> {
            boolean online = inv.getArgument(1);
            current.set(current.get().withOnline(online));
            return null;
        }).when(peers).markOnline(eq("node-remote"), anyBoolean(), any(), any(), any());

        AtomicBoolean healthy = new AtomicBoolean(false);
        when(peers.call(any(), eq("GET"), eq("/team/cluster/heartbeat"), isNull(), anyInt())).thenAnswer(inv -> {
            if (!healthy.get()) return new LiteClusterPeerService.HttpResult(0, "timeout");
            ObjectNode n = JSON.createObjectNode();
            n.put("code", 200);
            n.put("nodeId", "node-remote");
            n.put("deviceVersion", 3);
            n.put("deviceHash", "abc");
            return new LiteClusterPeerService.HttpResult(200, JSON.writeValueAsString(n));
        });
        when(peers.call(any(), eq("GET"), eq("/team/cluster/devices"), isNull(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"devices\":[]}"));

        LiteClusterHeartbeatJob hb = new LiteClusterHeartbeatJob(peers, devices, events, routes, 3, 2000);
        hb.tick();
        hb.tick();
        assertTrue(current.get().online(), "两次失败还不应判离线");
        verify(peers, never()).markOnline(eq("node-remote"), eq(false), any(), any(), any());
        hb.tick();
        assertFalse(current.get().online(), "连续 3 次失败判离线");
        verify(peers, times(1)).markOnline(eq("node-remote"), eq(false), any(), any(), any());
        verify(routes, times(1)).markOwnerOffline("node-remote");
        Map<String, Object> offlinePage = events.listEvents("NODE", "node-remote", "OFFLINE", null, null, 1, 20);
        assertEquals(1, ((Number) offlinePage.get("total")).intValue());

        healthy.set(true);
        hb.tick();
        assertTrue(current.get().online(), "1 次成功恢复在线");
        verify(peers, times(1)).markOnline(eq("node-remote"), eq(true), any(), any(), any());
        List<Map<String, Object>> nodeEvents = (List<Map<String, Object>>) events.listEvents("NODE", "node-remote", null, null, null, 1, 20).get("records");
        assertEquals(2, nodeEvents.size());
        assertEquals("ONLINE", nodeEvents.get(0).get("state"));
        assertEquals("OFFLINE", nodeEvents.get(1).get("state"));
        assertNotNull(nodeEvents.get(1).get("recoveredAt"));
    }

    @Test
    void heartbeatSwitchesToAlternateCandidateUrlBeforeCountingFailure() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterIdentity identity = new LiteClusterIdentity(jdbc, "self-node", "node-self-001");
        LiteClusterPeerService peers = mock(LiteClusterPeerService.class);
        when(peers.identity()).thenReturn(identity);
        LiteClusterDeviceService devices = mock(LiteClusterDeviceService.class);
        LiteClusterEventService events = mock(LiteClusterEventService.class);
        LiteClusterRouteService routes = mock(LiteClusterRouteService.class);

        List<String> urls = List.of("https://172.19.0.1:13202", "https://172.25.1.214:13202");
        LiteClusterPeerService.Peer oldPeer = new LiteClusterPeerService.Peer(1, "node-remote", "armPhone-cs",
                urls.get(0), ClusterTestSupport.fp('r'), "tok", "operate", "active", false, 0L, null, null, null, 0L, urls);
        LiteClusterPeerService.Peer newPeer = new LiteClusterPeerService.Peer(1, "node-remote", "armPhone-cs",
                urls.get(1), ClusterTestSupport.fp('r'), "tok", "operate", "active", false, 0L, null, null, null, 0L, urls);
        when(peers.activePeers()).thenReturn(List.of(oldPeer));
        when(peers.call(eq(oldPeer), eq("GET"), eq("/team/cluster/heartbeat"), isNull(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(0, "ConnectException"));
        when(peers.switchToReachable(oldPeer)).thenReturn(newPeer);
        when(peers.call(eq(newPeer), eq("GET"), eq("/team/cluster/heartbeat"), isNull(), anyInt()))
                .thenAnswer(inv -> {
                    ObjectNode n = JSON.createObjectNode();
                    n.put("code", 200);
                    n.put("nodeId", "node-remote");
                    n.put("deviceVersion", 1);
                    n.put("deviceHash", "h");
                    return new LiteClusterPeerService.HttpResult(200, JSON.writeValueAsString(n));
                });
        when(peers.call(eq(newPeer), eq("GET"), eq("/team/cluster/devices"), isNull(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"devices\":[]}"));

        LiteClusterHeartbeatJob hb = new LiteClusterHeartbeatJob(peers, devices, events, routes, 1, 1000);
        hb.tick();
        verify(peers).switchToReachable(oldPeer);
        verify(peers).markOnline(eq("node-remote"), eq(true), any(), eq(1L), eq("h"));
        verify(peers, never()).markOnline(eq("node-remote"), eq(false), any(), any(), any());
    }
}
