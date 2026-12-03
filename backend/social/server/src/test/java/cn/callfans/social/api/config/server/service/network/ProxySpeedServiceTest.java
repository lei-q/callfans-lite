package cn.callfans.social.api.config.server.service.network;

import cn.callfans.social.api.config.server.forest.ProxyClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ProxySpeedService} 单测。
 * <p>覆盖三类用例:
 * <ol>
 *   <li>{@link ProxySpeedService#getSpeed(String, int)} 缓存语义:miss 返 "测速中",命中返缓存值;
 *       参数校验(空 ip / port<=0) 返空串;</li>
 *   <li>{@link ProxySpeedService#warmupBatch} 批量预热:给定一组 (ip, port) 触发测速并返 map,
 *       空输入/空端点不抛;</li>
 *   <li>实际测速路径(走 {@link MockProxyClient}):成功返耗时字符串,失败 / 超时 / 空响应
 *       返 "timeout"。Mock 不依赖真实网络。</li>
 * </ol>
 * <p>通过 {@link ReflectionTestUtils} 注入 {@link MockProxyClient} 替代真实 Forest 客户端,
 * 测速耗时通过 mock 控制,稳定可重现。
 *
 * @author lja
 * @since 2026-09-07
 */
class ProxySpeedServiceTest {

    private MockProxyClient mockClient;
    private ProxySpeedService service;

    @BeforeEach
    void setUp() {
        mockClient = new MockProxyClient();
        service = new ProxySpeedService(mockClient);
        service.init();
    }

    @AfterEach
    void tearDown() {
        service.clearForTest();
    }

    // ---------------------------------------------------------------
    // 1) 参数校验
    // ---------------------------------------------------------------

    @Test
    @DisplayName("getSpeed:null / 空 IP 或 port<=0 返空串,不抛异常,不触发测速")
    void getSpeedInvalidArgs() {
        assertAll(
                () -> assertEquals("", service.getSpeed(null, 55685, null, null)),
                () -> assertEquals("", service.getSpeed("", 55685, null, null)),
                () -> assertEquals("", service.getSpeed("   ", 55685, null, null)),
                () -> assertEquals("", service.getSpeed("36.138.254.214", 0, null, null)),
                () -> assertEquals("", service.getSpeed("36.138.254.214", -1, null, null))
        );
        // 不应触发任何 mock 调用
        assertEquals(0, mockClient.getCallCount());
    }

    // ---------------------------------------------------------------
    // 2) miss → 测速中 → 命中
    // ---------------------------------------------------------------

    @Test
    @DisplayName("getSpeed:首次 miss 返 '测速中',后台异步触发 ProxyClient.testProxy")
    void getSpeedMissTriggersAsync() throws Exception {
        mockClient.queueResponse("36.138.254.214", 55685, Map.of("ip", "1.2.3.4"));
        assertEquals("测速中", service.getSpeed("36.138.254.214", 55685, null, null));
        // 等异步线程跑完(线程池 daemon)
        waitForAsync(() -> mockClient.getCallCount() > 0, 3_000);
        assertTrue(mockClient.getCallCount() >= 1, "mock 至少被调一次");
        // 缓存应有 'Xms'
        assertNotNull(service.snapshotForTest());
        assertTrue(service.snapshotForTest().stream().anyMatch(k -> k.contains("36.138.254.214:55685")));
    }

    @Test
    @DisplayName("getSpeed:命中缓存后直接返 'Xms',不再调 ProxyClient")
    void getSpeedHitCache() throws Exception {
        // 预热
        mockClient.queueResponse("8.8.8.8", 1080, Map.of("ip", "5.6.7.8"));
        assertEquals("测速中", service.getSpeed("8.8.8.8", 1080, null, null));
        waitForAsync(() -> !service.snapshotForTest().isEmpty(), 3_000);
        int callsAfterFirst = mockClient.getCallCount();

        // 第二次访问:直接命中缓存,不再调 mock
        String second = service.getSpeed("8.8.8.8", 1080, null, null);
        assertTrue(second.endsWith("ms"), "命中缓存返耗时,实际: " + second);
        assertEquals(callsAfterFirst, mockClient.getCallCount(), "命中缓存不应再调 mock");
    }

    // ---------------------------------------------------------------
    // 3) ProxyClient 失败 / 超时 / 空响应
    // ---------------------------------------------------------------

    @Test
    @DisplayName("测速路径:ProxyClient 抛异常 → 缓存 'timeout'")
    void measureFailure() throws Exception {
        mockClient.queueException("10.0.0.1", 1080, new RuntimeException("connect refused"));
        assertEquals("测速中", service.getSpeed("10.0.0.1", 1080, null, null));
        waitForAsync(() -> service.snapshotForTest().contains("10.0.0.1:1080"), 3_000);
        assertEquals("timeout", service.getSpeed("10.0.0.1", 1080, null, null));
    }

    @Test
    @DisplayName("测速路径:ProxyClient 返空 map → 缓存 'timeout'")
    void measureEmptyResponse() throws Exception {
        mockClient.queueResponse("10.0.0.2", 1080, new HashMap<>());
        assertEquals("测速中", service.getSpeed("10.0.0.2", 1080, null, null));
        waitForAsync(() -> service.snapshotForTest().contains("10.0.0.2:1080"), 3_000);
        assertEquals("timeout", service.getSpeed("10.0.0.2", 1080, null, null));
    }

    @Test
    @DisplayName("测速路径:响应里无 'ip' → 缓存 'timeout'")
    void measureResponseNoIp() throws Exception {
        mockClient.queueResponse("10.0.0.3", 1080, Map.of("city", "beijing"));
        assertEquals("测速中", service.getSpeed("10.0.0.3", 1080, null, null));
        waitForAsync(() -> service.snapshotForTest().contains("10.0.0.3:1080"), 3_000);
        assertEquals("timeout", service.getSpeed("10.0.0.3", 1080, null, null));
    }

    @Test
    @DisplayName("测速路径:成功 → 缓存 'Xms'(具体数字取决于本机耗时,只要 endsWith('ms'))")
    void measureSuccess() throws Exception {
        mockClient.queueResponse("36.138.254.214", 55685, Map.of("ip", "36.138.254.214"));
        service.getSpeed("36.138.254.214", 55685, null, null);
        waitForAsync(() -> service.snapshotForTest().contains("36.138.254.214:55685"), 3_000);
        String cached = service.getSpeed("36.138.254.214", 55685, null, null);
        assertTrue(cached.endsWith("ms"), "成功路径返耗时,实际: " + cached);
        // sanity: 应有数字部分
        assertTrue(cached.matches("\\d+ms"), "形如 '95ms',实际: " + cached);
    }

    // ---------------------------------------------------------------
    // 4) warmupBatch
    // ---------------------------------------------------------------

    @Test
    @DisplayName("warmupBatch:空集合 / null 返空 map,不抛")
    void warmupBatchEmpty() {
        assertEquals(0, service.warmupBatch(null).size());
        assertEquals(0, service.warmupBatch(List.of()).size());
    }

    @Test
    @DisplayName("warmupBatch:跳过 null / 空 IP / port<=0,只装有效端点")
    void warmupBatchFiltersInvalid() {
        mockClient.queueResponse("1.1.1.1", 1080, Map.of("ip", "1.1.1.1"));

        List<ProxySpeedService.Endpoint> eps = List.of(
                new ProxySpeedService.Endpoint(null, 1080),
                new ProxySpeedService.Endpoint("", 1080),
                new ProxySpeedService.Endpoint("   ", 1080),
                new ProxySpeedService.Endpoint("1.1.1.1", 0),
                new ProxySpeedService.Endpoint("1.1.1.1", -1),
                new ProxySpeedService.Endpoint("1.1.1.1", 1080)
        );
        Map<String, String> r = service.warmupBatch(eps);
        assertEquals(1, r.size(), "只装 (1.1.1.1, 1080) 一个端点");
        assertEquals("测速中", r.get("1.1.1.1:1080"));
    }

    @Test
    @DisplayName("warmupBatch:已缓存端点不返 '测速中',返真实缓存值")
    void warmupBatchHitsCache() {
        // 先写死缓存
        com.github.benmanes.caffeine.cache.Cache<String, String> cache =
                (com.github.benmanes.caffeine.cache.Cache<String, String>)
                        ReflectionTestUtils.getField(service, "speedCache");
        cache.put("5.5.5.5:7777", "17ms");

        Map<String, String> r = service.warmupBatch(List.of(
                new ProxySpeedService.Endpoint("5.5.5.5", 7777)
        ));
        assertEquals("17ms", r.get("5.5.5.5:7777"));
    }

    // ---------------------------------------------------------------
    // 5) in-flight 去重:同一 (ip, port) 并发触发只跑一次测速
    // ---------------------------------------------------------------

    @Test
    @DisplayName("in-flight:同一 (ip, port) 并发触发 N 次只跑一次测速")
    void inFlightDedup() throws Exception {
        mockClient.queueResponse("9.9.9.9", 1234, Map.of("ip", "9.9.9.9"), /* slowMs */ 200);

        for (int i = 0; i < 5; i++) {
            service.getSpeed("9.9.9.9", 1234, null, null);
        }
        waitForAsync(() -> service.snapshotForTest().contains("9.9.9.9:1234"), 3_000);
        // mock 只被调一次
        assertEquals(1, mockClient.getCallCount("9.9.9.9", 1234),
                "in-flight 应去重,实际 mock 调用次数: " + mockClient.getCallCount("9.9.9.9", 1234));
    }

    // ---------------------------------------------------------------
    // 6) clearForTest:清空后再次访问 → 重新 miss
    // ---------------------------------------------------------------

    @Test
    @DisplayName("clearForTest:清缓存 + in-flight,后续访问重新 miss")
    void clearForTestSmoke() {
        service.getSpeed("7.7.7.7", 7777, null, null);
        service.clearForTest();
        assertEquals("测速中", service.getSpeed("7.7.7.7", 7777, null, null));
    }

    // ---------------------------------------------------------------
    // 7) 端到端三参数测速:设备 IP + 代理 IP + 端口
    //    用 MockProxyClient 模拟 socks5 走通,验证三个参数都正确传到 ProxyClient,
    //    真实设备/代理环境下可直接传入实际 IP 测真实速率。
    // ---------------------------------------------------------------

    @Test
    @DisplayName("三参数测速(设备IP+代理IP+端口):成功 → 返耗时 ms,>=0")
    void measureEndpointSuccess() {
        // 模拟 172.25.11.9 设备 → socks5://36.138.254.214:55685 → ipinfo.io/json
        mockClient.queueResponse("36.138.254.214", 55685, Map.of("ip", "36.138.254.214"));
        long ms = service.measureEndpoint("172.25.11.9", "36.138.254.214", 55685, null, null);
        assertTrue(ms >= 0, "成功路径应返耗时 ms (>=0),实际: " + ms);
        // 验证 mock 真的被调,且参数正确
        assertEquals(1, mockClient.getCallCount("36.138.254.214", 55685));
        assertEquals(1, mockClient.getCallCount(), "只该调一次 ProxyClient");
    }

    @Test
    @DisplayName("三参数测速:失败(连接拒) → 返 -1")
    void measureEndpointFailure() {
        mockClient.queueException("10.0.0.99", 8888, new RuntimeException("Connection refused"));
        long ms = service.measureEndpoint("172.25.11.9", "10.0.0.99", 8888, null, null);
        assertEquals(-1, ms, "失败应返 -1");
    }

    @Test
    @DisplayName("三参数测速:空响应 → 返 -1")
    void measureEndpointEmptyResponse() {
        mockClient.queueResponse("8.8.8.8", 1080, new HashMap<>());
        long ms = service.measureEndpoint("172.25.11.9", "8.8.8.8", 1080, null, null);
        assertEquals(-1, ms);
    }

    @Test
    @DisplayName("三参数测速:响应无 ip 字段 → 返 -1")
    void measureEndpointNoIp() {
        mockClient.queueResponse("8.8.4.4", 1080, Map.of("city", "Beijing"));
        long ms = service.measureEndpoint("172.25.11.9", "8.8.4.4", 1080, null, null);
        assertEquals(-1, ms);
    }

    @Test
    @DisplayName("三参数测速:无效参数(null/空 IP 或 port<=0) → 返 -1,不调 ProxyClient")
    void measureEndpointInvalidArgs() {
        assertEquals(-1, service.measureEndpoint("172.25.11.9", null, 55685, null, null));
        assertEquals(-1, service.measureEndpoint("172.25.11.9", "", 55685, null, null));
        assertEquals(-1, service.measureEndpoint("172.25.11.9", "   ", 55685, null, null));
        assertEquals(-1, service.measureEndpoint("172.25.11.9", "36.138.254.214", 0, null, null));
        assertEquals(-1, service.measureEndpoint("172.25.11.9", "36.138.254.214", -1, null, null));
        assertEquals(0, mockClient.getCallCount(), "无效参数不该触发测速");
    }

    @Test
    @DisplayName("三参数测速:模拟慢速代理(200ms) → ms 至少 200")
    void measureEndpointSlow() {
        mockClient.queueResponse("1.0.0.1", 1080, Map.of("ip", "1.0.0.1"), /* slowMs */ 200);
        long ms = service.measureEndpoint("172.25.11.9", "1.0.0.1", 1080, null, null);
        assertTrue(ms >= 200, "慢代理耗时应 >= 200ms,实际: " + ms);
    }

    @Test
    @DisplayName("三参数测速:不带缓存,每次都重新测(mock 调用次数 == 调用次数)")
    void measureEndpointNoCache() {
        mockClient.queueResponse("3.3.3.3", 1080, Map.of("ip", "3.3.3.3"));

        service.measureEndpoint("172.25.11.9", "3.3.3.3", 1080, null, null);
        service.measureEndpoint("172.25.11.9", "3.3.3.3", 1080, null, null);
        service.measureEndpoint("172.25.11.9", "3.3.3.3", 1080, null, null);
        assertEquals(3, mockClient.getCallCount("3.3.3.3", 1080), "measureEndpoint 不该走缓存,每次都该调 ProxyClient");
    }

    @Test
    @DisplayName("带认证场景:user/pass 非空 → 走 testProxyWithAuth,成功返耗时 ms")
    void measureEndpointWithAuth() {
        mockClient.queueResponse("36.138.254.214", 55685, Map.of("ip", "1.2.3.4"));
        long ms = service.measureEndpoint("172.25.11.9", "36.138.254.214", 55685,
                "FR0PlOER", "1d3912549c422c05fc52a19db7579949");
        assertTrue(ms >= 0, "带认证成功路径应返耗时 ms,实际: " + ms);
        assertEquals(1, mockClient.getCallCount("36.138.254.214", 55685));
    }

    @Test
    @DisplayName("带认证场景:user/pass 其中一个为空 → 走无认证路径(testProxy)")
    void measureEndpointPartialAuthFallsBackToNoAuth() {
        mockClient.queueResponse("4.4.4.4", 1080, Map.of("ip", "4.4.4.4"));
        // user 不为空但 pass 为空 —— 应当判 hasAuth=false
        service.measureEndpoint("172.25.11.9", "4.4.4.4", 1080, "userOnly", "");
        assertEquals(1, mockClient.getCallCount("4.4.4.4", 1080));
        // 不抛即视为走通路径
    }

    @Test
    @DisplayName("缓存路径:getSpeed 带认证 → 异步也走 testProxyWithAuth,缓存命中后返真实耗时")
    void getSpeedWithAuthTriggersAuthPath() throws Exception {
        mockClient.queueResponse("36.138.254.214", 55685, Map.of("ip", "36.138.254.214"));
        service.getSpeed("36.138.254.214", 55685, "FR0PlOER", "secret");
        waitForAsync(() -> service.snapshotForTest().contains("36.138.254.214:55685"), 3_000);
        String cached = service.getSpeed("36.138.254.214", 55685, "FR0PlOER", "secret");
        assertTrue(cached.endsWith("ms"), "缓存命中应返耗时,实际: " + cached);
        // mock 真的被调了一次
        assertEquals(1, mockClient.getCallCount("36.138.254.214", 55685));
    }

    // ---------------------------------------------------------------
    // helper
    // ---------------------------------------------------------------

    /** 等异步任务结束(线程池 daemon,不会自然停) */
    private static void waitForAsync(java.util.function.BooleanSupplier cond, long timeoutMs)
            throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (cond.getAsBoolean()) return;
            Thread.sleep(20);
        }
    }

    /**
     * 测试用 ProxyClient mock,支持按 (host, port) 排队响应 / 异常;
     * 调用计数按 (host, port) 维度统计,方便验证 in-flight 去重。
     */
    static class MockProxyClient implements ProxyClient {
        private final Map<String, Map<String, Object>> responseMap = new LinkedHashMap<>();
        private final Map<String, RuntimeException> exceptionMap = new LinkedHashMap<>();
        private final Map<String, AtomicInteger> callCounts = new HashMap<>();
        private final Map<String, Integer> delays = new HashMap<>();

        void queueResponse(String host, int port, Map<String, Object> resp) {
            queueResponse(host, port, resp, 0);
        }

        void queueResponse(String host, int port, Map<String, Object> resp, int delayMs) {
            responseMap.put(key(host, port), resp);
            if (delayMs > 0) delays.put(key(host, port), delayMs);
        }

        void queueException(String host, int port, RuntimeException ex) {
            exceptionMap.put(key(host, port), ex);
        }

        @Override
        public Map<String, Object> testProxy(String proxyHost, int proxyPort, String url) {
            return invoke(proxyHost, proxyPort);
        }

        @Override
        public Map<String, Object> testProxyWithAuth(String proxyHost, int proxyPort,
                                                      String username, String password, String url) {
            return invoke(proxyHost, proxyPort);
        }

        private Map<String, Object> invoke(String proxyHost, int proxyPort) {
            callCounts.computeIfAbsent(key(proxyHost, proxyPort), k -> new AtomicInteger()).incrementAndGet();
            Integer d = delays.get(key(proxyHost, proxyPort));
            if (d != null && d > 0) {
                try { Thread.sleep(d); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
            RuntimeException ex = exceptionMap.remove(key(proxyHost, proxyPort));
            if (ex != null) throw ex;
            return responseMap.getOrDefault(key(proxyHost, proxyPort), new HashMap<>());
        }

        int getCallCount() {
            return callCounts.values().stream().mapToInt(AtomicInteger::get).sum();
        }

        int getCallCount(String host, int port) {
            AtomicInteger c = callCounts.get(key(host, port));
            return c == null ? 0 : c.get();
        }

        private static String key(String host, int port) {
            return host + ":" + port;
        }
    }
}