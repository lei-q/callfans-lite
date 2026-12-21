package cn.callfans.social.api.config.server.forest;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 容器内临时路由管理器
 * <p>
 * 用于在测试 SOCKS5 代理前，将去往该代理 IP 的流量临时指向一跳网关（如 172.25.0.55）。
 * 仅在 Linux 且 {@code callfans.proxy.route-enabled=true} 时生效；Windows/macOS 或缺少
 * {@code ip} 命令时自动降级为空操作，避免在桌面平台反复报「Cannot run program "ip"」。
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

    /** 运行时检测到的 ip 命令（空字符串表示平台不支持/未找到，避免重复探测） */
    private volatile String ipCommand;
    private volatile boolean ipCommandResolved;
    /** 运行中遇到无权限等不可恢复错误时关闭，避免每次测试都刷告警 */
    private volatile boolean runtimeDisabled;

    /**
     * 是否启用路由管理功能
     */
    public boolean isEnabled() {
        return routeEnabled && !runtimeDisabled && resolveIpCommand() != null;
    }

    /**
     * 获取下一跳网关地址
     */
    public String getNextHop() {
        return nextHop;
    }

    static boolean isLinuxOsName(String osName) {
        return osName != null && osName.toLowerCase(Locale.ROOT).contains("linux");
    }

    private String resolveIpCommand() {
        if (!isLinuxOsName(System.getProperty("os.name", ""))) {
            return null;
        }
        if (!ipCommandResolved) {
            synchronized (this) {
                if (!ipCommandResolved) {
                    ipCommand = findIpCommand();
                    ipCommandResolved = true;
                    if (ipCommand == null) {
                        log.info("未找到 ip 命令，临时路由功能已关闭（代理测试将仅直连）");
                    }
                }
            }
        }
        return ipCommand == null || ipCommand.isBlank() ? null : ipCommand;
    }

    private static String findIpCommand() {
        List<String> candidates = List.of("ip", "/sbin/ip", "/usr/sbin/ip", "/bin/ip", "/usr/bin/ip");
        for (String candidate : candidates) {
            try {
                Process process = new ProcessBuilder(candidate, "-V").redirectErrorStream(true).start();
                boolean done = process.waitFor(1, TimeUnit.SECONDS);
                if (!done) {
                    process.destroyForcibly();
                    continue;
                }
                if (process.exitValue() == 0) {
                    return candidate;
                }
            } catch (Exception ignore) {
                // 尝试下一个路径
            }
        }
        return null;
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
     * @return 已添加路由的 IP 列表（未启用、平台不支持或解析失败时返回空列表）
     */
    public List<String> addRoute(String host) {
        if (!isEnabled() || host == null || host.isBlank()) {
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
        if (!isEnabled() || ips == null || ips.isEmpty()) {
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
        String binary = resolveIpCommand();
        if (binary == null) {
            return false;
        }
        try {
            ProcessBuilder pb = new ProcessBuilder(binary, "route", action, ip, "via", nextHop);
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
                // del 时路由不存在是正常的，不告警（兼容不同 iproute2 语言/版本提示）
                if ("del".equals(action) && (output.contains("No such process")
                        || output.contains("No such file or directory")
                        || output.contains("Cannot find device"))) {
                    return true;
                }
                if (output.contains("Operation not permitted") || output.contains("Permission denied")) {
                    runtimeDisabled = true;
                    log.warn("ip route {} 无权限（需要 NET_ADMIN/root），已关闭临时路由重试: {}", action, output);
                    return false;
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
        if (!isEnabled()) {
            return;
        }
        log.info("容器关闭，清理 {} 条残留路由", routeRefCounts.size());
        routeRefCounts.keySet().forEach(ip -> executeRoute("del", ip));
        routeRefCounts.clear();
    }
}
