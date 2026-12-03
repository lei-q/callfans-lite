package cn.callfans.social.api.config.server.service.network;

import cn.callfans.social.api.config.server.forest.ProxyClient;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ApplicationEventPublisherAware;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 代理速率测量服务(矩阵总览 / 设备详情设备卡底部代理速率)。
 * <p>数据来源:复用 [NetworkServiceImpl.testNetwork] 同款链路 —— 通过 SOCKS5 / HTTP 代理
 * 访问 {@code http://ipinfo.io/json},用请求耗时作为速率。
 * <p>为什么不直接 ping IP:
 * <ul>
 *   <li>机房防火墙可能禁 ICMP,ping 全 timeout;</li>
 *   <li>socks5 代理有自己的链路延迟,ICMP 通但代理连不通是常见情况;</li>
 *   <li>Forest {@link ProxyClient} 已封装 socks5,直接复用。</li>
 * </ul>
 * <p>缓存:
 * <ul>
 *   <li>key = {@code ip:port};value = 速率字符串("95ms" / "timeout" / "测速中")</li>
 *   <li>TTL 60s —— 矩阵 1Hz 轮询,5s DB 缓存已足够,这里 60s 防止代理测速打爆</li>
 * </ul>
 * <p>异步:接口同步只读缓存;miss 时返 "测速中" + 后台异步触发,接口不阻塞。
 * <p>线程池大小 8,任务超载则 in-flight set 丢弃(同一 ip 同时只跑一个)。
 *
 * @author lja
 * @since 2026-09-07
 */
@Slf4j
@Service
public class ProxySpeedService implements ApplicationEventPublisherAware {

    /** 测试目标 URL(ipinfo.io/json 返回 {ip, city, region, country});与 NetworkServiceImpl 一致 */
    public static final String PROXY_TEST_URL = "http://ipinfo.io/json";

    /** 缓存 ip:port → "95ms" / "timeout"(只缓存真值,不缓存"测速中"占位) */
    private Cache<String, String> speedCache;

    /** 正在测的 ip:port,避免并发重复触发(inFlight 命中 → 直接返"测速中") */
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

    /** 异步测速线程池 */
    private ExecutorService executor;

    private final ProxyClient proxyClient;

    /** 事件发布器(Spring 自动注入) */
    private ApplicationEventPublisher eventPublisher;

    /** Spring 注入构造(唯一构造器,无 fallback,保证 proxyClient 不为 null) */
    public ProxySpeedService(ProxyClient proxyClient) {
        this.proxyClient = proxyClient;
    }

    @Override
    public void setApplicationEventPublisher(ApplicationEventPublisher applicationEventPublisher) {
        this.eventPublisher = applicationEventPublisher;
    }

    @PostConstruct
    void init() {
        log.info("ProxySpeedService init: proxyClient={} eventPublisher={}",
                proxyClient == null ? "NULL" : proxyClient.getClass().getName(),
                eventPublisher == null ? "NULL" : eventPublisher.getClass().getName());
        speedCache = Caffeine.newBuilder()
                .expireAfterWrite(60, TimeUnit.SECONDS)
                .maximumSize(2000)
                .build();
        executor = Executors.newFixedThreadPool(8, r -> {
            Thread t = new Thread(r, "proxy-speed-ping");
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * 从缓存读取速率字符串。
     *
     * @param ip       代理入口 IP(对应 {@code MobileNetwork.proxyLinkIp})
     * @param port     代理端口(对应 {@code MobileNetwork.proxyLinkPort})
     * @param username 代理用户名(socks5 auth;为空则走无认证路径)
     * @param password 代理密码
     * @return "95ms" / "timeout" / "测速中" 之一;ip/port 任一为空返空串
     * <p>逻辑顺序:
     * <ol>
     *   <li>缓存命中("Xms" / "timeout")→ 直接返真值</li>
     *   <li>inFlight 含此 key(后台在测)→ 返"测速中",不再触发</li>
     *   <li>既未命中又不在测 → 入 inFlight + 触发异步测速 + 返"测速中"</li>
     * </ol>
     * <p>不在缓存里写"测速中"占位(否则后台真值无法在 60s TTL 内覆盖,且第一次 miss 后
     * 1Hz 轮询会反复返"测速中"占位)。
     */
    public String getSpeed(String ip, int port, String username, String password) {
        if (ip == null || ip.isBlank() || port <= 0) return "";
        String key = cacheKey(ip, port);
        String cached = speedCache.getIfPresent(key);
        if (cached != null) return cached;
        // 缓存 miss:看是不是已经在测
        if (inFlight.contains(key)) return "测速中";
        // 第一次 miss → 触发测速
        refreshAsync(ip, port, username, password);
        return "测速中";
    }

    /**
     * 异步触发一次测速,不阻塞接口。
     * <p>同一 (ip, port) 同时只跑一个,由 {@link #inFlight} 去重(inFlight 在后台
     * 测速结束时移除)。
     * <p>不在缓存里写"测速中"占位 —— 让 Caffeine 只存真值("Xms"/"timeout"),
     * 1Hz 轮询期间反复调用 getSpeed 不会重复触发测速。
     */
    public void refreshAsync(String ip, int port, String username, String password) {
        if (ip == null || ip.isBlank() || port <= 0) return;
        String key = cacheKey(ip, port);
        if (!inFlight.add(key)) return;
        CompletableFuture.runAsync(() -> doMeasure(ip, port, username, password), executor);
    }

    /**
     * 批量预热:对一组 (ip, port) 触发测速,缓存命中前返 "测速中"。
     * <p>无认证场景(忽略 user/pass)。
     */
    public Map<String, String> warmupBatch(List<Endpoint> endpoints) {
        Map<String, String> out = new HashMap<>();
        if (endpoints == null || endpoints.isEmpty()) return out;
        for (Endpoint e : endpoints) {
            if (e == null || e.ip() == null || e.ip().isBlank() || e.port() <= 0) continue;
            String key = cacheKey(e.ip(), e.port());
            String cached = speedCache.getIfPresent(key);
            if (cached == null) {
                refreshAsync(e.ip(), e.port(), null, null);
                cached = "测速中";
            }
            out.put(key, cached);
        }
        return out;
    }

    /**
     * 实际测速:走 {@link ProxyClient} 访问 ipinfo.io/json,记 ms 数。
     * <p>失败 / 超时 / 返回空 map → "timeout"。
     * <p>带认证场景走 {@link ProxyClient#testProxyWithAuth};无认证走 {@link ProxyClient#testProxy}。
     * <p>测速完成后发 {@link ProxySpeedMeasuredEvent},由 {@code MatrixQueryServiceImpl}
     * 监听,反查设备列表后通过 WebSocket 推给前端。
     */
    private void doMeasure(String ip, int port, String username, String password) {
        String key = cacheKey(ip, port);
        long elapsedMs = measureAndReturnMs(ip, port, username, password);
        String speed;
        if (elapsedMs >= 0) {
            speed = elapsedMs + "ms";
            speedCache.put(key, speed);
        } else {
            speed = "timeout";
            speedCache.put(key, speed);
        }
        // 发布测速完成事件(WebSocket 推送触发)
        if (eventPublisher != null) {
            try {
                eventPublisher.publishEvent(new ProxySpeedMeasuredEvent(this, null, key, speed, null));
            } catch (Exception e) {
                log.debug("发布 ProxySpeedMeasuredEvent 失败: {}", e.toString());
            }
        }
    }

    /**
     * 同步测速,直接返回耗时 ms(用于测试 / 一次性手动测速场景)。
     * <p>失败 / 异常 / 空响应 → 返回 -1,调用方自行决定如何显示。
     * <p>本方法不写缓存,不触发异步,适合"传三参数测一次"的端到端测试。
     * <p>注意:成功时也可能返回 0(mock / 本地调用纳秒级完成时);通过 &gt;= 0 判定成功。
     *
     * @param deviceIp  设备 IP(用于日志/可观测性,当前未传递给 ProxyClient,
     *                  实际代理请求走应用服务器自身网络,不需要设备参与)
     * @param proxyIp   代理入口 IP(对应 {@code MobileNetwork.proxyLinkIp})
     * @param proxyPort 代理端口(对应 {@code MobileNetwork.proxyLinkPort})
     * @param username  socks5 认证用户名;为空走无认证
     * @param password  socks5 认证密码
     * @return 耗时 ms(&gt;=0 表示成功);失败 / 超时 / 空响应返回 -1
     */
    public long measureEndpoint(String deviceIp, String proxyIp, int proxyPort, String username, String password) {
        if (proxyIp == null || proxyIp.isBlank() || proxyPort <= 0) return -1;
        log.debug("测速 device={}, proxy={}:{}", deviceIp, proxyIp, proxyPort);
        return measureAndReturnMs(proxyIp, proxyPort, username, password);
    }

    /**
     * 同步测速 + 发布事件,不走缓存(供 WebSocket handler 连上时主动触发一次)。
     * <p>调用方传入 deviceId + proxyKey(ip:port)+ user/pass + region,测完发 {@link ProxySpeedMeasuredEvent},
     * 事件携带 deviceId,订阅的 WS handler 可直接推给前端,无需反查表。
     *
     * @return 速率字符串("95ms" / "timeout");参数无效返 null
     */
    public String measureAndPublish(String deviceId, String proxyIp, int proxyPort,
                                    String username, String password, String region) {
        if (proxyIp == null || proxyIp.isBlank() || proxyPort <= 0) return null;
        long elapsedMs = measureAndReturnMs(proxyIp, proxyPort, username, password);
        String speed = (elapsedMs >= 0) ? (elapsedMs + "ms") : "timeout";
        String proxyKey = cacheKey(proxyIp, proxyPort);
        if (eventPublisher != null) {
            try {
                eventPublisher.publishEvent(new ProxySpeedMeasuredEvent(this, deviceId, proxyKey, speed, region));
            } catch (Exception e) {
                log.debug("发布 ProxySpeedMeasuredEvent 失败: {}", e.toString());
            }
        }
        return speed;
    }

    /** 共用测速核心:返回耗时 ms,失败返 -1 */
    private long measureAndReturnMs(String proxyIp, int proxyPort, String username, String password) {
        if (proxyClient == null) return -1;
        boolean hasAuth = username != null && !username.isEmpty() && password != null && !password.isEmpty();
        log.info("测速开始 proxy={}:{} auth={} url={}", proxyIp, proxyPort, hasAuth, PROXY_TEST_URL);
        long start = System.nanoTime();
        try {
            Map<String, Object> resp;
            if (hasAuth) {
                resp = proxyClient.testProxyWithAuth(proxyIp, proxyPort, username, password, PROXY_TEST_URL);
            } else {
                resp = proxyClient.testProxy(proxyIp, proxyPort, PROXY_TEST_URL);
            }
            long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
            log.info("测速完成 proxy={}:{} elapsedMs={} respKeys={}",
                    proxyIp, proxyPort, elapsedMs,
                    resp == null ? "null" : resp.keySet());
            if (resp != null && resp.get("ip") != null) {
                log.info("测速成功 proxy={}:{} exitIp={} elapsedMs={}",
                        proxyIp, proxyPort, resp.get("ip"), elapsedMs);
                return elapsedMs;
            }
            log.info("测速失败 proxy={}:{} resp 为空或无 ip 字段", proxyIp, proxyPort);
            return -1;
        } catch (Exception e) {
            long elapsedMs = (System.nanoTime() - start) / 1_000_000L;
            log.info("测速异常 proxy={}:{} elapsedMs={} errType={} msg={}",
                    proxyIp, proxyPort, elapsedMs, e.getClass().getSimpleName(), e.toString());
            return -1;
        }
    }

    private static String cacheKey(String ip, int port) {
        return ip + ":" + port;
    }

    /** 测试用:清缓存 + 重置 in-flight。 */
    public void clearForTest() {
        speedCache.invalidateAll();
        inFlight.clear();
    }

    /** 测试用:返回当前缓存快照。 */
    public Set<String> snapshotForTest() {
        return new HashSet<>(speedCache.asMap().keySet());
    }

    /**
     * 测速端点(ip + port 二元组)。
     * <p>不能用 {@code MobileNetwork} 实体本身避免循环依赖;
     * 调用方按需构造({@code new Endpoint(n.getProxyLinkIp(), n.getProxyLinkPort())})。
     */
    public record Endpoint(String ip, int port) {}
}