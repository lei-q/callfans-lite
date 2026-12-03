package cn.callfans.social.api.config.server.forest;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 容器内临时路由管理器
 * <p>
 * 用于在测试 SOCKS5 代理前，将去往该代理 IP 的流量临时指向一跳网关（如 172.25.0.55）。
 * 仅在 {@code callfans.proxy.route-enabled=true} 时生效，否则所有方法为空操作。
 * <p>
 * 原理：
 * 1. DNS 解析代理域名 → 得到 IP 列表
 * 2. 执行 {@code ip route replace <ip> via <nexthop>}（幂等，重复添加安全）
 * 3. 测试完成后执行 {@code ip route del <ip> via <nexthop>}
 * 4. 使用引用计数支持同一代理 IP 的并发测试，最后一个释放时才真正删除路由
 * <p>
 * 前置条件（Docker 侧）：
 * - 容器需 cap_add: [NET_ADMIN]
 * - ip 二进制需 setcap cap_net_admin+ep（详见 Dockerfile）
 */
@Slf4j
@Component
public class RouteManager {

    @Value("${callfans.proxy.route-enabled:true}")
    private boolean routeEnabled;

    @Value("${callfans.proxy.nexthop:172.25.0.55}")
    private String nextHop;

    /**
     * 是否启用路由管理功能
     */
    public boolean isEnabled() {
        return routeEnabled;
    }

    /**
     * 获取下一跳网关地址
     */
    public String getNextHop() {
        return nextHop;
    }

    /**
     * IP 地址 -> 引用计数
     */
    private final ConcurrentHashMap<String, AtomicInteger> routeRefCounts = new ConcurrentHashMap<>();

    /**
     * 为指定主机添加临时路由（经 nextHop 网关），返回实际添加路由的 IP 列表。
     * 调用方应在 finally 中调用 {@link #removeRoute(List)} 释放。
     *
     * @param host 代理主机（域名或 IP）
     * @return 已添加路由的 IP 列表（routeEnabled=false 或解析失败时返回空列表）
     */
    public List<String> addRoute(String host) {
        if (!routeEnabled || host == null || host.isBlank()) {
            return List.of();
        }

        List<String> ips = resolveToIps(host);
        if (ips.isEmpty()) {
            log.warn("无法解析主机地址，跳过路由添加: {}", host);
            return List.of();
        }

        for (String ip : ips) {
            routeRefCounts.compute(ip, (k, v) -> {
                if (v == null) {
                    if (executeRoute("replace", ip)) {
                        log.debug("已添加路由: {} via {}", ip, nextHop);
                    }
                    return new AtomicInteger(1);
                } else {
                    v.incrementAndGet();
                    return v;
                }
            });
        }
        return ips;
    }

    /**
     * 释放 addRoute 返回的 IP 列表对应的路由。
     * 引用计数归零时才真正执行 ip route del。
     *
     * @param ips addRoute 返回的 IP 列表
     */
    public void removeRoute(List<String> ips) {
        if (!routeEnabled || ips == null || ips.isEmpty()) {
            return;
        }

        for (String ip : ips) {
            routeRefCounts.computeIfPresent(ip, (k, v) -> {
                if (v.decrementAndGet() <= 0) {
                    if (executeRoute("del", ip)) {
                        log.debug("已删除路由: {} via {}", ip, nextHop);
                    }
                    return null;
                }
                return v;
            });
        }
    }

    /**
     * DNS 解析主机名到 IP 列表。入参为 IP 时直接返回。
     */
    private List<String> resolveToIps(String host) {
        try {
            if (host.matches("\\d{1,3}(\\.\\d{1,3}){3}")) {
                return List.of(host);
            }
            InetAddress[] addresses = InetAddress.getAllByName(host);
            return Arrays.stream(addresses)
                    .map(InetAddress::getHostAddress)
                    .distinct()
                    .toList();
        } catch (Exception e) {
            log.warn("DNS 解析失败: {}", host, e);
            return List.of();
        }
    }

    /**
     * 执行 ip route 命令
     *
     * @param action "replace" 或 "del"
     * @param ip     目标 IP
     * @return true 表示执行成功（或路由不存在等可接受情况）
     */
    private boolean executeRoute(String action, String ip) {
        try {
            ProcessBuilder pb = new ProcessBuilder("ip", "route", action, ip, "via", nextHop);
            pb.redirectErrorStream(true);
            Process process = pb.start();

            boolean completed = process.waitFor(5, TimeUnit.SECONDS);
            if (!completed) {
                process.destroyForcibly();
                log.warn("ip route 命令超时: {} {} via {}", action, ip, nextHop);
                return false;
            }

            int exitCode = process.exitValue();
            if (exitCode != 0) {
                String output = new String(process.getInputStream().readAllBytes()).trim();
                // del 时路由不存在是正常的，不告警
                if ("del".equals(action) && output.contains("No such process")) {
                    return true;
                }
                log.warn("ip route {} 失败 (exit={}): {}", action, exitCode, output);
                return false;
            }
            return true;
        } catch (Exception e) {
            log.warn("执行 ip route {} 异常: {}", action, e.getMessage());
            return false;
        }
    }

    /**
     * 容器关闭时清理残留路由，避免路由泄漏
     */
    @PreDestroy
    public void cleanup() {
        if (!routeEnabled) {
            return;
        }
        log.info("容器关闭，清理 {} 条残留路由", routeRefCounts.size());
        routeRefCounts.keySet().forEach(ip -> executeRoute("del", ip));
        routeRefCounts.clear();
    }
}
