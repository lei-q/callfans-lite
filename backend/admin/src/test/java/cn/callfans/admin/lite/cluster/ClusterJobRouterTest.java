package cn.callfans.admin.lite.cluster;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ClusterJobRouterTest {
    private static final ObjectMapper JSON = LiteClusterCodec.json();

    private static LiteClusterPeerService.Peer peer(String nodeId, String name, String url, char fp) {
        return new LiteClusterPeerService.Peer(1, nodeId, name, url, ClusterTestSupport.fp(fp), "tok-" + nodeId,
                "operate", "active", true, System.currentTimeMillis(), 5, null, null, System.currentTimeMillis());
    }

    private static LiteClusterIdentity identity(JdbcTemplate jdbc, LiteClusterPeerService peers) {
        LiteClusterIdentity id = new LiteClusterIdentity(jdbc, "leiq-mac", "node-d-0004");
        lenient().when(peers.identity()).thenReturn(id);
        return id;
    }

    @Test
    void forwardsRunToOwnerWithParentJobMappingAndAggregatesFollowUps() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterPeerService peers = mock(LiteClusterPeerService.class);
        LiteClusterRouteService routes = mock(LiteClusterRouteService.class);
        LiteClusterDeviceService devices = new LiteClusterDeviceService(jdbc, peers, identity(jdbc, peers));
        devices.setAdbForTest(ClusterTestSupport.adb(Set.of()));
        devices.upsertRef("node-a-0001", "USB-1", 7L, "Pixel 8", "usb", "ONLINE");

        LiteClusterPeerService.Peer peerA = peer("node-a-0001", "jingao-mac", "https://172.25.59.1:13202", 'a');
        when(peers.byNodeId("node-a-0001")).thenReturn(peerA);
        when(routes.resolveOwner("USB-1")).thenReturn(new LiteClusterRouteService.Resolution(false, "USB-1",
                peerA.nodeId(), peerA.name(), peerA.baseUrl(), peerA.fingerprint(), "usb", "Pixel 8", "ONLINE", "node-d-0004,node-a-0001", peerA));
        when(peers.callWithHeader(eq(peerA), eq("POST"), eq("/team/cluster/rpa/jobs/run"), anyString(), anyMap(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"success\":true,\"job_id\":\"owner-job-1\",\"msg\":\"\"}"));
        when(peers.call(eq(peerA), eq("GET"), contains("/team/cluster/rpa/jobs/tasks?job=owner-job-1"), isNull(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"results\":[{\"id\":\"owner-job-1-1\",\"job\":\"owner-job-1\",\"state\":\"Running\"}]}"));
        when(peers.call(eq(peerA), eq("POST"), eq("/team/cluster/rpa/jobs/state"), anyString(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"job_id\":\"owner-job-1\",\"state\":\"Running\",\"msg\":\"\"}"));
        when(peers.call(eq(peerA), eq("GET"), contains("/team/cluster/rpa/link?job_id=owner-job-1"), isNull(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"job_id\":\"owner-job-1\",\"state\":\"Successful\",\"data\":\"https://x\",\"msg\":\"https://x\"}"));
        when(peers.call(eq(peerA), eq("POST"), eq("/team/cluster/rpa/jobs/stop"), anyString(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"success\":true,\"job_id\":\"owner-job-1\",\"msg\":\"\"}"));
        when(peers.call(eq(peerA), eq("GET"), contains("/team/cluster/rpa/logs"), isNull(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"code\":200,\"log\":\"hi\",\"offset\":2,\"finished\":true,\"found\":true}"));

        ClusterJobRouter router = new ClusterJobRouter(jdbc, peers, routes, devices);
        Map<String, Object> body = Map.of(
                "job_name", "test-job",
                "process_id", "0123456789abcdef0123456789abcdef",
                "phones_run", List.of("USB-1"),
                "variables", List.of(Map.of("name", "accountId", "value", "1")));
        Map<String, Object> resp = router.tryRun(JSON.valueToTree(body));
        assertNotNull(resp);
        assertEquals(true, resp.get("success"));
        String parentId = String.valueOf(resp.get("job_id"));
        assertTrue(parentId.matches("[0-9a-f-]{36}"), "上游看到逻辑父 job_id（D 生成 UUID）");
        Map<String, Object> row = jdbc.queryForMap("SELECT job_id, parent_job_id, job_name, owner_node_id FROM lite_cluster_job WHERE parent_job_id=?", parentId);
        assertEquals("owner-job-1", row.get("job_id"));
        assertEquals("test-job", row.get("job_name"));
        assertEquals("node-a-0001", row.get("owner_node_id"));

        assertTrue(router.proxyTasks(parentId).contains("owner-job-1-1"));
        assertTrue(router.proxyState(parentId).contains("\"state\":\"Running\""));
        assertTrue(router.proxyLink(parentId).contains("https://x"));
        assertTrue(router.proxyStop(parentId).contains("\"success\":true"));
        assertTrue(router.proxyLog("owner-job-1-1", 0).contains("\"log\":\"hi\""));
    }

    @Test
    void splitsMultiNodeJobAndAggregatesStateStopAndTasks() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterPeerService peers = mock(LiteClusterPeerService.class);
        LiteClusterRouteService routes = mock(LiteClusterRouteService.class);
        LiteClusterDeviceService devices = new LiteClusterDeviceService(jdbc, peers, identity(jdbc, peers));
        devices.setAdbForTest(ClusterTestSupport.adb(Set.of()));
        devices.upsertRef("node-a-0001", "USB-1", 7L, "Pixel 8", "usb", "ONLINE");
        devices.upsertRef("node-b-0002", "USB-2", 8L, "Pixel 9", "usb", "ONLINE");
        LiteClusterPeerService.Peer peerA = peer("node-a-0001", "A", "https://a:13202", 'a');
        LiteClusterPeerService.Peer peerB = peer("node-b-0002", "B", "https://b:13202", 'b');
        when(peers.byNodeId("node-a-0001")).thenReturn(peerA);
        when(peers.byNodeId("node-b-0002")).thenReturn(peerB);
        when(routes.resolveOwner("USB-1")).thenReturn(new LiteClusterRouteService.Resolution(false, "USB-1",
                peerA.nodeId(), peerA.name(), peerA.baseUrl(), peerA.fingerprint(), "usb", "Pixel 8", "ONLINE", "node-a-0001", peerA));
        when(routes.resolveOwner("USB-2")).thenReturn(new LiteClusterRouteService.Resolution(false, "USB-2",
                peerB.nodeId(), peerB.name(), peerB.baseUrl(), peerB.fingerprint(), "usb", "Pixel 9", "ONLINE", "node-b-0002", peerB));
        when(peers.callWithHeader(eq(peerA), eq("POST"), eq("/team/cluster/rpa/jobs/run"), anyString(), anyMap(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"success\":true,\"job_id\":\"a-job\",\"msg\":\"\"}"));
        when(peers.callWithHeader(eq(peerB), eq("POST"), eq("/team/cluster/rpa/jobs/run"), anyString(), anyMap(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"success\":true,\"job_id\":\"b-job\",\"msg\":\"\"}"));
        when(peers.call(eq(peerA), eq("GET"), contains("/jobs/tasks?job=a-job"), isNull(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"results\":[{\"id\":\"a-job-1\",\"state\":\"Running\"}]}"));
        when(peers.call(eq(peerB), eq("GET"), contains("/jobs/tasks?job=b-job"), isNull(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"results\":[{\"id\":\"b-job-1\",\"state\":\"Failed\"}]}"));
        when(peers.call(eq(peerA), eq("POST"), eq("/team/cluster/rpa/jobs/state"), eq("{\"job_id\":\"a-job\"}"), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"state\":\"Running\",\"msg\":\"\"}"));
        when(peers.call(eq(peerB), eq("POST"), eq("/team/cluster/rpa/jobs/state"), eq("{\"job_id\":\"b-job\"}"), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"state\":\"Failed\",\"msg\":\"脚本失败\"}"));
        when(peers.call(eq(peerA), eq("POST"), eq("/team/cluster/rpa/jobs/stop"), anyString(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"success\":true}"));
        when(peers.call(eq(peerB), eq("POST"), eq("/team/cluster/rpa/jobs/stop"), anyString(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"success\":true}"));
        when(peers.call(eq(peerA), eq("GET"), contains("/rpa/link?job_id=a-job"), isNull(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"data\":\"\"}"));
        when(peers.call(eq(peerB), eq("GET"), contains("/rpa/link?job_id=b-job"), isNull(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"data\":\"https://post/1\"}"));

        ClusterJobRouter router = new ClusterJobRouter(jdbc, peers, routes, devices);
        Map<String, Object> resp = router.tryRun(JSON.valueToTree(Map.of(
                "job_name", "multi-job", "process_id", "pid", "phones_run", List.of("USB-1", "USB-2"))));
        assertEquals(true, resp.get("success"));
        String parent = String.valueOf(resp.get("job_id"));
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT job_id, owner_node_id FROM lite_cluster_job WHERE parent_job_id=? ORDER BY job_id", parent);
        assertEquals(2, rows.size());
        String tasks = router.proxyTasks(parent);
        assertTrue(tasks.contains("a-job-1") && tasks.contains("b-job-1"));
        String state = router.proxyState(parent);
        assertTrue(state.contains("\"state\":\"Running\""), "任一 Running 时整体 Running：" + state);
        assertTrue(state.contains("脚本失败"));
        String link = router.proxyLink(parent);
        assertTrue(link.contains("https://post/1"));
        assertTrue(router.proxyStop(parent).contains("\"success\":true"));
        verify(peers, times(1)).call(eq(peerA), eq("POST"), eq("/team/cluster/rpa/jobs/stop"), anyString(), anyInt());
        verify(peers, times(1)).call(eq(peerB), eq("POST"), eq("/team/cluster/rpa/jobs/stop"), anyString(), anyInt());
    }

    @Test
    void atomicFailureRollsBackStartedSubJobsAndKeepsMapping() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterPeerService peers = mock(LiteClusterPeerService.class);
        LiteClusterRouteService routes = mock(LiteClusterRouteService.class);
        LiteClusterDeviceService devices = new LiteClusterDeviceService(jdbc, peers, identity(jdbc, peers));
        devices.setAdbForTest(ClusterTestSupport.adb(Set.of()));
        devices.upsertRef("node-a-0001", "USB-1", 7L, "Pixel 8", "usb", "ONLINE");
        devices.upsertRef("node-b-0002", "USB-2", 8L, "Pixel 9", "usb", "ONLINE");
        LiteClusterPeerService.Peer peerA = peer("node-a-0001", "A", "https://a:13202", 'a');
        LiteClusterPeerService.Peer peerB = peer("node-b-0002", "B", "https://b:13202", 'b');
        when(peers.byNodeId("node-a-0001")).thenReturn(peerA);
        when(peers.byNodeId("node-b-0002")).thenReturn(peerB);
        when(routes.resolveOwner("USB-1")).thenReturn(new LiteClusterRouteService.Resolution(false, "USB-1",
                peerA.nodeId(), peerA.name(), peerA.baseUrl(), peerA.fingerprint(), "usb", "Pixel 8", "ONLINE", "node-a-0001", peerA));
        when(routes.resolveOwner("USB-2")).thenReturn(new LiteClusterRouteService.Resolution(false, "USB-2",
                peerB.nodeId(), peerB.name(), peerB.baseUrl(), peerB.fingerprint(), "usb", "Pixel 9", "ONLINE", "node-b-0002", peerB));
        when(peers.callWithHeader(eq(peerA), eq("POST"), eq("/team/cluster/rpa/jobs/run"), anyString(), anyMap(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"success\":true,\"job_id\":\"a-job\",\"msg\":\"\"}"));
        when(peers.callWithHeader(eq(peerB), eq("POST"), eq("/team/cluster/rpa/jobs/run"), anyString(), anyMap(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"success\":false,\"msg\":\"B 节点拒绝\"}"));
        when(peers.call(eq(peerA), eq("POST"), eq("/team/cluster/rpa/jobs/stop"), anyString(), anyInt()))
                .thenReturn(new LiteClusterPeerService.HttpResult(200, "{\"success\":true}"));

        ClusterJobRouter router = new ClusterJobRouter(jdbc, peers, routes, devices);
        Map<String, Object> resp = router.tryRun(JSON.valueToTree(Map.of(
                "job_name", "atomic-job", "process_id", "pid", "phones_run", List.of("USB-1", "USB-2"))));
        assertEquals(false, resp.get("success"));
        assertTrue(String.valueOf(resp.get("msg")).contains("回滚"));
        verify(peers, times(1)).call(eq(peerA), eq("POST"), eq("/team/cluster/rpa/jobs/stop"), contains("a-job"), anyInt());
        Integer rows = jdbc.queryForObject("SELECT COUNT(*) FROM lite_cluster_job WHERE job_id='a-job'", Integer.class);
        assertEquals(1, rows, "已启动子 job 的映射保留供查询");
        Integer bRows = jdbc.queryForObject("SELECT COUNT(*) FROM lite_cluster_job WHERE job_id='b-job'", Integer.class);
        assertEquals(0, bRows);
    }

    @Test
    void ignoresNonRemotePhonesAndAggregatesDirectly() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterPeerService peers = mock(LiteClusterPeerService.class);
        LiteClusterRouteService routes = mock(LiteClusterRouteService.class);
        LiteClusterIdentity id = identity(jdbc, peers);
        LiteClusterDeviceService devices = new LiteClusterDeviceService(jdbc, peers, id);
        devices.setAdbForTest(ClusterTestSupport.adb(Set.of()));
        when(routes.resolveOwner("UNKNOWN-KEY-XYZ")).thenReturn(null);
        ClusterJobRouter router = new ClusterJobRouter(jdbc, peers, routes, devices);
        assertNull(router.tryRun(JSON.valueToTree(Map.of("job_name", "j", "phones_run", List.of("UNKNOWN-KEY-XYZ")))));
        assertEquals("Failed", ClusterJobRouter.aggregateState(List.of()));
        assertEquals("Waiting", ClusterJobRouter.aggregateState(List.of("Successful", "Waiting")));
        assertEquals("Failed", ClusterJobRouter.aggregateState(List.of("Successful", "Timeout", "Failed")));
        assertEquals("Timeout", ClusterJobRouter.aggregateState(List.of("Canceled", "Timeout")));
        assertEquals("Successful", ClusterJobRouter.aggregateState(List.of("Successful", "Successful")));
    }

    @Test
    void sharedArmTaskAddressIsRewrittenToRefKeyAndCarriesParentCallbackId() throws Exception {
        JdbcTemplate jdbc = ClusterTestSupport.db();
        LiteClusterPeerService peers = mock(LiteClusterPeerService.class);
        LiteClusterRouteService routes = mock(LiteClusterRouteService.class);
        LiteClusterDeviceService devices = new LiteClusterDeviceService(jdbc, peers, identity(jdbc, peers));
        devices.setAdbForTest(ClusterTestSupport.adb(Set.of()));
        long armId = 2077602031437783043L;
        String armKey = "arm-node-a-0-" + armId;
        devices.upsertRef("node-a-0001", armKey, armId, "aibox-59", "arm", "ONLINE",
                "172.25.59.4", 5555, "AIBOX", "AIBOX", "12");
        LiteClusterPeerService.Peer peerA = peer("node-a-0001", "jingao-mac", "https://172.25.59.1:13202", 'a');
        when(peers.byNodeId("node-a-0001")).thenReturn(peerA);
        when(routes.resolveOwner(armKey)).thenReturn(new LiteClusterRouteService.Resolution(false, armKey,
                peerA.nodeId(), peerA.name(), peerA.baseUrl(), peerA.fingerprint(), "arm", "aibox-59", "ONLINE", "node-d-0004,node-a-0001", peerA));
        java.util.concurrent.atomic.AtomicReference<String> captured = new java.util.concurrent.atomic.AtomicReference<>();
        when(peers.callWithHeader(eq(peerA), eq("POST"), eq("/team/cluster/rpa/jobs/run"), anyString(), anyMap(), anyInt()))
                .thenAnswer(inv -> {
                    captured.set(inv.getArgument(3));
                    return new LiteClusterPeerService.HttpResult(200, "{\"success\":true,\"job_id\":\"owner-arm-job\",\"msg\":\"\"}");
                });

        ClusterJobRouter router = new ClusterJobRouter(jdbc, peers, routes, devices);
        // 任务调度给共享 ARM 设备传的是 deviceIp:5555
        Map<String, Object> resp = router.tryRun(JSON.valueToTree(Map.of(
                "job_name", "shared-arm-job", "process_id", "pid", "phones_run", List.of("172.25.59.4:5555"))));
        assertNotNull(resp);
        assertEquals(true, resp.get("success"), String.valueOf(resp));
        String sent = captured.get();
        assertNotNull(sent);
        com.fasterxml.jackson.databind.JsonNode req = JSON.readTree(sent);
        assertEquals(armKey, req.path("phones_run").get(0).asText(), "ip:5555 要换成共享引用 arm-key，归属节点才能校验共享并翻译执行地址");
        assertEquals(String.valueOf(resp.get("job_id")), req.path("clusterParentJobId").asText());
    }
}
