package cn.callfans.admin.lite.cluster;

import cn.callfans.admin.lite.LiteAdbDeviceService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LiteClusterRouteTest {
    private static final ObjectMapper JSON = LiteClusterCodec.json();

    static final class Node {
        final String id, name, url, fp;
        final JdbcTemplate jdbc;
        final LiteClusterIdentity identity;
        final LiteClusterPeerService peers;
        final LiteClusterDeviceService devices;
        final LiteClusterRouteService routes;
        final List<LiteClusterPeerService.Peer> online = new ArrayList<>();
        final Map<String, LiteClusterPeerService.Peer> peerMap = new HashMap<>();
        final AtomicInteger lookupCalls = new AtomicInteger();

        Node(String id, String name, String url, char fpChar, Set<String> adbOwned) throws Exception {
            this.id = id;
            this.name = name;
            this.url = url;
            this.fp = ClusterTestSupport.fp(fpChar);
            this.jdbc = ClusterTestSupport.db();
            this.identity = new LiteClusterIdentity(jdbc, name, id);
            this.peers = mock(LiteClusterPeerService.class);
            this.devices = new LiteClusterDeviceService(jdbc, peers, identity);
            LiteAdbDeviceService adb = ClusterTestSupport.adb(adbOwned);
            this.devices.setAdbForTest(adb);
            this.routes = new LiteClusterRouteService(jdbc, peers, devices, identity, 3, 2000, 6000, 4, 600_000L);
            lenient().when(peers.identity()).thenReturn(identity);
            lenient().when(peers.selfInfo()).thenAnswer(inv -> new LiteClusterCodec.NodeInfo(id, name, List.of(url), fp));
            lenient().when(peers.onlinePeers()).thenAnswer(inv -> new ArrayList<>(online));
            lenient().when(peers.byNodeId(anyString())).thenAnswer(inv -> peerMap.get(inv.getArgument(0)));
        }

        LiteClusterCodec.NodeInfo info() { return new LiteClusterCodec.NodeInfo(id, name, List.of(url), fp); }

        LiteClusterPeerService.Peer peer(String nodeId, String nodeName, String baseUrl, String fingerprint, String tokenOut) {
            LiteClusterPeerService.Peer p = new LiteClusterPeerService.Peer(1, nodeId, nodeName, baseUrl, fingerprint, tokenOut,
                    "operate", "active", true, System.currentTimeMillis(), 5, null, null, System.currentTimeMillis());
            peerMap.put(nodeId, p);
            return p;
        }

        void link(LiteClusterPeerService.Peer p) { online.add(p); }
    }

    private static void wireLookup(Node from, Node to, LiteClusterPeerService.Peer dummyCaller) {
        when(from.peers.call(any(), eq("POST"), eq("/team/cluster/lookup"), anyString(), anyInt())).thenAnswer(inv -> {
            LiteClusterPeerService.Peer target = inv.getArgument(0);
            if (!target.nodeId().equals(to.id)) return new LiteClusterPeerService.HttpResult(0, "no route");
            from.lookupCalls.incrementAndGet();
            JsonNode req = JSON.readTree((String) inv.getArgument(3));
            Map<String, Object> resp = to.routes.handleLookup(req, dummyCaller);
            return new LiteClusterPeerService.HttpResult(200, JSON.writeValueAsString(resp));
        });
    }

    @Test
    void chainLookupFindsOwnerBindsMutuallyAndCachesDirectRoute() throws Exception {
        Node d = new Node("node-d-0004", "leiq-mac", "https://172.25.59.4:13202", 'd', Set.of());
        Node c = new Node("node-c-0003", "node-c", "https://172.25.59.3:13202", 'c', Set.of());
        Node b = new Node("node-b-0002", "node-b", "https://172.25.59.2:13202", 'b', Set.of());
        Node a = new Node("node-a-0001", "jingao-mac", "https://172.25.59.1:13202", 'a', Set.of("USB-A"));
        ClusterTestSupport.localDevice(a.jdbc, "USB-A", "Pixel 8", "LOCAL_USB", "ONLINE");

        LiteClusterPeerService.Peer pa = b.peer(a.id, a.name, a.url, a.fp, "b-to-a");
        LiteClusterPeerService.Peer pb = c.peer(b.id, b.name, b.url, b.fp, "c-to-b");
        LiteClusterPeerService.Peer pc = d.peer(c.id, c.name, c.url, c.fp, "d-to-c");
        d.peer(a.id, a.name, a.url, a.fp, "d-to-a-after-bind"); // 绑定后 byNodeId(A) 能取到
        b.link(pa);
        c.link(pb);
        d.link(pc);
        LiteClusterPeerService.Peer callerD = new LiteClusterPeerService.Peer(99, d.id, d.name, d.url, d.fp, "", "operate", "active", true, 0L, 0, null, null, 0L);

        // 查链：d -> c -> b -> a（每次 HTTP 调用都交给对应节点的 handleLookup）
        wireLookup(d, c, callerD);
        wireLookup(c, b, pc);
        wireLookup(b, a, pb);
        // 双向注册：d 调 a 的 /team/cluster/bind
        when(d.peers.callUrl(eq(a.url), eq(a.fp), eq("POST"), eq("/team/cluster/bind"), anyString(), isNull(), anyInt())).thenAnswer(inv -> {
            JsonNode req = JSON.readTree((String) inv.getArgument(4));
            Map<String, Object> resp = a.routes.handleBind(req);
            return new LiteClusterPeerService.HttpResult(200, JSON.writeValueAsString(resp));
        });

        LiteClusterRouteService.Resolution res = d.routes.resolveOwner("USB-A");
        assertNotNull(res);
        assertFalse(res.local());
        assertEquals(a.id, res.ownerNodeId());
        assertEquals(a.name, res.ownerName());
        assertEquals(String.join(",", d.id, c.id, b.id, a.id), res.path(), "调用链路应为 d→c→b→a");
        assertEquals("usb", res.connectionType());
        assertEquals(1, d.lookupCalls.get());
        assertEquals(1, c.lookupCalls.get());
        assertEquals(1, b.lookupCalls.get());
        // 双方都写入了对等注册
        verify(a.peers).upsertFromBind(any(), anyString(), anyString());
        verify(d.peers).upsertFromBind(any(), anyString(), anyString());
        // 直连路由缓存
        LiteClusterRouteService.RouteRow row = d.routes.route("USB-A");
        assertNotNull(row);
        assertTrue(row.direct());
        assertEquals(a.id, row.ownerNodeId());

        // 第二次解析：命中缓存，只校验 owner exists（stub 到 a.existsInfo），不再经过 c/b 查链
        when(d.peers.call(eq(pc), eq("GET"), contains("/device/"), isNull(), anyInt())).thenReturn(new LiteClusterPeerService.HttpResult(0, ""));
        when(d.peers.call(argThat(p -> p != null && p.nodeId().equals(a.id)), eq("GET"), eq("/team/cluster/device/USB-A/exists"), isNull(), anyInt()))
                .thenAnswer(inv -> new LiteClusterPeerService.HttpResult(200, JSON.writeValueAsString(a.routes.existsInfo("USB-A"))));
        LiteClusterRouteService.Resolution again = d.routes.resolveOwner("USB-A");
        assertNotNull(again);
        assertEquals(a.id, again.ownerNodeId());
        assertEquals(1, c.lookupCalls.get(), "缓存命中后不应再向 c 查链");
        assertEquals(1, b.lookupCalls.get(), "缓存命中后不应再向 b 查链");
    }

    @Test
    void lookupPreventsLoopAndBindTicketIsOneTime() throws Exception {
        Node a = new Node("node-a-0001", "jingao-mac", "https://172.25.59.1:13202", 'a', Set.of("USB-A"));
        ClusterTestSupport.localDevice(a.jdbc, "USB-A", "Pixel 8", "LOCAL_USB", "ONLINE");
        LiteClusterPeerService.Peer dummy = new LiteClusterPeerService.Peer(1, "node-d-0004", "lemo", "https://172.25.59.4:13202", ClusterTestSupport.fp('d'),
                "x", "operate", "active", true, 0L, 0, null, null, 0L);

        // 环路：visited 里已经有 a
        ObjectNode loopReq = JSON.createObjectNode();
        loopReq.put("deviceKey", "USB-A");
        loopReq.set("origin", LiteClusterCodec.nodeJson(dummyInfo()));
        loopReq.putArray("visited").add(a.id);
        loopReq.put("ttl", 3);
        loopReq.put("deadline", System.currentTimeMillis() + 5000);
        Map<String, Object> loop = a.routes.handleLookup(loopReq, dummy);
        assertEquals(false, loop.get("found"));
        assertEquals(true, loop.get("loop"));

        // 正常命中：拿到一次性 ticket
        ObjectNode req = JSON.createObjectNode();
        req.put("deviceKey", "USB-A");
        req.set("origin", LiteClusterCodec.nodeJson(dummyInfo()));
        req.putArray("visited").add("node-d-0004");
        req.put("ttl", 3);
        req.put("deadline", System.currentTimeMillis() + 5000);
        Map<String, Object> hit = a.routes.handleLookup(req, dummy);
        assertEquals(true, hit.get("found"));
        String ticket = String.valueOf(hit.get("ticket"));
        assertFalse(ticket.isBlank());

        ObjectNode bind = JSON.createObjectNode();
        bind.put("ticket", ticket);
        bind.put("deviceKey", "USB-A");
        bind.set("node", LiteClusterCodec.nodeJson(dummyInfo()));
        bind.put("tokenForPeer", LiteClusterCodec.randomToken());
        Map<String, Object> bindResp = a.routes.handleBind(bind);
        assertEquals(200, bindResp.get("code"));
        assertFalse(String.valueOf(bindResp.get("token")).isBlank());
        verify(a.peers).upsertFromBind(any(), anyString(), anyString());

        // 同一 ticket 第二次被拒绝
        assertThrows(IllegalArgumentException.class, () -> a.routes.handleBind(bind));
    }

    private static LiteClusterCodec.NodeInfo dummyInfo() {
        return new LiteClusterCodec.NodeInfo("node-d-0004", "leiq-mac", List.of("https://172.25.59.4:13202"), ClusterTestSupport.fp('d'));
    }

    @Test
    void queryIdDedupeNegativeCacheAndUnsharedDeviceNotClaimed() throws Exception {
        Node a = new Node("node-a-0001", "jingao-mac", "https://172.25.59.1:13202", 'a', Set.of("USB-A"));
        ClusterTestSupport.localDevice(a.jdbc, "USB-A", "Pixel 8", "LOCAL_USB", "ONLINE");
        LiteClusterPeerService.Peer dummy = new LiteClusterPeerService.Peer(1, "node-d-0004", "leimo", "https://172.25.59.4:13202",
                ClusterTestSupport.fp('d'), "x", "operate", "active", true, 0L, 0, null, null, 0L);
        ObjectNode req = JSON.createObjectNode();
        req.put("deviceKey", "USB-A");
        req.put("queryId", "query-1");
        req.set("origin", LiteClusterCodec.nodeJson(dummyInfo()));
        req.putArray("visited").add("node-d-0004");
        req.put("ttl", 2);
        req.put("deadline", System.currentTimeMillis() + 5000);
        Map<String, Object> first = a.routes.handleLookup(req, dummy);
        assertEquals(true, first.get("found"));
        Map<String, Object> dup = a.routes.handleLookup(req, dummy);
        assertEquals(false, dup.get("found"));
        assertEquals(true, dup.get("duplicate"), "同一 queryId 2 秒内只处理一次");

        // 关闭共享后不再声称归属（lookup 查不到 + exists=false）
        assertTrue(a.devices.setShared("USB-A", false));
        assertFalse(a.routes.existsInfo("USB-A").get("exists").equals(true));
        ObjectNode req2 = JSON.createObjectNode();
        req2.put("deviceKey", "USB-A");
        req2.put("queryId", "query-2");
        req2.set("origin", LiteClusterCodec.nodeJson(dummyInfo()));
        req2.putArray("visited").add("node-d-0004");
        req2.put("ttl", 2);
        req2.put("deadline", System.currentTimeMillis() + 5000);
        Map<String, Object> afterUnshare = a.routes.handleLookup(req2, dummy);
        assertEquals(false, afterUnshare.get("found"));

        // 负缓存：5 秒内重复解析失败设备，不再发起查链 HTTP
        Node d = new Node("node-d-0004", "leiq-mac", "https://172.25.59.4:13202", 'd', Set.of());
        LiteClusterPeerService.Peer pc = d.peer("node-c-0003", "c", "https://c:13202", ClusterTestSupport.fp('c'), "tok");
        d.link(pc);
        AtomicInteger calls = new AtomicInteger();
        when(d.peers.call(any(), eq("POST"), eq("/team/cluster/lookup"), anyString(), anyInt())).thenAnswer(inv -> {
            calls.incrementAndGet();
            return new LiteClusterPeerService.HttpResult(200, "{\"code\":200,\"found\":false}");
        });
        assertNull(d.routes.resolveOwner("NOPE-KEY"));
        assertNull(d.routes.resolveOwner("NOPE-KEY"));
        assertEquals(1, calls.get(), "负缓存 5 秒内不重复查链");
    }

    @Test
    void sharedRefResolvesDirectlyToOwnerEvenWhenHeartbeatMarkedOffline() throws Exception {
        Node d = new Node("node-d-0004", "leiq-mac", "https://172.25.59.4:13202", 'd', Set.of());
        Node a = new Node("node-a-0001", "armPhone-cs", "https://172.25.59.1:13202", 'a', Set.of());
        String key = "arm-node-a-0-2077602031437783043";
        d.devices.upsertRef(a.id, key, 2077602031437783043L, "aibox-59", "arm", "ONLINE");
        // 心跳偶发超时：peer 仍是 active 但 online=false，共享设备仍应直接解析到归属节点
        LiteClusterPeerService.Peer offline = new LiteClusterPeerService.Peer(1, a.id, a.name, a.url, a.fp, "tok", "operate",
                "active", false, System.currentTimeMillis(), 5, null, null, System.currentTimeMillis());
        d.peerMap.put(a.id, offline);

        LiteClusterRouteService.Resolution res = d.routes.resolveOwner(key);
        assertNotNull(res, "共享引用记录了归属节点，不应因为 online=false 或没有路由缓存而判不可达");
        assertFalse(res.local());
        assertEquals(a.id, res.ownerNodeId());
        assertNotNull(res.peer());
        assertEquals(0, d.lookupCalls.get(), "直接按引用解析，不应发起查链");
    }
}
