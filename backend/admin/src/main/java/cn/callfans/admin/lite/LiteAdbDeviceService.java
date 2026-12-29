package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lite 的 USB / 局域网真机接入：定期执行 {@code adb devices -l}，把在线的设备写进 mobile_device（设备页读的就是这张表），
 * 拔出或离线的置为 OFFLINE。设备挂在一个固定的「本机」伪服务器（mobile_arm_server）下——设备分页查询要求每台设备都有所属服务器。
 * <ul>
 *   <li>adb 的位置：{@code callfans.adb.path} → {@code <callfans.home>/runtime/adb/adb} → 常见安装位置 → PATH。找不到时每分钟提示一次，设备页保持为空。</li>
 *   <li>只处理 adb 状态为 device 的设备；unauthorized（手机上没点「允许 USB 调试」）会记日志但不入库。</li>
 *   <li>序列号形如 ip:port 的是局域网设备（asset_source=LOCAL_LAN），其余为 USB（LOCAL_USB）。</li>
 *   <li>所有外部命令都用参数数组调用（不经 shell），序列号先按白名单字符校验。</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteAdbDeviceService {
    private static final Log log = LogFactory.getLog(LiteAdbDeviceService.class);
    static final Pattern SERIAL = Pattern.compile("^[A-Za-z0-9._:\\-]{1,64}$");
    static final String SERVER_NAME = "本机";

    public record AdbDevice(String serial, String state, Map<String, String> attrs) { }

    /** adb mdns services 解析出的无线调试/配对服务。 */
    record MdnsService(String instance, String kind, String ip, int port) { }

    private final JdbcTemplate jdbc;
    private final String configuredAdb;
    private final String home;
    @Value("${callfans.adb.search-system:true}")
    private boolean searchSystem;
    private volatile String adbPath;
    private long lastMissingWarn;
    private long serverId = -1;
    private long nodeId = -1;
    private final Map<String, Long> lastDetailRefresh = new HashMap<>();
    private final Set<String> warnedUnauthorized = new HashSet<>();
    /** 当前 adb devices 里状态为 device 的序列号快照（供集群判断设备是否真正在本机）。 */
    private volatile Set<String> onlineSerials = Set.of();
    /** 检测到但还没确认录入平台的设备；用户点「录入」后才写进 mobile_device。 */
    private final DeviceIntake intake = new DeviceIntake();

    /** 注入集群事件服务（可选；单测环境/未加载集群时为空）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.admin.lite.cluster.LiteClusterEventService clusterEvents;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.admin.lite.cluster.LiteClusterDeviceService clusterDevices;

    /** 本机 adb 当前在线（状态 device）的序列号。 */
    public Set<String> ownedSerials() { return onlineSerials; }

    public LiteAdbDeviceService(JdbcTemplate jdbc,
                                @Value("${callfans.adb.path:}") String configuredAdb,
                                @Value("${callfans.home:${user.home}/.callfans}") String home) {
        this.jdbc = jdbc;
        this.configuredAdb = configuredAdb;
        this.home = home;
    }

    // ------------------------------------------------------------------ 解析（纯函数，便于测试）

    /** 解析 {@code adb devices -l} 的输出。 */
    static List<AdbDevice> parseDevices(String out) {
        List<AdbDevice> r = new ArrayList<>();
        for (String line : out.split("\\R")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("List of devices") || line.startsWith("*")) continue;
            String[] p = line.split("\\s+");
            if (p.length < 2) continue;
            Map<String, String> attrs = new HashMap<>();
            for (int i = 2; i < p.length; i++) {
                int c = p[i].indexOf(':');
                if (c > 0) attrs.put(p[i].substring(0, c), p[i].substring(c + 1));
            }
            r.add(new AdbDevice(p[0], p[1], attrs));
        }
        return r;
    }

    static String parseWmSize(String out) {
        Matcher m = Pattern.compile("(?:Override|Physical) size:\\s*(\\d+x\\d+)").matcher(out);
        String last = null;
        while (m.find()) { if (last == null || out.contains("Override size: " + m.group(1))) last = m.group(1); }
        return last;
    }

    static Integer parseBattery(String out) {
        Matcher m = Pattern.compile("(?m)^\\s*level:\\s*(\\d+)").matcher(out);
        return m.find() ? Integer.valueOf(m.group(1)) : null;
    }

    // ------------------------------------------------------------------ 局域网发现

    private static final Pattern IPV4 = Pattern.compile("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$");
    private static final Pattern ADDRESS_PORT = Pattern.compile("^(\\d{1,3}(?:\\.\\d{1,3}){3}):(\\d{1,5})$");

    static boolean isPrivateIpv4(String ip) {
        if (ip == null) return false;
        Matcher m = IPV4.matcher(ip.trim());
        if (!m.matches()) return false;
        int a, b, c, d;
        try {
            a = Integer.parseInt(m.group(1));
            b = Integer.parseInt(m.group(2));
            c = Integer.parseInt(m.group(3));
            d = Integer.parseInt(m.group(4));
        } catch (NumberFormatException e) {
            return false;
        }
        if (a > 255 || b > 255 || c > 255 || d > 255) return false;
        if (a == 10) return true;
        if (a == 172) return b >= 16 && b <= 31;
        return a == 192 && b == 168;
    }

    /** 校验并规整局域网真机地址 ip:port（只允许内网 IPv4，避免误连公网地址）。 */
    static String normalizeLanAddress(String raw) {
        String value = raw == null ? "" : raw.trim();
        Matcher m = ADDRESS_PORT.matcher(value);
        if (!m.matches() || !isPrivateIpv4(m.group(1))) {
            throw new IllegalStateException("请输入局域网 IP:端口（例如 192.168.1.20:5555）");
        }
        int port;
        try {
            port = Integer.parseInt(m.group(2));
        } catch (NumberFormatException e) {
            throw new IllegalStateException("端口不合法");
        }
        if (port < 1 || port > 65535) throw new IllegalStateException("端口不合法");
        return m.group(1) + ":" + port;
    }

    static boolean isValidLanAddress(String raw) {
        try {
            normalizeLanAddress(raw);
            return true;
        } catch (IllegalStateException e) {
            return false;
        }
    }

    /** 解析 adb mdns services 输出：无线调试连接服务 / 配对服务 / 旧版 _adb._tcp 服务。 */
    static List<MdnsService> parseMdnsServices(String out) {
        LinkedHashMap<String, MdnsService> result = new LinkedHashMap<>();
        if (out == null) return List.of();
        for (String line : out.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("List of") || trimmed.startsWith("*")) continue;
            String[] tokens = trimmed.split("\\s+");
            String kind = null;
            for (String token : tokens) {
                String lower = token.toLowerCase(Locale.ROOT);
                if (lower.contains("_adb-tls-connect._tcp")) { kind = "wireless"; break; }
                if (lower.contains("_adb-tls-pairing._tcp")) { kind = "pairing"; break; }
                if (lower.contains("_adb._tcp")) { kind = "legacy"; }
            }
            if (kind == null) continue;
            String ip = null;
            int port = 0;
            for (String token : tokens) {
                Matcher m = ADDRESS_PORT.matcher(token);
                if (m.matches() && isPrivateIpv4(m.group(1))) {
                    ip = m.group(1);
                    try { port = Integer.parseInt(m.group(2)); } catch (NumberFormatException ignore) { port = 0; }
                    break;
                }
            }
            if (ip == null || port < 1 || port > 65535) continue;
            String instance = tokens[0];
            int idx = instance.indexOf("._adb");
            if (idx > 0) instance = instance.substring(0, idx);
            if (instance.startsWith("_") || ADDRESS_PORT.matcher(instance).matches()) instance = "";
            if (instance.isEmpty()) instance = "Android";
            result.putIfAbsent(ip + ":" + port, new MdnsService(instance, kind, ip, port));
        }
        return new ArrayList<>(result.values());
    }

    private static List<String> privateSubnets(List<String> localIps) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (localIps != null) {
            for (String ip : localIps) {
                if (!isPrivateIpv4(ip)) continue;
                String[] p = ip.split("\\.");
                out.add(p[0] + "." + p[1] + "." + p[2]);
                if (out.size() >= 3) break;
            }
        }
        return new ArrayList<>(out);
    }

    private static boolean portOpen(String ip, int port, int timeoutMs) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(ip, port), timeoutMs);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 探测本机所在 /24 网段里的旧版网络 ADB 端口（5555），只做 TCP 连接探测，不改设备配置。 */
    private static List<String> scanLanPort5555(List<String> localIps, Set<String> skipHosts) {
        List<String> subnets = privateSubnets(localIps);
        if (subnets.isEmpty()) return List.of();
        Set<String> own = new HashSet<>(localIps == null ? List.of() : localIps);
        List<String> hosts = new ArrayList<>();
        for (String prefix : subnets) {
            for (int i = 1; i <= 254; i++) {
                String ip = prefix + "." + i;
                if (!own.contains(ip) && (skipHosts == null || !skipHosts.contains(ip))) hosts.add(ip);
            }
        }
        if (hosts.isEmpty()) return List.of();
        int workers = Math.min(64, Math.max(8, hosts.size()));
        ExecutorService pool = Executors.newFixedThreadPool(workers, r -> {
            Thread t = new Thread(r, "lan-adb-scan");
            t.setDaemon(true);
            return t;
        });
        try {
            List<Callable<String>> tasks = new ArrayList<>();
            for (String host : hosts) {
                tasks.add(() -> portOpen(host, 5555, 250) ? host : null);
            }
            List<Future<String>> futures = pool.invokeAll(tasks, 8, TimeUnit.SECONDS);
            List<String> open = new ArrayList<>();
            for (Future<String> f : futures) {
                try {
                    if (!f.isCancelled() && f.isDone()) {
                        String host = f.get();
                        if (host != null) open.add(host);
                    }
                } catch (Exception ignored) {
                    // 单个地址失败不影响整体
                }
            }
            open.sort(Comparator.comparingInt(LiteAdbDeviceService::ipv4SortKey));
            return open;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of();
        } finally {
            pool.shutdownNow();
        }
    }

    private static int ipv4SortKey(String ip) {
        String[] p = ip.split("\\.");
        int v = 0;
        for (int i = 0; i < 4 && i < p.length; i++) {
            try { v = (v << 8) | (Integer.parseInt(p[i]) & 0xFF); } catch (NumberFormatException ignore) { }
        }
        return v;
    }

    private static void mergeMdns(Map<String, MdnsService> target, List<MdnsService> services) {
        for (MdnsService s : services) target.putIfAbsent(s.ip() + ":" + s.port(), s);
    }

    private static Map<String, Object> lanRow(String name, String address, String ip, int port, String kind,
                                              String state, boolean recorded, boolean pending) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("address", address);
        m.put("ip", ip);
        m.put("port", port);
        m.put("kind", kind);
        m.put("state", state);
        m.put("recorded", recorded);
        m.put("pending", pending);
        return m;
    }

    private static String cleanAdbOutput(String output, String fallback) {
        String text = output == null ? "" : output.replace("\r", " ").replace("\n", " ").trim();
        if (text.isEmpty()) return fallback;
        return text.length() <= 300 ? text : text.substring(0, 300);
    }

    /**
     * 局域网发现：adb mDNS（Android 11+ 无线调试连接/配对服务）+ 当前 /24 网段的 5555 端口探测。
     * 只做发现，不自动连接；用户点击设备后再调用 {@link #connectLanDevice(String)}。
     */
    public Map<String, Object> discoverLanDevices() {
        String adb = locateAdb();
        if (adb == null) throw new IllegalStateException("没有找到 adb，请先在「运行环境」中安装 adb");
        List<String> interfaces = LiteLanShareService.lanAddresses();
        LinkedHashMap<String, MdnsService> mdns = new LinkedHashMap<>();
        mergeMdns(mdns, parseMdnsServices(run(6, adb, "mdns", "services")));
        Set<String> mdnsHosts = new HashSet<>();
        for (MdnsService s : mdns.values()) mdnsHosts.add(s.ip());
        List<String> legacyHosts = scanLanPort5555(interfaces, mdnsHosts);
        // 探测 5555 期间 mDNS 发现可能已经完成，再读一次合并
        mergeMdns(mdns, parseMdnsServices(run(6, adb, "mdns", "services")));

        String devOut = run(6, adb, "devices", "-l");
        List<AdbDevice> adbDevices = parseDevices(devOut == null ? "" : devOut);
        Map<String, String> states = new HashMap<>();
        Map<String, String> modelNames = new HashMap<>();
        for (AdbDevice d : adbDevices) {
            states.put(d.serial(), d.state());
            String model = d.attrs().get("model");
            if (model != null && !model.isBlank()) modelNames.put(d.serial(), model);
        }
        Set<String> recorded = new HashSet<>(jdbc.queryForList(
                "SELECT device_code FROM mobile_device WHERE is_real_phone='1' AND asset_source='LOCAL_LAN' AND deleted=0",
                String.class));

        List<Map<String, Object>> devices = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (MdnsService s : mdns.values()) {
            String address = s.ip() + ":" + s.port();
            if (!seen.add(address)) continue;
            String state = "pairing".equals(s.kind()) ? "pairing" : states.getOrDefault(address, "discovered");
            boolean pending;
            synchronized (this) { pending = intake.contains(address); }
            String name = modelNames.getOrDefault(address, s.instance());
            devices.add(lanRow(name, address, s.ip(), s.port(), s.kind(), state, recorded.contains(address), pending));
        }
        for (String host : legacyHosts) {
            String address = host + ":5555";
            if (!seen.add(address)) continue;
            String state = states.getOrDefault(address, "discovered");
            boolean pending;
            synchronized (this) { pending = intake.contains(address); }
            devices.add(lanRow(modelNames.getOrDefault(address, "Android"), address, host, 5555,
                    "legacy", state, recorded.contains(address), pending));
        }
        // 已经通过 adb connect 连上的局域网设备（即使 mDNS/5555 没再次发现）也列出来
        for (AdbDevice d : adbDevices) {
            Matcher m = ADDRESS_PORT.matcher(d.serial());
            if (!m.matches() || !isPrivateIpv4(m.group(1))) continue;
            if (!seen.add(d.serial())) continue;
            boolean pending;
            synchronized (this) { pending = intake.contains(d.serial()); }
            devices.add(lanRow(modelNames.getOrDefault(d.serial(), "Android"), d.serial(), m.group(1),
                    Integer.parseInt(m.group(2)), "wireless", d.state(), recorded.contains(d.serial()), pending));
        }
        devices.sort(Comparator.comparing(m -> String.valueOf(m.get("address")), Comparator.naturalOrder()));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("interfaces", interfaces);
        out.put("probed", legacyHosts.size());
        out.put("devices", devices);
        log.info("局域网发现完成：网卡 " + interfaces.size() + " 个，mDNS " + mdns.size() + " 项，5555 开放 " + legacyHosts.size() + " 个，共 " + devices.size() + " 台");
        return out;
    }

    /** 连接局域网真机（adb connect ip:port），成功后立即同步设备列表，新设备会进入待确认列表。 */
    public Map<String, Object> connectLanDevice(String rawAddress) {
        String address = normalizeLanAddress(rawAddress);
        String adb = locateAdb();
        if (adb == null) throw new IllegalStateException("没有找到 adb，请先在「运行环境」中安装 adb");
        String out = run(10, adb, "connect", address);
        if (out == null) throw new IllegalStateException("adb connect 执行超时或失败");
        String lower = out.toLowerCase(Locale.ROOT);
        if (!lower.contains("connected to") || lower.contains("failed") || lower.contains("cannot") || lower.contains("unable")) {
            throw new IllegalStateException(cleanAdbOutput(out,
                    "连接失败，请确认手机已开启无线调试/网络 ADB，且与电脑在同一局域网"));
        }
        String state = "discovered";
        String devOut = run(6, adb, "devices", "-l");
        if (devOut != null) {
            List<AdbDevice> list = parseDevices(devOut);
            for (AdbDevice d : list) {
                if (address.equals(d.serial())) { state = d.state(); break; }
            }
            sync(adb, list);
        }
        log.info("局域网真机连接请求完成：" + address + "，状态=" + state);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("address", address);
        result.put("state", state);
        result.put("message", "unauthorized".equals(state)
                ? "设备未授权：请在手机上确认调试授权"
                : "connected".equals(state) || "device".equals(state) ? "连接成功" : "已发送连接请求");
        return result;
    }

    /** 无线调试配对（Android 11+）：adb pair ip:pairPort 六位配对码。 */
    public Map<String, Object> pairLanDevice(String rawAddress, String rawCode) {
        String address = normalizeLanAddress(rawAddress);
        String code = rawCode == null ? "" : rawCode.trim();
        if (!code.matches("\\d{6}")) throw new IllegalStateException("配对码必须是 6 位数字");
        String adb = locateAdb();
        if (adb == null) throw new IllegalStateException("没有找到 adb，请先在「运行环境」中安装 adb");
        String out = run(20, adb, "pair", address, code);
        if (out == null) throw new IllegalStateException("adb pair 执行超时或失败");
        String lower = out.toLowerCase(Locale.ROOT);
        boolean ok = lower.contains("successfully paired")
                || (lower.contains("paired") && !lower.contains("failed") && !lower.contains("wrong") && !lower.contains("error"));
        if (!ok) throw new IllegalStateException(cleanAdbOutput(out, "配对失败，请检查配对码和地址"));
        log.info("无线调试配对成功：" + address);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("address", address);
        result.put("message", "配对成功，请重新扫描局域网并连接");
        return result;
    }

    // ------------------------------------------------------------------ adb

    public String locateAdb() {
        if (adbPath != null) return adbPath;
        List<String> cands = new ArrayList<>();
        boolean win = System.getProperty("os.name", "").toLowerCase().contains("win");
        String exe = win ? "adb.exe" : "adb";
        if (!configuredAdb.isBlank()) cands.add(configuredAdb);
        cands.add(Paths.get(home, "runtime", "adb", exe).toString());
        if (!searchSystem) { /* 只用配置的和自己下载的 */ }
        else if (!win) cands.addAll(List.of("/opt/homebrew/bin/adb", "/usr/local/bin/adb", System.getProperty("user.home") + "/Library/Android/sdk/platform-tools/adb"));
        String path = searchSystem ? System.getenv("PATH") : null;
        if (path != null) for (String d : path.split(java.io.File.pathSeparator)) cands.add(Paths.get(d, exe).toString());
        for (String c : cands) {
            Path p = Paths.get(c);
            if (Files.isRegularFile(p) && Files.isExecutable(p)) { adbPath = c; log.info("使用 adb：" + c); writeShim(c); return c; }
        }
        return null;
    }

    /** Lite 专用的 adb server 端口：ARM 服务器上的网络设备走它，和你电脑上其他 adb 工具（Android Studio、scrcpy 等）用的 5037 隔离，不受它们残留的 offline 连接影响。 */
    @Value("${callfans.adb.dedicated-server-port:15037}")
    private int dedicatedPort;

    public int dedicatedPort() { return dedicatedPort; }

    /** 应用退出时关掉 Lite 专用的 adb server（不碰系统默认的 5037）。 */
    @jakarta.annotation.PreDestroy
    void stopDedicatedServer() {
        String adb = adbPath;
        if (adb != null) run(4, true, adb, "kill-server");
    }

    /** 执行命令并返回标准输出；超时或失败返回 null。 */
    public String run(int timeoutSec, String... args) { return run(timeoutSec, false, args); }

    /** dedicated=true 时命令发给 Lite 专用的 adb server。 */
    public String run(int timeoutSec, boolean dedicated, String... args) {
        try {
            ProcessBuilder pb = new ProcessBuilder(args).redirectErrorStream(true);
            if (dedicated) pb.environment().put("ANDROID_ADB_SERVER_PORT", String.valueOf(dedicatedPort));
            Process p = pb.start();
            byte[] out = p.getInputStream().readAllBytes();
            if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) { p.destroyForcibly(); return null; }
            return new String(out, StandardCharsets.UTF_8);
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return null;
        }
    }

    private String shell(String adb, String serial, String... cmd) {
        List<String> a = new ArrayList<>(List.of(adb, "-s", serial, "shell"));
        a.addAll(Arrays.asList(cmd));
        String out = run(8, a.toArray(new String[0]));
        return out == null ? "" : out.trim();
    }


    private volatile String shimFor;

    /**
     * 在 {@code <home>/runtime/bin/adb} 放一个转发脚本（桌面版启动后端时会把该目录放在 PATH 最前面）。
     * 原因：社媒模块里很多旧代码直接 {@code Runtime.exec("adb ...")}（有的还带 {@code -P 5037}），而从 Finder 启动的应用 PATH 里没有 adb，
     * 且 Lite 的设备连接在专用 adb server 上。脚本把这些调用转到 Lite 找到的那个 adb，去掉开头的 {@code -P}，并固定用专用 server。
     * 只在 macOS/Linux 生成（Windows 版随后处理）。
     */
    void writeShim(String adb) {
        if (adb == null || adb.equals(shimFor) || System.getProperty("os.name", "").toLowerCase().contains("win")) return;
        try {
            Path dir = Paths.get(home, "runtime", "bin");
            Files.createDirectories(dir);
            String q = adb.replace("'", "'\\''");
            String sh = "#!/bin/bash\n"
                    + "# CallFans Lite 生成，请勿手改：把旧代码里直接写的 `adb ...`（含 `-P 5037`）转到 Lite 的 adb 与专用 adb server\n"
                    + "opts=()\n"
                    + "while [ $# -gt 0 ]; do\n"
                    + "  case \"$1\" in\n"
                    + "    -P) shift; [ $# -gt 0 ] && shift;;\n"
                    + "    -P[0-9]*) shift;;\n"
                    + "    -s|-H|-t|-L) opts+=(\"$1\"); shift; [ $# -gt 0 ] && { opts+=(\"$1\"); shift; };;\n"
                    + "    -*) opts+=(\"$1\"); shift;;\n"
                    + "    *) break;;\n"
                    + "  esac\n"
                    + "done\n"
                    + "export ANDROID_ADB_SERVER_PORT=" + dedicatedPort + "\n"
                    + "exec '" + q + "' \"${opts[@]}\" \"$@\"\n";
            Path f = dir.resolve("adb");
            Path tmp = Files.createTempFile(dir, ".adb-", ".tmp");
            Files.writeString(tmp, sh, StandardCharsets.UTF_8);
            tmp.toFile().setExecutable(true, false);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            shimFor = adb;
            log.info("已生成 adb 转发脚本：" + f);
        } catch (Exception e) {
            log.warn("生成 adb 转发脚本失败：" + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ adb 运行时下载

    @Value("${callfans.adb.auto-download:false}")
    private boolean autoDownload;
    private volatile boolean downloading;
    private long lastDownloadAttempt;

    /** 用户在「运行环境」里点了下载：同步下载并启用 adb（耗时较长，调用方放后台线程）。 */
    public synchronized String downloadAdbNow() throws java.io.IOException, InterruptedException {
        Path p = AdbRuntimeInstaller.install(Paths.get(home, "runtime", "adb"));
        adbPath = p.toString();
        log.info("adb 已安装：" + p);
        writeShim(adbPath);
        return adbPath;
    }

    /** 默认不再自动下载（需用户在「运行环境」里确认）；仅当配置 callfans.adb.auto-download=true 时才在后台下载（失败后每 10 分钟重试一次）。 */
    private void maybeDownloadAdb() {
        if (!autoDownload || downloading || System.currentTimeMillis() - lastDownloadAttempt < 600_000) return;
        downloading = true;
        lastDownloadAttempt = System.currentTimeMillis();
        Thread t = new Thread(() -> {
            try {
                log.info("开始下载 adb 运行时…");
                Path p = AdbRuntimeInstaller.install(Paths.get(home, "runtime", "adb"));
                adbPath = p.toString();
                log.info("adb 已安装：" + p);
                writeShim(adbPath);
            } catch (Exception e) {
                log.warn("下载 adb 失败：" + e.getMessage());
            } finally {
                downloading = false;
            }
        }, "adb-installer");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ 同步

    @Scheduled(fixedDelay = 3000, initialDelay = 8000)
    public void scan() {
        try {
            String adb = locateAdb();
            if (adb == null) {
                maybeDownloadAdb();
                if (System.currentTimeMillis() - lastMissingWarn > 60_000) {
                    lastMissingWarn = System.currentTimeMillis();
                    log.warn("没有找到 adb，USB/局域网真机暂时无法接入（" + (downloading ? "正在下载" : "可设置 callfans.adb.path，或把 adb 放到 " + home + "/runtime/adb/") + "）");
                }
                return;
            }
            String out = run(6, adb, "devices", "-l");
            if (out == null) { log.warn("adb devices 超时或失败，本轮跳过"); return; }
            sync(adb, parseDevices(out));
        } catch (RuntimeException e) {
            log.warn("同步真机失败：" + e.getMessage(), e);
        }
    }

    synchronized void sync(String adb, List<AdbDevice> found) {
        long sid = ensureLocalServer();
        Set<String> online = new HashSet<>();
        Set<String> seen = new HashSet<>();
        // 已导入的 ARM 服务器设备（asset_source=LOCAL_ARM）会被 adb connect 成 ip:port 出现在列表里，它们由投屏服务按需连接，不属于「本机真机」
        Set<String> managedTargets = new HashSet<>();
        jdbc.query("SELECT device_ip, device_port FROM mobile_device WHERE asset_source='LOCAL_ARM' AND deleted=0 AND device_ip IS NOT NULL",
                rs -> { managedTargets.add(rs.getString(1) + ":" + (rs.getString(2) == null || rs.getString(2).isBlank() ? "5555" : rs.getString(2))); });
        for (AdbDevice d : found) {
            if (managedTargets.contains(d.serial())) continue;
            if (!SERIAL.matcher(d.serial()).matches()) { log.warn("忽略序列号不合规的设备：" + d.serial()); continue; }
            if ("unauthorized".equals(d.state())) {
                if (warnedUnauthorized.add(d.serial())) log.warn("设备 " + d.serial() + " 未授权：请在手机上点「允许 USB 调试」");
                continue;
            }
            warnedUnauthorized.remove(d.serial());
            if (!"device".equals(d.state())) continue;
            online.add(d.serial());
            seen.add(d.serial());
            // 已在平台里的设备照旧刷新在线状态；新设备先放进待确认列表，由用户决定是否录入
            if (recorded(d.serial(), sid)) {
                intake.recorded(d.serial());
                upsertOnline(adb, sid, d, null);
            } else if (!intake.isIgnored(d.serial()) && !intake.contains(d.serial())) {
                Map<String, String> info = details(adb, d);
                boolean lan = d.serial().contains(":");
                if (intake.detected(new DeviceIntake.Candidate(d.serial(), info.get("name"), info.get("brand"),
                        info.get("manufacturer"), info.get("model"), info.get("android"), info.get("size"),
                        info.get("battery"), lan, System.currentTimeMillis()))) {
                    log.info("检测到新真机，等待用户确认录入：" + d.serial() + "（" + info.get("name") + "）");
                }
            }
        }
        // 已经拔掉的设备：离开待确认列表，拒绝记录也一并清掉（下次插入重新询问）
        for (String serial : new ArrayList<>(intake.serials())) {
            if (!seen.contains(serial)) intake.absent(serial);
        }
        // 不在列表里的本机设备置离线（下面的循环之后再同步分组）
        onlineSerials = Set.copyOf(online);
        List<Map<String, Object>> mine = jdbc.queryForList(
                "SELECT id, device_code, device_name FROM mobile_device WHERE arm_id = ? AND deleted = 0 AND device_status <> 'OFFLINE'", sid);
        for (Map<String, Object> r : mine) {
            if (!online.contains(String.valueOf(r.get("device_code")))) {
                jdbc.update("UPDATE mobile_device SET device_status='OFFLINE', update_time=now() WHERE id=?", r.get("id"));
                log.info("设备已离线：" + r.get("device_code"));
                if (clusterEvents != null) {
                    try { clusterEvents.onLocalDeviceChanged(String.valueOf(r.get("device_code")), r.get("device_name") == null ? null : String.valueOf(r.get("device_name")), "OFFLINE", "adb_disconnected"); } catch (Exception ignored) { }
                }
            }
        }
        jdbc.update("UPDATE mobile_device SET node_id=?, node_ip='127.0.0.1' WHERE arm_id=? AND deleted=0 AND (node_id IS NULL OR node_id<>?)", nodeId, sid, nodeId);
        syncSuite(sid);
    }

    private boolean recorded(String serial, long sid) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device WHERE device_code=? AND arm_id=? AND deleted=0", Integer.class, serial, sid);
        return n != null && n > 0;
    }

    /** 待确认（检测到但还没录入）的真机。 */
    public synchronized List<DeviceIntake.Candidate> pendingDevices() { return intake.pending(); }

    public boolean adbAvailable() { return locateAdb() != null; }

    /** 用户确认录入：把待确认设备写进平台；返回实际录入的数量（默认绑定到本机管理员 user 1）。 */
    public synchronized int acceptDevices(Collection<String> serials) {
        return acceptDevices(serials, 1L);
    }

    /**
     * 用户确认录入：把待确认设备写进平台并绑定到当前录入用户（mobile_device_org，否则非管理员在设备管理页看不到）。
     * 若待确认列表因扫描竞态已被清空，只要该设备仍在 adb 在线列表里（或已经录入过）也能完成录入/补齐绑定。
     */
    public synchronized int acceptDevices(Collection<String> serials, long userId) {
        String adb = locateAdb();
        if (adb == null) throw new IllegalStateException("没有找到 adb，请先在「运行环境」里安装 adb 后再录入设备");
        long sid = ensureLocalServer();
        int n = 0;
        Set<String> live = null;
        for (String serial : serials) {
            if (serial == null || !SERIAL.matcher(serial).matches()) continue;
            DeviceIntake.Candidate c = intake.accept(serial);
            if (c == null) {
                Long existingId = findDeviceId(serial, sid);
                if (existingId != null) {
                    bindDeviceToUser(existingId, userId);
                    n++;
                    continue;
                }
                if (live == null) {
                    live = new HashSet<>();
                    String out = run(6, adb, "devices", "-l");
                    if (out != null) for (AdbDevice d : parseDevices(out)) if ("device".equals(d.state())) live.add(d.serial());
                }
                if (!live.contains(serial)) continue;   // 设备已断开/未授权：不当作已录入
                AdbDevice d = new AdbDevice(serial, "device", Map.of());
                Map<String, String> info = details(adb, d);
                boolean lan = serial.contains(":");
                c = new DeviceIntake.Candidate(serial, info.get("name"), info.get("brand"), info.get("manufacturer"),
                        info.get("model"), info.get("android"), info.get("size"), info.get("battery"), lan, System.currentTimeMillis());
            }
            long deviceId = upsertOnline(adb, sid, new AdbDevice(serial, "device", Map.of()), c.info());
            bindDeviceToUser(deviceId, userId);
            Set<String> next = new HashSet<>(onlineSerials);
            next.add(serial);
            onlineSerials = Set.copyOf(next);
            n++;
        }
        if (n > 0) {
            jdbc.update("UPDATE mobile_device SET node_id=?, node_ip='127.0.0.1' WHERE arm_id=? AND deleted=0", nodeId, sid);
            syncSuite(sid);
        }
        return n;
    }

    private Long findDeviceId(String serial, long sid) {
        try {
            List<Long> ids = jdbc.queryForList("SELECT id FROM mobile_device WHERE device_code=? AND arm_id=? AND deleted=0 ORDER BY id LIMIT 1", Long.class, serial, sid);
            return ids.isEmpty() ? null : ids.get(0);
        } catch (Exception e) { return null; }
    }

    /** 设备录入后绑定到当前用户，保证设备管理页（非管理员按 mobile_device_org 收窄）能查到。 */
    private void bindDeviceToUser(long deviceId, long userId) {
        try {
            String uid = String.valueOf(userId);
            Integer exist = jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device_org WHERE device_id=? AND user_id=?", Integer.class, deviceId, uid);
            if (exist == null || exist == 0) {
                jdbc.update("INSERT INTO mobile_device_org (user_id, device_id, create_time, is_has_all, creator_id, updator_id, update_time, version, dept_id) "
                        + "VALUES (?,?,now(),0,?,?,now(),0,0)", uid, deviceId, uid, uid);
            }
        } catch (Exception e) {
            log.warn("绑定真机到用户失败（deviceId=" + deviceId + "，userId=" + userId + "）：" + e.getMessage());
        }
    }

    /** 用户拒绝录入：拔掉之前不再提示。 */
    public synchronized void ignoreDevices(Collection<String> serials) {
        for (String serial : serials) if (serial != null && SERIAL.matcher(serial).matches()) intake.ignore(serial);
    }

    /** 从平台移除后，重新插着也不立刻再弹窗（拔掉重插会重新询问）。 */
    public synchronized void ignoreDevice(String serial) {
        if (serial != null && SERIAL.matcher(serial).matches()) intake.ignore(serial);
    }

    private long upsertOnline(String adb, long sid, AdbDevice d, Map<String, String> known) {
        if (clusterDevices != null) { try { clusterDevices.hideShadowForLocalDevice(d.serial()); } catch (Exception ignored) { } }
        List<Map<String, Object>> ex = jdbc.queryForList("SELECT id, device_status, device_name FROM mobile_device WHERE device_code=? AND arm_id=? AND deleted=0", d.serial(), sid);
        long now = System.currentTimeMillis();
        boolean lan = d.serial().contains(":");
        if (ex.isEmpty()) {
            Map<String, String> info = known == null ? details(adb, d) : known;
            jdbc.update("INSERT INTO mobile_device (device_code, device_name, device_ip, device_idx, serial_number, brand, manufacturer, model, model_name, device_mode, device_category, device_aliases, "
                            + "system_version, resolution_ratio, battery, device_status, create_time, creator_id, deleted, is_real_phone, asset_source, arm_id, node_id, node_ip) "
                            + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?, 'ONLINE', now(), '1', 0, '1', ?, ?, ?, '127.0.0.1')",
                    d.serial(), info.get("name"), d.serial(), d.serial(), d.serial(), info.get("brand"), info.get("manufacturer"), info.get("model"), info.get("model"), info.get("model"),
                    category(info), info.get("name"),
                    info.get("android"), info.get("size"), info.get("battery"), lan ? "LOCAL_LAN" : "LOCAL_USB", sid, nodeId);
            lastDetailRefresh.put(d.serial(), now);
            log.info("已录入真机：" + d.serial() + "（" + info.get("name") + "）");
            if (clusterEvents != null) {
                try { clusterEvents.onLocalDeviceChanged(d.serial(), info.get("name"), "ONLINE", "device_added"); } catch (Exception ignored) { }
            }
            Long newId = findDeviceId(d.serial(), sid);
            return newId == null ? 0L : newId;
        } else {
            Object id = ex.get(0).get("id");
            boolean wasOffline = !"ONLINE".equals(ex.get(0).get("device_status"));
            jdbc.update("UPDATE mobile_device SET device_status='ONLINE', update_time=now() WHERE id=?", id);
            if (wasOffline) {
                log.info("设备重新上线：" + d.serial());
                if (clusterEvents != null) {
                    Object nm = ex.get(0).get("device_name");
                    try { clusterEvents.onLocalDeviceChanged(d.serial(), nm == null ? null : String.valueOf(nm), "ONLINE", "adb_connected"); } catch (Exception ignored) { }
                }
            }
            if (wasOffline || now - lastDetailRefresh.getOrDefault(d.serial(), 0L) > 60_000) {   // 电量等一分钟刷新一次
                Map<String, String> info = known == null ? details(adb, d) : known;
                jdbc.update("UPDATE mobile_device SET battery=?, resolution_ratio=COALESCE(?, resolution_ratio), system_version=COALESCE(?, system_version) WHERE id=?",
                        info.get("battery"), info.get("size"), info.get("android"), id);
                lastDetailRefresh.put(d.serial(), now);
            }
            return ((Number) id).longValue();
        }
    }

    private Map<String, String> details(String adb, AdbDevice d) {
        Map<String, String> m = new HashMap<>();
        String model = nz(shell(adb, d.serial(), "getprop", "ro.product.model"), d.attrs().get("model"));
        m.put("model", model);
        m.put("brand", nz(shell(adb, d.serial(), "getprop", "ro.product.brand"), null));
        m.put("manufacturer", nz(shell(adb, d.serial(), "getprop", "ro.product.manufacturer"), null));
        m.put("android", nz(shell(adb, d.serial(), "getprop", "ro.build.version.release"), null));
        m.put("name", model != null ? model : d.serial());
        m.put("size", parseWmSize(shell(adb, d.serial(), "wm", "size")));
        Integer b = parseBattery(shell(adb, d.serial(), "dumpsys", "battery"));
        m.put("battery", (b == null ? 100 : b) + "%");
        return m;
    }

    /** 「设备品牌型号」列：品牌 + 型号（品牌已含在型号里时不重复）。 */
    static String category(Map<String, String> info) {
        String brand = info.get("brand") == null ? "" : info.get("brand").trim();
        String model = info.get("model") == null ? "" : info.get("model").trim();
        if (brand.isEmpty()) return model;
        String b = brand.substring(0, 1).toUpperCase() + brand.substring(1);
        return model.toLowerCase().startsWith(brand.toLowerCase()) ? model : (b + " " + model).trim();
    }

    private static String nz(String s, String fallback) { return s == null || s.isBlank() ? fallback : s.trim(); }

    /** 投屏矩阵页按「设备分组」列设备：把本机设备放进一个固定的分组「本机设备」，并让分组里的设备状态跟随在线/离线。 */
    private void syncSuite(long sid) {
        List<Long> sids = jdbc.queryForList("SELECT id FROM social_mobile_suite WHERE suite_name=? AND deleted=0", Long.class, "本机设备");
        long suite;
        if (sids.isEmpty()) {
            jdbc.update("INSERT INTO social_mobile_suite (suite_idx, suite_name, amount, suite_type, suite_desc, create_time, update_time, creator_id, updator_id, version, deleted, dept_id) "
                    + "VALUES ((SELECT COALESCE(MAX(CAST(suite_idx AS SIGNED)),0)+10 FROM social_mobile_suite), '本机设备', 0, 'USER', 'USB 与局域网真机', now(), now(), '1', '1', 0, 0, 100)");
            suite = jdbc.queryForObject("SELECT id FROM social_mobile_suite WHERE suite_name='本机设备' AND deleted=0", Long.class);
        } else suite = sids.get(0);
        jdbc.update("INSERT INTO social_mobile_suite_org (suite_id, device_id, device_ip, device_idx, device_aliases, brand, device_state, sort_order, create_time, update_time, creator_id, updator_id, version, deleted, dept_id) "
                + "SELECT ?, d.id, d.device_ip, d.device_idx, d.device_aliases, d.brand, d.device_status, 0, now(), now(), '1', '1', 0, 0, 100 "
                + "FROM mobile_device d WHERE d.arm_id=? AND d.deleted=0 AND NOT EXISTS (SELECT 1 FROM social_mobile_suite_org o WHERE o.suite_id=? AND o.device_id=d.id AND o.deleted=0)", suite, sid, suite);
        jdbc.update("UPDATE social_mobile_suite_org SET device_state=(SELECT d.device_status FROM mobile_device d WHERE d.id=social_mobile_suite_org.device_id) "
                + "WHERE suite_id=? AND deleted=0 AND COALESCE(device_state, '') <> COALESCE((SELECT d.device_status FROM mobile_device d WHERE d.id=social_mobile_suite_org.device_id), '')", suite);
        jdbc.update("UPDATE social_mobile_suite SET amount=(SELECT COUNT(*) FROM social_mobile_suite_org o WHERE o.suite_id=? AND o.deleted=0) WHERE id=?", suite, suite);
    }

    private long ensureLocalServer() {
        if (serverId > 0) return serverId;
        List<Long> ids = jdbc.queryForList("SELECT id FROM mobile_arm_server WHERE arm_name=? AND deleted=0", Long.class, SERVER_NAME);
        if (ids.isEmpty()) {
            jdbc.update("INSERT INTO mobile_arm_server (arm_name, arm_state, address, create_time, chip_code, node_user, node_passwd, arm_port, arm_area, creator_id, description) "
                    + "VALUES (?, 'ONLINE', '127.0.0.1', now(), 'USB', '', '', '0', '本机', '1', 'Lite：USB 与局域网真机')", SERVER_NAME);
            ids = jdbc.queryForList("SELECT id FROM mobile_arm_server WHERE arm_name=? AND deleted=0", Long.class, SERVER_NAME);
        }
        serverId = ids.get(0);
        // 矩阵页按「芯片/节点」(mobile_arm_node) 列设备，所以本机再挂一个固定的节点，设备的 node_id 指向它
        List<Long> nids = jdbc.queryForList("SELECT id FROM mobile_arm_node WHERE arm_id=? AND deleted=0", Long.class, serverId);
        if (nids.isEmpty()) {
            jdbc.update("INSERT INTO mobile_arm_node (node_name, node_code, node_address, node_state, arm_id, create_time, creator_id) "
                    + "VALUES (?, 1, '127.0.0.1', 'ONLINE', ?, now(), '1')", SERVER_NAME, serverId);
            nids = jdbc.queryForList("SELECT id FROM mobile_arm_node WHERE arm_id=? AND deleted=0", Long.class, serverId);
        }
        nodeId = nids.get(0);
        return serverId;
    }
}
