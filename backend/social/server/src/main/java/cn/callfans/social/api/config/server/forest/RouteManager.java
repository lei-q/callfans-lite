package cn.callfans.social.api.config.server.forest;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
 * 按平台选择命令：
 * <ul>
 *   <li>Linux：{@code ip route replace/del <ip> via <nextHop>}</li>
 *   <li>Windows：{@code route add/delete <ip> mask 255.255.255.255 <nextHop>}</li>
 *   <li>macOS：{@code route -n change/add -host <ip> <nextHop>}</li>
 * </ul>
 * 仅在 {@code callfans.proxy.route-enabled=true} 且当前平台存在对应命令时生效；
 * 找不到命令、无权限或执行失败时自动降级为空操作，只记录一次 INFO，不抛异常、不刷告警。
 * <p>
 * 前置条件：
 * - Linux 容器需 cap_add: [NET_ADMIN] 且 ip 二进制可执行；
 * - Windows 需要管理员权限（脚本/终端以管理员身份运行）；
 * - macOS 需要 root 权限（sudo）。
 */
@Slf4j
@Component
public class RouteManager {

    enum OsType { LINUX, MAC, OTHER, WINDOWS }

    @Value("${callfans.proxy.route-enabled:true}")
    private boolean routeEnabled;

    @Value("${callfans.proxy.nexthop:172.25.0.55}")
    private String nextHop;

    /** 运行时检测到的路由命令（null 表示当前平台不支持/未找到） */
    private volatile String routeCommand;
    private volatile OsType commandOs;
    private volatile boolean commandResolved;
    /** 运行中遇到无权限等不可恢复错误时关闭，避免每次测试都重复执行 */
    private volatile boolean runtimeDisabled;

    /**
     * 是否启用路由管理功能
     */
    public boolean isEnabled() {
        return routeEnabled && !runtimeDisabled && resolveRouteCommand() != null;
    }

    /**
     * 获取下一跳网关地址
     */
    public String getNextHop() {
        return nextHop;
    }

    static OsType detectOs(String osName) {
        String n = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        if (n.contains("mac") || n.contains("darwin")) {
            return OsType.MAC;
        }
        if (n.contains("windows")) {
            return OsType.WINDOWS;
        }
        if (n.contains("linux")) {
            return OsType.LINUX;
        }
        return OsType.OTHER;
    }

    private String resolveRouteCommand() {
        OsType os = detectOs(System.getProperty("os.name", ""));
        if (os == OsType.OTHER) {
            return null;
        }
        if (!commandResolved || commandOs != os) {
            synchronized (this) {
                if (!commandResolved || commandOs != os) {
                    routeCommand = findRouteCommand(os);
                    commandOs = os;
                    commandResolved = true;
                    if (routeCommand == null) {
                        log.info("未找到适用于 {} 的路由命令，临时路由功能已关闭（代理测试将仅直连）", os);
                    }
                }
            }
        }
        return routeCommand == null || routeCommand.isBlank() ? null : routeCommand;
    }

    private static String findRouteCommand(OsType os) {
        return switch (os) {
            case LINUX -> findIpCommand();
            case WINDOWS -> findWindowsRoute();
            case MAC -> findFirstExecutable("/sbin/route", "/usr/sbin/route", "route");
            case OTHER -> null;
        };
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

    private static String findWindowsRoute() {
        List<String> roots = new ArrayList<>();
        String systemRoot = System.getenv("SystemRoot");
        if (systemRoot != null && !systemRoot.isBlank()) {
            roots.add(systemRoot);
        }
        String windir = System.getenv("windir");
        if (windir != null && !windir.isBlank()) {
            roots.add(windir);
        }
        for (String root : roots) {
            Path candidate = Path.of(root, "System32", "route.exe");
            if (Files.isRegularFile(candidate)) {
                return candidate.toString();
            }
        }
        return null;
    }

    private static String findFirstExecutable(String... candidates) {
        for (String candidate : candidates) {
            try {
                Path path = Path.of(candidate);
                if (!candidate.contains("/") && !candidate.contains("\\")) {
                    // 相对命令交给 PATH 解析，这里只做存在性探测
                    Process process = new ProcessBuilder(candidate, "-n", "get", "default")
                            .redirectErrorStream(true).start();
                    boolean done = process.waitFor(1, TimeUnit.SECONDS);
                    if (!done) {
                        process.destroyForcibly();
                        continue;
                    }
                    return candidate;
                }
                if (Files.isRegularFile(path) && Files.isExecutable(path)) {
                    return candidate;
                }
            } catch (Exception ignore) {
                // 尝试下一个候选
            }
        }
        return null;
    }

    // ───────────────────────── 命令构造（包内可见便于跨平台单测） ─────────────────────────

    static List<String> linuxRouteCommand(String binary, String action, String ip, String nextHop) {
        // action: replace / del
        return List.of(binary, "route", action, ip, "via", nextHop);
    }

    static List<String> windowsAddCommand(String binary, String ip, String nextHop) {
        return List.of(binary, "add", ip, "mask", "255.255.255.255", nextHop, "metric", "1");
    }

    static List<String> windowsDeleteCommand(String binary, String ip) {
        return List.of(binary, "delete", ip);
    }

    static List<String> macChangeCommand(String binary, String ip, String nextHop) {
        return List.of(binary, "-n", "change", "-host", ip, nextHop);
    }

    static List<String> macAddCommand(String binary, String ip, String nextHop) {
        return List.of(binary, "-n", "add", "-host", ip, nextHop);
    }

    static List<String> macDeleteCommand(String binary, String ip) {
        return List.of(binary, "-n", "delete", "-host", ip);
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
            log.debug("无法解析主机地址，跳过路由添加: {}", host);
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
     * 引用计数归零时才真正执行删除路由命令。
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
            log.debug("DNS 解析失败: {}", host, e);
            return List.of();
        }
    }

    private record CommandResult(boolean started, int exitCode, String output, String error) {
    }

    /**
     * 按当前平台执行临时路由命令；失败只降级关闭，不抛出异常。
     *
     * @param action "replace"（添加/替换）或 "del"（删除）
     * @param ip     目标 IP
     * @return true 表示执行成功（或路由本就不存在等可接受情况）
     */
    private boolean executeRoute(String action, String ip) {
        String binary = resolveRouteCommand();
        if (binary == null) {
            return false;
        }
        OsType os = detectOs(System.getProperty("os.name", ""));
        boolean replace = "replace".equals(action);
        try {
            return switch (os) {
                case LINUX -> {
                    CommandResult r = runCommand(linuxRouteCommand(binary, action, ip, nextHop));
                    if (r.exitCode() == 0) yield true;
                    if (!replace && isNoSuchRoute(r.output())) yield true;
                    handleFailure(replace, binary + " " + action, r);
                    yield false;
                }
                case WINDOWS -> {
                    if (replace) {
                        // route add 在路由已存在时会失败，先尽力删除再添加，实现幂等 replace
                        runCommand(windowsDeleteCommand(binary, ip));
                        CommandResult r = runCommand(windowsAddCommand(binary, ip, nextHop));
                        if (r.exitCode() == 0) yield true;
                        handleFailure(true, binary + " add", r);
                        yield false;
                    }
                    CommandResult r = runCommand(windowsDeleteCommand(binary, ip));
                    if (r.exitCode() == 0 || isNoSuchRoute(r.output())) yield true;
                    handleFailure(false, binary + " delete", r);
                    yield false;
                }
                case MAC -> {
                    if (replace) {
                        // 已存在则 change，不存在则 fallback 到 add
                        CommandResult change = runCommand(macChangeCommand(binary, ip, nextHop));
                        if (change.exitCode() == 0) yield true;
                        CommandResult add = runCommand(macAddCommand(binary, ip, nextHop));
                        if (add.exitCode() == 0) yield true;
                        handleFailure(true, binary + " change/add", add);
                        yield false;
                    }
                    CommandResult r = runCommand(macDeleteCommand(binary, ip));
                    if (r.exitCode() == 0 || isNoSuchRoute(r.output())) yield true;
                    handleFailure(false, binary + " delete", r);
                    yield false;
                }
                case OTHER -> false;
            };
        } catch (Exception e) {
            handleFailure(replace, os + " route", new CommandResult(false, -1, "", e.getMessage()));
            return false;
        }
    }

    private CommandResult runCommand(List<String> command) {
        try {
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectErrorStream(true);
            Process process = pb.start();
            boolean completed = process.waitFor(5, TimeUnit.SECONDS);
            if (!completed) {
                process.destroyForcibly();
                return new CommandResult(true, -1, "", "timeout");
            }
            String output = new String(process.getInputStream().readAllBytes()).trim();
            return new CommandResult(true, process.exitValue(), output, "");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new CommandResult(false, -1, "", e.getMessage());
        } catch (Exception e) {
            return new CommandResult(false, -1, "", e.getMessage());
        }
    }

    private static boolean isNoSuchRoute(String output) {
        if (output == null) {
            return false;
        }
        String s = output.toLowerCase(Locale.ROOT);
        return s.contains("no such process")
                || s.contains("no such file or directory")
                || s.contains("cannot find device")
                || s.contains("not found")
                || s.contains("not find")
                || s.contains("no matching")
                || s.contains("not in table")
                || s.contains("element not found")
                || s.contains("找不到")
                || s.contains("不存在");
    }

    private void handleFailure(boolean replace, String commandDesc, CommandResult result) {
        if (!replace) {
            log.debug("删除临时路由未生效（{} exit={}）: {}", commandDesc, result.exitCode(), result.output());
            return;
        }
        if (!runtimeDisabled) {
            runtimeDisabled = true;
            String detail = !result.error().isBlank() ? result.error()
                    : (!result.started() ? "命令无法启动" : "exit=" + result.exitCode() + " " + result.output());
            log.info("临时路由不可用（{}），已关闭临时路由重试（代理测试改为仅直连）: {}", commandDesc, detail);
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
