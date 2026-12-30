package cn.callfans.admin.lite.cluster;

import cn.callfans.admin.lite.cluster.LiteClusterServer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LiteClusterPeerTest {
    private static final ObjectMapper JSON = LiteClusterCodec.json();

    @Test
    void inviteCodecRoundTripAndValidation() {
        LiteClusterCodec.NodeInvite inv = new LiteClusterCodec.NodeInvite("jingao-mac", "node-a", "ABCD2345",
                List.of("https://172.25.59.1:13202"), ClusterTestSupport.fp('a'));
        String encoded = LiteClusterCodec.encode(inv);
        assertTrue(encoded.startsWith("CFC1."));
        LiteClusterCodec.NodeInvite dec = LiteClusterCodec.decode(encoded);
        assertEquals("node-a", dec.nodeId());
        assertEquals("ABCD2345", dec.code());
        assertEquals("https://172.25.59.1:13202", dec.urls().get(0));
        assertEquals(ClusterTestSupport.fp('a'), dec.fingerprint());
        assertThrows(IllegalArgumentException.class, () -> LiteClusterCodec.decode("CFT1.xxx"));
        assertThrows(IllegalArgumentException.class, () -> LiteClusterCodec.decode(encoded.substring(0, encoded.length() - 4)));
    }

    @Test
    void inviteConsumedOnceAndMutualTokensWork() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterIdentity idA = new LiteClusterIdentity(jdbc, "node-a", "node-a-id-0001");
        LiteClusterServer srvA = ClusterTestSupport.server("https://172.25.59.1:13202", ClusterTestSupport.fp('a'));
        LiteClusterPeerService peersA = new LiteClusterPeerService(jdbc, idA, srvA);

        LiteClusterPeerService.InviteView inv = peersA.createInvite(1L, 24L);
        assertFalse(inv.code().isBlank());
        assertEquals("node-a-id-0001", inv.nodeId());
        assertTrue(inv.invite().startsWith("CFC1."));

        LiteClusterCodec.NodeInfo joiner = new LiteClusterCodec.NodeInfo("node-b", "leiq-mac",
                List.of("https://172.25.59.2:13202"), ClusterTestSupport.fp('b'));
        String bTokenForA = LiteClusterCodec.randomToken();
        Map<String, Object> resp = peersA.handleJoin(inv.code(), joiner, bTokenForA);
        String aTokenForB = String.valueOf(resp.get("token"));
        assertEquals(200, resp.get("code"));
        assertFalse(aTokenForB.isBlank());

        // B 用 aTokenForB 调 A：A 校验通过，且 A 记下的 token_out 是 B 给 A 用的令牌
        LiteClusterPeerService.Peer authed = peersA.authenticate(aTokenForB);
        assertNotNull(authed);
        assertEquals("node-b", authed.nodeId());
        assertEquals(bTokenForA, authed.tokenOut());
        assertNull(peersA.authenticate("wrong-token-wrong-token-wrong"));

        // 邀请码一次性
        assertThrows(IllegalArgumentException.class, () -> peersA.handleJoin(inv.code(), joiner, bTokenForA));
        assertEquals(1, peersA.listView().size());
    }

    @Test
    void joinClientStoresPeerWithOutboundAndInboundTokens() throws Exception {
        JdbcTemplate jdbcB = ClusterTestSupport.db();
        LiteClusterIdentity idB = new LiteClusterIdentity(jdbcB, "leiq-mac", "node-b-id-0002");
        LiteClusterServer srvB = ClusterTestSupport.server("https://172.25.59.2:13202", ClusterTestSupport.fp('b'));
        LiteClusterPeerService peersB = spy(new LiteClusterPeerService(jdbcB, idB, srvB));

        AtomicReference<String> tokenForPeerSent = new AtomicReference<>();
        AtomicReference<String> urlCalled = new AtomicReference<>();
        String aTokenForB = "a-token-for-b-1234567890abcdef";
        LiteClusterCodec.NodeInvite inv = new LiteClusterCodec.NodeInvite("jingao-mac", "node-a", "CODE2345",
                List.of("https://172.25.59.1:13202"), ClusterTestSupport.fp('a'));
        doAnswer(invocation -> {
            String url = invocation.getArgument(0);
            String body = invocation.getArgument(4);
            urlCalled.set(url);
            JsonNode req = JSON.readTree(body);
            assertEquals("CODE2345", req.path("code").asText());
            tokenForPeerSent.set(req.path("tokenForPeer").asText());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("code", 200);
            out.put("token", aTokenForB);
            out.put("permission", "operate");
            out.put("node", LiteClusterCodec.nodeJson(new LiteClusterCodec.NodeInfo("node-a", "jingao-mac",
                    List.of("https://172.25.59.1:13202"), ClusterTestSupport.fp('a'))));
            return new LiteClusterPeerService.HttpResult(200, JSON.writeValueAsString(out));
        }).when(peersB).callUrl(anyString(), anyString(), eq("POST"), eq("/team/cluster/join"), anyString(), isNull(), anyInt());

        Map<String, Object> joined = peersB.join(LiteClusterCodec.encode(inv));
        assertEquals("node-a", joined.get("nodeId"));
        assertEquals("https://172.25.59.1:13202", urlCalled.get());
        LiteClusterPeerService.Peer a = peersB.byNodeId("node-a");
        assertNotNull(a);
        assertEquals(aTokenForB, a.tokenOut(), "B 调 A 用的令牌");
        assertTrue(a.online());
        // A 调 B 时会带 B 在请求里给出的 tokenForPeer
        assertNotNull(peersB.authenticate(tokenForPeerSent.get()), "B 校验 A 回调用的令牌");
        assertFalse(tokenForPeerSent.get().equals(aTokenForB));
    }

    @Test
    void joinEnablesLocalClusterPortSoNodeInfoIsComplete() throws Exception {
        JdbcTemplate jdbcB = ClusterTestSupport.db();
        LiteClusterIdentity idB = new LiteClusterIdentity(jdbcB, "leiq-mac", "node-b-id-0002");
        LiteClusterServer srvB = mock(LiteClusterServer.class);
        when(srvB.isEnabled()).thenReturn(false);
        when(srvB.urls()).thenReturn(List.of());
        when(srvB.fingerprint()).thenReturn("");
        doAnswer(inv -> {
            when(srvB.isEnabled()).thenReturn(true);
            when(srvB.urls()).thenReturn(List.of("https://172.25.59.2:13202", "https://127.0.0.1:13202"));
            when(srvB.fingerprint()).thenReturn(ClusterTestSupport.fp('b'));
            return null;
        }).when(srvB).enable();
        LiteClusterPeerService peersB = spy(new LiteClusterPeerService(jdbcB, idB, srvB));

        String aTokenForB = "a-token-for-b-1234567890abcdef";
        LiteClusterCodec.NodeInvite inv = new LiteClusterCodec.NodeInvite("armPhone-cs", "node-a", "CODE2345",
                List.of("https://172.25.1.214:13202"), ClusterTestSupport.fp('a'));
        AtomicReference<String> nodeSent = new AtomicReference<>();
        doAnswer(invocation -> {
            JsonNode req = JSON.readTree((String) invocation.getArgument(4));
            nodeSent.set(req.path("node").toString());
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("code", 200);
            out.put("token", aTokenForB);
            out.put("permission", "operate");
            out.put("node", LiteClusterCodec.nodeJson(new LiteClusterCodec.NodeInfo("node-a", "armPhone-cs",
                    List.of("https://172.25.1.214:13202"), ClusterTestSupport.fp('a'))));
            return new LiteClusterPeerService.HttpResult(200, JSON.writeValueAsString(out));
        }).when(peersB).callUrl(anyString(), anyString(), eq("POST"), eq("/team/cluster/join"), anyString(), isNull(), anyInt());

        Map<String, Object> joined = peersB.join(LiteClusterCodec.encode(inv));
        assertEquals("node-a", joined.get("nodeId"));
        verify(srvB, atLeastOnce()).enable();
        JsonNode sent = JSON.readTree(nodeSent.get());
        assertTrue(sent.path("urls").isArray() && sent.path("urls").size() > 0, "加入请求必须携带本节点集群地址");
        assertEquals(ClusterTestSupport.fp('b'), sent.path("fingerprint").asText());
    }

    @Test
    void handleJoinPicksReachableAddressInsteadOfFirstAdvertisedOne() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterIdentity idA = new LiteClusterIdentity(jdbc, "node-a", "node-a-id-0001");
        LiteClusterServer srvA = ClusterTestSupport.server("https://172.25.1.214:13202", ClusterTestSupport.fp('a'));
        LiteClusterPeerService peersA = spy(new LiteClusterPeerService(jdbc, idA, srvA));
        LiteClusterPeerService.InviteView inv = peersA.createInvite(1L, 24L);

        LiteClusterCodec.NodeInfo joiner = new LiteClusterCodec.NodeInfo("node-b", "leiq-mac",
                List.of("https://172.19.0.1:13202", "https://172.25.9.51:13202", "https://127.0.0.1:13202"),
                ClusterTestSupport.fp('b'));
        doAnswer(invocation -> {
            String url = invocation.getArgument(0);
            if (url.contains("172.19.0.1")) return new LiteClusterPeerService.HttpResult(0, "ConnectException");
            if (url.contains("172.25.9.51")) return new LiteClusterPeerService.HttpResult(401, "{\"code\":401}");
            return new LiteClusterPeerService.HttpResult(0, "unreachable");
        }).when(peersA).callUrl(anyString(), anyString(), eq("GET"), eq("/team/cluster/heartbeat"), isNull(), isNull(), anyInt());

        peersA.handleJoin(inv.code(), joiner, LiteClusterCodec.randomToken());
        LiteClusterPeerService.Peer saved = peersA.byNodeId("node-b");
        assertNotNull(saved);
        assertEquals("https://172.25.9.51:13202", saved.baseUrl(), "跳过不可达的 Docker 网桥地址，保存实际可达的地址");
        assertEquals(List.of("https://172.25.9.51:13202", "https://172.19.0.1:13202", "https://127.0.0.1:13202"),
                saved.candidateUrls(), "全部候选地址落库（可达地址排最前），回环地址排最后");
    }

    @Test
    void pickReachableUrlWaitsForSlowFirstCandidateAndIgnoresLoopback() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterIdentity idA = new LiteClusterIdentity(jdbc, "node-a", "node-a-id-0001");
        LiteClusterServer srvA = ClusterTestSupport.server("https://172.25.1.214:13202", ClusterTestSupport.fp('a'));
        LiteClusterPeerService peersA = spy(new LiteClusterPeerService(jdbc, idA, srvA));
        doAnswer(invocation -> {
            String url = invocation.getArgument(0);
            if (url.contains("127.0.0.1")) return new LiteClusterPeerService.HttpResult(401, "{\"code\":401}");
            if (url.contains("172.25.9.51")) {
                Thread.sleep(1200);
                return new LiteClusterPeerService.HttpResult(401, "{\"code\":401}");
            }
            return new LiteClusterPeerService.HttpResult(0, "ConnectException");
        }).when(peersA).callUrl(anyString(), anyString(), eq("GET"), eq("/team/cluster/heartbeat"), isNull(), isNull(), anyInt());

        String picked = peersA.pickReachableUrl(
                List.of("https://172.19.0.1:13202", "https://172.20.0.1:13202", "https://172.25.9.51:13202", "https://127.0.0.1:13202"),
                ClusterTestSupport.fp('b'));
        assertEquals("https://172.25.9.51:13202", picked, "前两个地址失败/超时后仍能选中后面的可达地址");
        assertEquals(List.of("https://172.19.0.1:13202", "https://172.25.9.51:13202"),
                LiteClusterPeerService.preferNonLoopback(List.of("https://127.0.0.1:13202", "https://172.19.0.1:13202", "https://172.25.9.51:13202")),
                "有非回环地址时剔除 127.0.0.1");
    }

    @Test
    void switchToReachableFailsOverAndPersistsNewBaseUrl() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterIdentity id = new LiteClusterIdentity(jdbc, "node-b", "node-b-id-0002");
        LiteClusterServer srv = ClusterTestSupport.server("https://172.25.9.51:13202", ClusterTestSupport.fp('b'));
        LiteClusterPeerService peers = spy(new LiteClusterPeerService(jdbc, id, srv));
        long now = System.currentTimeMillis();
        jdbc.update("INSERT INTO lite_cluster_peer (node_id, name, base_url, base_urls, fingerprint, token_out, token_in_hash, permission, status, online, joined_at, updated_at) "
                        + "VALUES (?,?,?,?,?,?,?,?, 'active', 0, ?, ?)",
                "node-a", "armPhone-cs", "https://172.19.0.1:13202",
                "https://172.19.0.1:13202\nhttps://172.25.1.214:13202", ClusterTestSupport.fp('a'),
                "token-out-1234567890abcdef", ClusterTestSupport.fp('0'), "operate", now, now);
        doAnswer(invocation -> {
            String url = invocation.getArgument(0);
            if (url.contains("172.25.1.214")) return new LiteClusterPeerService.HttpResult(200, "{\"code\":200}");
            return new LiteClusterPeerService.HttpResult(0, "ConnectException");
        }).when(peers).callUrl(anyString(), anyString(), eq("GET"), eq("/team/cluster/heartbeat"), isNull(), anyString(), anyInt());

        LiteClusterPeerService.Peer before = peers.byNodeId("node-a");
        assertEquals("https://172.19.0.1:13202", before.baseUrl());
        LiteClusterPeerService.Peer switched = peers.switchToReachable(before);
        assertNotNull(switched);
        assertEquals("https://172.25.1.214:13202", switched.baseUrl());
        assertEquals("https://172.25.1.214:13202", peers.byNodeId("node-a").baseUrl(), "切换后的地址要落库");
        assertEquals(2, switched.candidateUrls().size());
    }

    @Test
    void manualJoinValidatesUrlFingerprintAndCode() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterIdentity id = new LiteClusterIdentity(jdbc, "node", "node-self-0001");
        LiteClusterPeerService peers = new LiteClusterPeerService(jdbc, id, null);
        assertThrows(IllegalArgumentException.class, () -> peers.joinManual("ftp://x", ClusterTestSupport.fp('a'), "CODE2345"));
        assertThrows(IllegalArgumentException.class, () -> peers.joinManual("https://1.2.3.4:13202", "bad-fp", "CODE2345"));
        assertThrows(IllegalArgumentException.class, () -> peers.joinManual("https://1.2.3.4:13202", ClusterTestSupport.fp('a'), " "));
    }
}
