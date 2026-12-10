package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Lite 直播：把「设备摄像头」变成可以远程喂画面的一路直播。
 *
 * <p>链路（与社媒前端的直播配置一致，只是服务从公司服务器搬到了这台电脑上）：
 * OBS（或任何 RTMP 推流工具）→ 本机内置流媒体服务（RTMP 收流、HTTP-FLV 拉流）→ 设备用
 * {@code dg av write -v rtmp://...} 把流拉进摄像头/麦克风；页面通过本服务代理的 HTTP-FLV 看预览。</p>
 *
 * <p>读写边界：预览与状态查询是只读的；{@code dg av write} / {@code dg av close} 以及 AV 插件安装升级
 * 都是对设备的写操作，前端必须先展示要执行的指令和参数、由用户确认后才会调用这里的方法
 * （项目硬约束：下发设备指令必须在界面上展示操作与参数并要求确认）。</p>
 *
 * <p>流媒体服务只在第一次用到时启动（约 30–50MB 内存），随应用退出一起关闭。</p>
 */
@Component
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteLiveService {
    private static final Log log = LogFactory.getLog(LiteLiveService.class);
    private static final SecureRandom RND = new SecureRandom();

    /** 推流码只允许这些字符：会拼进 adb shell 里的 rtmp 地址，必须严格校验 */
    private static final Pattern STREAM_KEY = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
    /** dg 的 JSON 输出：{"result": "suc"} */
    private static final Pattern DG_OK = Pattern.compile("\"result\"\\s*:\\s*\"?suc");
    /** 预览票据有效期：断线重连时还能用，不需要反复签发 */
    private static final long TICKET_TTL_MS = 30 * 60_000L;

    private final JdbcTemplate jdbc;
    private final LiteDeviceScreenService screen;
    private final LiteAdbDeviceService adbService;

    @Value("${callfans.home:${user.home}/.callfans}")
    private String home;
    @Value("${callfans.lite.live.enabled:true}")
    private boolean enabled;
    /** Node 运行时：桌面版由 Electron 主进程传 process.execPath（配合 ELECTRON_RUN_AS_NODE）；开发时可留空用 PATH 里的 node */
    @Value("${callfans.lite.live.node:}")
    private String node;
    /** 内置流媒体服务脚本（打包后在 Resources/backend/streaming-server/app.mjs） */
    @Value("${callfans.lite.live.script:}")
    private String script;
    @Value("${callfans.lite.live.rtmp-port:1935}")
    private int rtmpPortPref;
    @Value("${callfans.lite.live.api-port:3344}")
    private int apiPortPref;
    @Value("${callfans.lite.live.flv-port:8000}")
    private int flvPortPref;

    private Process process;
    private int rtmpPort;
    private int apiPort;
    private int flvPort;
    private volatile String lastError;
    private long lastAttemptAt;

    /** deviceId → 已下发的推流信息（只在内存里，重启即失效，状态以设备为准） */
    private record LiveSession(String streamKey, String rtmpUrl, long startedAt) { }

    private final Map<Long, LiveSession> sessions = new ConcurrentHashMap<>();
    /** 推流码 → {最近探测时间, 是否在推}，避免前端轮询时每次都去连流 */
    private final Map<String, long[]> probeCache = new ConcurrentHashMap<>();
    private record Ticket(String streamKey, long expiresAt) { }
    private final Map<String, Ticket> tickets = new ConcurrentHashMap<>();

    public LiteLiveService(JdbcTemplate jdbc, LiteDeviceScreenService screen, LiteAdbDeviceService adbService) {
        this.jdbc = jdbc;
        this.screen = screen;
        this.adbService = adbService;
    }

    // ------------------------------------------------------------------ 生命周期

    /**
     * 确保内置流媒体服务已经跑起来。
     *
     * @return 是否可用（不可用时 {@link #lastError} 里是原因）
     */
    private synchronized boolean ensureStarted() {
        if (!enabled) {
            lastError = "直播服务已关闭（callfans.lite.live.enabled=false）";
            return false;
        }
        if (process != null && process.isAlive() && health()) return true;
        // 拉起失败后 15 秒内不再重试，避免页面轮询把日志刷满
        long now = System.currentTimeMillis();
        if (lastError != null && now - lastAttemptAt < 15_000) return false;
        lastAttemptAt = now;
        try {
            if (process != null && process.isAlive()) process.destroy();
            spawn();
            lastError = null;
            return true;
        } catch (Exception e) {
            lastError = e.getMessage();
            log.warn("直播流服务启动失败：" + e.getMessage());
            return false;
        }
    }

    private void spawn() throws IOException, InterruptedException {
        Path scriptPath = scriptPath();
        Path logFile = Paths.get(home, "logs", "live-server.log");
        Files.createDirectories(logFile.getParent());
        // 端口被占用（比如别的程序开着 1935）时换一个空闲端口，前端从状态接口拿实际端口
        rtmpPort = freePort(rtmpPortPref);
        apiPort = freePort(apiPortPref);
        flvPort = freePort(flvPortPref);

        String nodeBin = node == null || node.isBlank() ? "node" : node;
        ProcessBuilder pb = new ProcessBuilder(nodeBin, scriptPath.toString());
        pb.environment().put("RTMP_PORT", String.valueOf(rtmpPort));
        pb.environment().put("HTTP_PORT", String.valueOf(apiPort));
        pb.environment().put("HTTP_FLV_PORT", String.valueOf(flvPort));
        // 桌面版走 Electron 自带的 Node（不需要用户另装 node）；普通 node 会忽略这个变量
        pb.environment().put("ELECTRON_RUN_AS_NODE", "1");
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));
        process = pb.start();
        log.info("直播流服务已启动：pid=" + process.pid() + " rtmp=" + rtmpPort + " api=" + apiPort + " flv=" + flvPort);

        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            if (!process.isAlive()) throw new IOException("直播流服务启动后立即退出，日志：" + logFile);
            if (health()) return;
            Thread.sleep(250);
        }
        process.destroy();
        throw new IOException("直播流服务 15 秒内没有就绪，日志：" + logFile);
    }

    private Path scriptPath() {
        String s = script;
        if (s == null || s.isBlank()) s = System.getenv("CALLFANS_LIVE_SCRIPT");
        if (s == null || s.isBlank()) s = Paths.get(home, "runtime", "live", "streaming-server.mjs").toString();
        Path p = Paths.get(s);
        if (!Files.isReadable(p)) throw new IllegalStateException("缺少直播流服务程序：" + p);
        return p;
    }

    private boolean health() {
        if (apiPort <= 0) return false;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:" + apiPort + "/live/status").openConnection();
            c.setConnectTimeout(400);
            c.setReadTimeout(800);
            int code = c.getResponseCode();
            c.disconnect();
            return code == 200;
        } catch (IOException e) {
            return false;
        }
    }

    @jakarta.annotation.PreDestroy
    void stop() {
        Process p = process;
        if (p == null) return;
        p.destroy();
        try {
            if (!p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------------ 状态

    /**
     * 单台设备的直播状态（只读）。
     *
     * @param requestedKey 页面上当前填写的推流码；有未结束的推流时以实际推流码为准，
     *                     否则用它生成「开始直播」指令，保证确认框展示的指令就是要下发的指令
     */
    public Map<String, Object> status(long deviceId, String requestedKey) {
        Map<String, Object> out = new LinkedHashMap<>();
        boolean ready = ensureStarted();

        Map<String, Object> server = new LinkedHashMap<>();
        server.put("ready", ready);
        if (ready) {
            String host = lanIp();
            server.put("host", host);
            server.put("rtmpPort", rtmpPort);
            server.put("flvPort", flvPort);
            server.put("rtmpBase", "rtmp://" + host + ":" + rtmpPort + "/live");
        } else {
            server.put("error", lastError == null ? "直播服务未就绪" : lastError);
        }
        out.put("server", server);

        String key = session(deviceId) != null ? session(deviceId).streamKey() : requestedKey(requestedKey, deviceId);
        Map<String, Object> device = new LinkedHashMap<>();
        try {
            LiteDeviceScreenService.Target tg = screen.serialOf(deviceId);
            device.put("target", tg.serial());
            device.put("available", true);
        } catch (RuntimeException e) {
            device.put("available", false);
            device.put("error", e.getMessage());
        }
        out.put("device", device);

        LiveSession s = session(deviceId);
        out.put("streamKey", key);
        out.put("pushing", s != null);                       // 本机是否给这台设备下发过推流
        out.put("publishing", ready && publishing(key));     // 流媒体服务是否真的收到了推流

        Map<String, Object> commands = new LinkedHashMap<>();
        if (ready) commands.put("start", startCommand(key, lanIp()));
        commands.put("stop", "dg av close");
        commands.put("installAv", "dg apt install plugin:av");
        commands.put("upgradeAv", "dg apt update plugin:av");
        out.put("commands", commands);
        out.put("obs", ready ? Map.of("server", "rtmp://" + lanIp() + ":" + rtmpPort + "/live", "key", key) : Map.of());
        return out;
    }

    private LiveSession session(long deviceId) {
        return sessions.get(deviceId);
    }

    /** 页面填写的推流码合法就用它，否则退回设备默认推流码（非法输入在真正开始时才报错）。 */
    private String requestedKey(String requestedKey, long deviceId) {
        try {
            return sanitizeKey(requestedKey);
        } catch (IllegalArgumentException e) {
            return defaultKey(deviceId);
        }
    }

    private String startCommand(String key, String host) {
        return "dg av write -v rtmp://" + host + ":" + rtmpPort + "/live/" + key;
    }

    // ------------------------------------------------------------------ 写操作（前端必须先确认）

    /** 让设备把 RTMP 流拉进摄像头：{@code dg av write -v <url>}（设备写操作，前端已确认）。 */
    public Map<String, Object> start(long deviceId, String streamKey) {
        String key = sanitizeKey(streamKey);
        if (!ensureStarted()) throw new IllegalStateException(lastError == null ? "直播服务未就绪" : lastError);
        LiteDeviceScreenService.Target tg = screen.serialOf(deviceId);
        String command = startCommand(key, lanIp());
        String out = shell(tg, command, 20);
        boolean ok = out != null && DG_OK.matcher(out).find();
        if (ok) {
            sessions.put(deviceId, new LiveSession(key, command.substring(command.indexOf("rtmp://")), System.currentTimeMillis()));
            probeCache.remove(key);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", ok);
        res.put("command", command);
        res.put("output", out == null ? "" : out.trim());
        res.put("message", ok ? "已下发开始直播指令" : "设备没有确认推流（" + oneLine(out) + "）");
        return res;
    }

    /** 停止设备推流：{@code dg av close}（设备写操作，前端已确认）。 */
    public Map<String, Object> stop(long deviceId) {
        LiteDeviceScreenService.Target tg = screen.serialOf(deviceId);
        String command = "dg av close";
        String out = shell(tg, command, 15);
        sessions.remove(deviceId);
        probeCache.clear();
        boolean ok = out != null && DG_OK.matcher(out).find();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", ok);
        res.put("command", command);
        res.put("output", out == null ? "" : out.trim());
        res.put("message", ok ? "已下发停止直播指令" : "设备没有确认停止（" + oneLine(out) + "）");
        return res;
    }

    /** 安装 / 升级设备上的 AV 插件（设备写操作，前端已确认）。op = install | upgrade。 */
    public Map<String, Object> avPlugin(long deviceId, String op) {
        LiteDeviceScreenService.Target tg = screen.serialOf(deviceId);
        boolean install = !"upgrade".equalsIgnoreCase(op);
        String command = install ? "dg apt install plugin:av" : "dg apt update plugin:av";
        String out = shell(tg, command, 180);
        String text = out == null ? "" : out;
        boolean ok = install
                ? text.contains("installed!") || DG_OK.matcher(text).find()
                : !text.contains("Error") && (text.contains("suc") || text.contains("Success"));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", ok);
        res.put("command", command);
        res.put("output", text.trim());
        res.put("message", ok ? "AV 插件操作完成" : "AV 插件操作失败（" + oneLine(text) + "）");
        return res;
    }

    // ------------------------------------------------------------------ 预览

    /** 签发一个预览票据：页面把它拼进 &lt;video&gt; 地址，媒体请求带不上登录头，所以用票据代替。 */
    public String issuePreviewTicket(long deviceId, String streamKey) {
        // 先确认设备存在/可用，早点把错误返回给前端
        screen.serialOf(deviceId);
        String key = sanitizeKey(streamKey);
        byte[] b = new byte[24];
        RND.nextBytes(b);
        String id = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        long now = System.currentTimeMillis();
        tickets.values().removeIf(t -> t.expiresAt() < now);
        tickets.put(id, new Ticket(key, now + TICKET_TTL_MS));
        return id;
    }

    /** 握手时校验预览票据；有效返回推流码，无效返回 null。票据不一次性作废，断线重连还能用。 */
    public String resolvePreviewTicket(String ticket) {
        if (ticket == null) return null;
        Ticket t = tickets.get(ticket);
        if (t == null) return null;
        if (t.expiresAt() < System.currentTimeMillis()) {
            tickets.remove(ticket);
            return null;
        }
        return t.streamKey();
    }

    /**
     * 把内置流媒体服务的 HTTP-FLV 原样转给 WebSocket（页面里 flv.js 用 ws 地址直播播放）。
     * 只读：只拉流，不碰设备。运行在独立线程里，连接断开就结束。
     */
    public void pumpFlv(String streamKey, org.springframework.web.socket.WebSocketSession ws) {
        Thread t = new Thread(() -> {
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress("127.0.0.1", flvPort), 1500);
                s.setSoTimeout(10_000);
                OutputStream o = s.getOutputStream();
                o.write(("GET /live/" + streamKey + ".flv HTTP/1.0\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                o.flush();
                InputStream in = s.getInputStream();
                if (!skipHeaders(in)) {
                    log.info("预览拉流失败：流不存在（" + streamKey + "）");
                    return;
                }
                // 5 秒没有数据也要回头看一眼页面还在不在，避免没人看时线程一直挂着
                s.setSoTimeout(5000);
                byte[] buf = new byte[32 * 1024];
                while (!Thread.currentThread().isInterrupted() && ws.isOpen()) {
                    int n;
                    try {
                        n = in.read(buf);
                    } catch (java.net.SocketTimeoutException e) {
                        continue;
                    }
                    if (n <= 0) break;
                    byte[] chunk = new byte[n];
                    System.arraycopy(buf, 0, chunk, 0, n);
                    ws.sendMessage(new org.springframework.web.socket.BinaryMessage(chunk));
                }
            } catch (IOException e) {
                log.debug("预览连接结束：" + e.getMessage());
            } finally {
                try {
                    ws.close();
                } catch (IOException ignored) {
                    // 已经关了
                }
            }
        }, "lite-live-flv-" + ws.getId());
        t.setDaemon(true);
        t.start();
    }

    /** 跳过上游 HTTP 应答头；只接受 200。 */
    private static boolean skipHeaders(InputStream in) throws IOException {
        StringBuilder head = new StringBuilder();
        int match = 0;
        while (head.length() < 8192) {
            int c = in.read();
            if (c < 0) return false;
            head.append((char) c);
            // 找 \r\n\r\n
            match = (c == '\r' && (match == 0 || match == 2)) ? match + 1
                    : (c == '\n' && (match == 1 || match == 3)) ? match + 1 : 0;
            if (match == 4) break;
        }
        if (head.length() >= 8192) return false;
        String first = head.substring(0, Math.min(head.length(), 32));
        return first.startsWith("HTTP/") && first.contains(" 200");
    }

    // ------------------------------------------------------------------ 探测 / 工具

    /** 流媒体服务现在有没有收到这个推流码（读 4KB 左右 FLV 数据即算在推）。 */
    private boolean publishing(String key) {
        long now = System.currentTimeMillis();
        long[] c = probeCache.get(key);
        if (c != null && now - c[0] < 1500) return c[1] == 1;
        boolean live = probeFlv(key);
        probeCache.put(key, new long[]{now, live ? 1 : 0});
        return live;
    }

    private boolean probeFlv(String key) {
        if (flvPort <= 0) return false;
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", flvPort), 500);
            s.setSoTimeout(1200);
            OutputStream o = s.getOutputStream();
            o.write(("GET /live/" + key + ".flv HTTP/1.0\r\nHost: 127.0.0.1\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            o.flush();
            InputStream in = s.getInputStream();
            if (!skipHeaders(in)) return false;
            byte[] buf = new byte[4096];
            int total = 0;
            try {
                int n;
                while (total < 2048 && (n = in.read(buf)) > 0) total += n;
            } catch (IOException ignored) {
                // 超时 / 断开：已经读到多少算多少
            }
            return total >= 2048;
        } catch (IOException e) {
            return false;
        }
    }

    private String shell(LiteDeviceScreenService.Target tg, String command, int timeoutSec) {
        String adb = adbService.locateAdb();
        if (adb == null) throw new LiteDeviceScreenService.DeviceUnavailable("还没有可用的 adb（正在下载或下载失败，见日志）");
        return adbService.run(timeoutSec, tg.dedicated(), adb, "-s", tg.serial(), "shell", command);
    }

    static String sanitizeKey(String key) {
        String k = key == null ? "" : key.trim();
        if (!STREAM_KEY.matcher(k).matches())
            throw new IllegalArgumentException("推流码只能包含字母、数字、下划线和短横线（1–64 位）");
        return k;
    }

    /** 默认推流码：设备编码（去掉不合法字符），没有就用 dev+设备 ID。 */
    private String defaultKey(long deviceId) {
        String code = null;
        try {
            List<String> r = jdbc.queryForList("SELECT device_code FROM mobile_device WHERE id=? AND deleted=0", String.class, deviceId);
            if (!r.isEmpty()) code = r.get(0);
        } catch (RuntimeException ignored) {
            // 查不到就用 ID
        }
        String cleaned = code == null ? "" : code.replaceAll("[^A-Za-z0-9_-]", "");
        return cleaned.isEmpty() ? "dev" + deviceId : cleaned;
    }

    /** 本机局域网 IP：跳过回环、虚拟网卡，优先常见内网网段。 */
    public String lanIp() {
        List<String> candidates = new ArrayList<>();
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp() || nif.isLoopback() || nif.isVirtual()) continue;
                String name = nif.getName().toLowerCase();
                if (name.startsWith("utun") || name.startsWith("bridge") || name.startsWith("vmnet")
                        || name.startsWith("docker") || name.startsWith("llw") || name.startsWith("awdl")) continue;
                for (InetAddress a : Collections.list(nif.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress() && a.isSiteLocalAddress())
                        candidates.add(a.getHostAddress());
                }
            }
        } catch (Exception e) {
            log.warn("读取本机 IP 失败：" + e.getMessage());
        }
        return candidates.isEmpty() ? "127.0.0.1" : candidates.get(0);
    }

    private static int freePort(int prefer) {
        if (portFree(prefer)) return prefer;
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException("没有可用的本地端口：" + e.getMessage());
        }
    }

    private static boolean portFree(int p) {
        try (ServerSocket s = new ServerSocket()) {
            s.setReuseAddress(false);
            s.bind(new InetSocketAddress("0.0.0.0", p));
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static String oneLine(String s) {
        if (s == null || s.isBlank()) return "无输出";
        String t = s.replace('\n', ' ').replace('\r', ' ').trim();
        return t.length() > 160 ? t.substring(0, 160) + "…" : t;
    }
}