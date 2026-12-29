package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;

/**
 * Lite 真机投屏与控制：画面用 {@code adb exec-out screencap -p} 轮询（约 3–8 帧/秒，取决于手机），操作用 {@code adb shell input}。
 * 正式版计划换成 scrcpy 视频流以获得 30–60 帧/秒；这里先保证「看得到、点得动」。
 * <ul>
 *   <li>只接受 mobile_device 里存在、属于本机（LOCAL_USB / LOCAL_LAN）且序列号合规的设备；</li>
 *   <li>同一台设备的截图串行执行，多个窗口同时看时共用 250ms 内的最近一帧；</li>
 *   <li>所有数值参数先校验为整数，文本输入只放行安全字符，命令以参数数组调用，不经本机 shell
 *       （但 adb shell 会把参数拼成一条设备端命令，所以文本必须过白名单）。</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteDeviceScreenService {
    private static final Log log = LogFactory.getLog(LiteDeviceScreenService.class);
    static final Map<String, Integer> KEYS = Map.ofEntries(
            Map.entry("BACK", 4), Map.entry("HOME", 3), Map.entry("RECENTS", 187), Map.entry("POWER", 26),
            Map.entry("VOLUME_UP", 24), Map.entry("VOLUME_DOWN", 25), Map.entry("ENTER", 66), Map.entry("DEL", 67),
            Map.entry("MENU", 82), Map.entry("WAKEUP", 224), Map.entry("TAB", 61), Map.entry("FORWARD_DEL", 112),
            Map.entry("DPAD_UP", 19), Map.entry("DPAD_DOWN", 20), Map.entry("DPAD_LEFT", 21), Map.entry("DPAD_RIGHT", 22),
            Map.entry("MOVE_HOME", 122), Map.entry("MOVE_END", 123), Map.entry("PAGE_UP", 92), Map.entry("PAGE_DOWN", 93));

    /** adb 目标：dedicated=true 表示要用 Lite 专用的 adb server（ARM 服务器上的网络设备）。 */
    record Target(String serial, boolean dedicated) { }

    public record Frame(byte[] jpeg, int nativeWidth, int nativeHeight, long at) { }
    public static class DeviceUnavailable extends RuntimeException { public DeviceUnavailable(String m) { super(m); } }

    private final JdbcTemplate jdbc;
    private final LiteAdbDeviceService adbService;
    private final Map<String, ReentrantLock> locks = new ConcurrentHashMap<>();
    private final Map<String, Frame> last = new ConcurrentHashMap<>();
    private final Set<String> noGzipRaw = ConcurrentHashMap.newKeySet();

    public LiteDeviceScreenService(JdbcTemplate jdbc, LiteAdbDeviceService adbService) {
        this.jdbc = jdbc;
        this.adbService = adbService;
    }

    // ------------------------------------------------------------------ 设备解析

    private static final Pattern IPV4 = Pattern.compile("^(\\d{1,3}\\.){3}\\d{1,3}$");
    /** 连接失败后 15 秒内不再重试，避免离线设备被前端每 2 秒轮询一次、每次都卡住 6 秒。 */
    private final Map<String, Long> connectFailedAt = new ConcurrentHashMap<>();
    private final Map<String, String> connectFailedMsg = new ConcurrentHashMap<>();
    private final Map<String, Long> connectedAt = new ConcurrentHashMap<>();

    /** deviceId → adb 目标（序列号或 ip:port）；设备不可用则抛 DeviceUnavailable。 */
    Target serialOf(long deviceId) {
        List<Map<String, Object>> r = jdbc.queryForList(
                "SELECT d.device_code, d.device_status, d.asset_source, d.device_ip, d.device_port, s.chip_code "
                        + "FROM mobile_device d LEFT JOIN mobile_arm_server s ON s.id = d.arm_id WHERE d.id=? AND d.deleted=0", deviceId);
        if (r.isEmpty()) {
            // 集群远端设备虚拟引用：只对 WiFi（ip:port）直连场景在本机直接投屏/截图；USB 远端设备由代理过滤器转发给归属节点
            try {
                List<Map<String, Object>> refs = jdbc.queryForList(
                        "SELECT device_key, connection_type FROM lite_cluster_device_ref WHERE id=?", deviceId);
                if (!refs.isEmpty()) {
                    String key = String.valueOf(refs.get(0).get("device_key")).trim();
                    String type = String.valueOf(refs.get(0).get("connection_type"));
                    int c = key.lastIndexOf(':');
                    if ("wifi".equalsIgnoreCase(type) && c > 0 && IPV4.matcher(key.substring(0, c)).matches() && key.substring(c + 1).matches("\\d{1,5}")) {
                        int port = Integer.parseInt(key.substring(c + 1));
                        if (port >= 1 && port <= 65535) return new Target(key, false);
                    }
                }
            } catch (Exception ignored) { }
            throw new DeviceUnavailable("设备不存在");
        }
        Map<String, Object> d = r.get(0);
        String src = String.valueOf(d.get("asset_source"));
        String chip = String.valueOf(d.get("chip_code"));
        if ("CLUSTER_SHARED".equalsIgnoreCase(src)) {
            // 集群共享设备：USB 设备应由 ClusterDeviceProxyFilter 代理到归属节点；
            // 这里是 WiFi 直连放行后的本机 adb 直连，用设备 key（ip:port）作为序列号。
            if (!"ONLINE".equalsIgnoreCase(String.valueOf(d.get("device_status")))) throw new DeviceUnavailable("设备离线");
            String key = String.valueOf(d.get("device_code")).trim();
            int c = key.lastIndexOf(':');
            if (c > 0 && IPV4.matcher(key.substring(0, c)).matches() && key.substring(c + 1).matches("\\d{1,5}")) {
                int port = Integer.parseInt(key.substring(c + 1));
                if (port >= 1 && port <= 65535) return new Target(key, false);
            }
            throw new DeviceUnavailable("共享设备由归属节点执行该操作");
        }
        if ("CLOUD_PHONE".equalsIgnoreCase(chip)) throw new DeviceUnavailable("云机使用 WebRTC 投屏，不走 adb");
        if ("LOCAL_USB".equals(src) || "LOCAL_LAN".equals(src)) {
            if (!"ONLINE".equals(d.get("device_status"))) throw new DeviceUnavailable("设备离线");
            String serial = String.valueOf(d.get("device_code"));
            if (!LiteAdbDeviceService.SERIAL.matcher(serial).matches()) throw new DeviceUnavailable("设备序列号不合规");
            return new Target(serial, false);
        }
        // 其余设备（ARM 服务器上的真机/容器）：和平台一贯的做法一样，直接 adb connect <设备IP>:<adb 端口，默认 5555>
        String ip = String.valueOf(d.get("device_ip")).trim();
        String port = d.get("device_port") == null || String.valueOf(d.get("device_port")).isBlank() ? "5555" : String.valueOf(d.get("device_port")).trim();
        if (!IPV4.matcher(ip).matches() || !port.matches("\\d{1,5}") || Integer.parseInt(port) < 1 || Integer.parseInt(port) > 65535)
            throw new DeviceUnavailable("设备没有可用的 IP / adb 端口");
        String target = ip + ":" + port;
        ensureConnected(target);
        return new Target(target, true);
    }

    /** 保证 adb server 里有这个网络设备：没有就 adb connect（6 秒超时），失败后短时间内直接返回上次的错误。 */
    private void ensureConnected(String target) {
        Long okAt = connectedAt.get(target);
        if (okAt != null && System.currentTimeMillis() - okAt < 20_000) return;       // 20 秒内确认过，不重复查
        Long failed = connectFailedAt.get(target);
        if (failed != null && System.currentTimeMillis() - failed < 15_000) throw new DeviceUnavailable(connectFailedMsg.getOrDefault(target, "连接失败"));
        ReentrantLock lock = locks.computeIfAbsent("connect|" + target, k -> new ReentrantLock());
        lock.lock();
        try {
            okAt = connectedAt.get(target);
            if (okAt != null && System.currentTimeMillis() - okAt < 20_000) return;
            String adb = adb();
            String list = adbService.run(5, true, adb, "devices");
            if (list != null && LiteAdbDeviceService.parseDevices(list).stream().anyMatch(x -> x.serial().equals(target) && "device".equals(x.state()))) {
                connectedAt.put(target, System.currentTimeMillis());
                return;
            }
            String out = adbService.run(7, true, adb, "connect", target);
            boolean ok = out != null && (out.contains("connected to") || out.contains("already connected")) && !out.contains("failed") && !out.contains("cannot");
            if (!ok) {
                String msg = out == null ? "连接 " + target + " 超时：请确认电脑能访问该设备所在网络（公司内网需要连 VPN）" : "无法连接 " + target + "：" + out.trim().replace('\n', ' ');
                connectFailedAt.put(target, System.currentTimeMillis());
                connectFailedMsg.put(target, msg);
                log.warn(msg);
                throw new DeviceUnavailable(msg);
            }
            connectFailedAt.remove(target);
            connectedAt.put(target, System.currentTimeMillis());
            log.info("已 adb connect：" + target);
        } finally {
            lock.unlock();
        }
    }

    private String adb() {
        String a = adbService.locateAdb();
        if (a == null) throw new DeviceUnavailable("还没有可用的 adb（正在下载或下载失败，见日志）");
        return a;
    }

    /** 只读设备序列号（不检查在线、不发起 adb connect），用于诊断/恢复时定位设备。 */
    public String serialRecord(long deviceId) {
        try {
            List<Map<String, Object>> r = jdbc.queryForList(
                    "SELECT device_code FROM mobile_device WHERE id=? AND deleted=0", deviceId);
            if (!r.isEmpty() && r.get(0).get("device_code") != null) return String.valueOf(r.get(0).get("device_code")).trim();
        } catch (Exception ignored) { }
        return "";
    }

    /** AI 恢复投屏时清理连接失败缓存与截图缓存，让下一次取流重新连接设备。 */
    public void resetRuntimeCache(String serial) {
        connectedAt.clear();
        connectFailedAt.clear();
        connectFailedMsg.clear();
        if (serial == null || serial.isBlank()) last.clear();
        else last.keySet().removeIf(k -> k.startsWith(serial + "|"));
    }

    // ------------------------------------------------------------------ 画面

    /** 取一帧（JPEG，宽度缩放到 maxWidth，0 表示不缩放）。 */
    public Frame screen(long deviceId, int maxWidth, int quality) {
        Target tg = serialOf(deviceId);
        String serial = tg.serial();
        String cacheKey = serial + "|" + maxWidth + "|" + quality;
        Frame c = last.get(cacheKey);
        if (c != null && System.currentTimeMillis() - c.at() < 250) return c;
        ReentrantLock lock = locks.computeIfAbsent(serial, k -> new ReentrantLock());
        try {
            if (!lock.tryLock(8, TimeUnit.SECONDS)) throw new DeviceUnavailable("设备繁忙");
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new DeviceUnavailable("已中断"); }
        try {
            c = last.get(cacheKey);
            if (c != null && System.currentTimeMillis() - c.at() < 250) return c;
            int port = tg.dedicated() ? adbService.dedicatedPort() : 0;
            Frame f = null;
            if (!noGzipRaw.contains(serial)) {
                // 快速路径：设备端 screencap 输出原始像素并 gzip（比设备端编码 PNG 快近一倍）；任何一步不对就记下这台设备、以后直接用 PNG
                try {
                    byte[] gz = runBinary(10, port, adb(), "-s", serial, "exec-out", "screencap | gzip -1");
                    if (gz != null && gz.length > 100) f = encodeRaw(new java.util.zip.GZIPInputStream(new ByteArrayInputStream(gz)).readAllBytes(), maxWidth, quality);
                } catch (IOException | RuntimeException e) {
                    log.info("设备 " + serial + " 不支持 gzip 原始截图，改用 PNG：" + e.getMessage());
                }
                if (f == null) noGzipRaw.add(serial);
            }
            if (f == null) {
                byte[] png = runBinary(10, port, adb(), "-s", serial, "exec-out", "screencap", "-p");
                if (png == null || png.length < 100) throw new DeviceUnavailable("截图失败（设备可能息屏或已断开）");
                f = encode(png, maxWidth, quality);
            }
            last.put(cacheKey, f);
            return f;
        } catch (IOException e) {
            throw new DeviceUnavailable("截图解码失败：" + e.getMessage());
        } finally {
            lock.unlock();
        }
    }

    static Frame encode(byte[] png, int maxWidth, int quality) throws IOException {
        BufferedImage src = ImageIO.read(new ByteArrayInputStream(png));
        if (src == null) throw new IOException("不是有效的 PNG");
        return scaleAndEncode(src, src.getWidth(), src.getHeight(), maxWidth, quality);
    }

    private static Frame scaleAndEncode(BufferedImage src, int w, int h, int maxWidth, int quality) throws IOException {
        BufferedImage out = src;
        int tw = w, th = h;
        if (maxWidth > 0 && w > maxWidth) {
            tw = maxWidth; th = Math.max(1, (int) Math.round((double) h * maxWidth / w));
            out = new BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, tw, th, null);
            g.dispose();
        } else if (src.getType() != BufferedImage.TYPE_INT_RGB) {
            out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.drawImage(src, 0, 0, null);
            g.dispose();
        }
        ImageWriter wr = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam p = wr.getDefaultWriteParam();
        p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        p.setCompressionQuality(Math.max(0.2f, Math.min(0.95f, quality / 100f)));
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream mo = new MemoryCacheImageOutputStream(bo)) {
            wr.setOutput(mo);
            wr.write(null, new IIOImage(out, null, null), p);
        } finally { wr.dispose(); }
        return new Frame(bo.toByteArray(), w, h, System.currentTimeMillis());
    }

    /** 解析 {@code screencap} 的原始输出：小端 int32 的 宽、高、像素格式（Android 14+ 多一个色彩空间字段），后面是 RGBA8888 像素。 */
    static Frame encodeRaw(byte[] raw, int maxWidth, int quality) throws IOException {
        if (raw.length < 16) throw new IOException("原始截图太短");
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(raw).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        int w = b.getInt(0), h = b.getInt(4), fmt = b.getInt(8);
        if (w <= 0 || h <= 0 || w > 8192 || h > 8192 || fmt != 1) throw new IOException("不支持的原始截图格式：" + w + "x" + h + " fmt=" + fmt);
        long px = (long) w * h * 4;
        int off = raw.length == 12 + px ? 12 : raw.length == 16 + px ? 16 : -1;
        if (off < 0) throw new IOException("原始截图长度与分辨率不符");
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            int o = off + y * w * 4;
            for (int x = 0; x < w; x++, o += 4)
                row[x] = ((raw[o] & 0xff) << 16) | ((raw[o + 1] & 0xff) << 8) | (raw[o + 2] & 0xff);
            img.setRGB(0, y, w, 1, row, 0, w);
        }
        return scaleAndEncode(img, w, h, maxWidth, quality);
    }

    // ------------------------------------------------------------------ 操作

    /** 构造设备端 input 命令（纯函数，便于测试）。非法参数抛 IllegalArgumentException。 */
    static List<String> buildInput(String type, Map<String, Object> a) {
        List<String> c = new ArrayList<>(List.of("input"));
        switch (type == null ? "" : type) {
            case "tap" -> { c.addAll(List.of("tap", num(a, "x"), num(a, "y"))); }
            case "swipe" -> {
                String dur = a.get("duration") == null ? "300" : num(a, "duration");
                if (Integer.parseInt(dur) > 10000) throw new IllegalArgumentException("duration 过大");
                c.addAll(List.of("swipe", num(a, "x"), num(a, "y"), num(a, "x2"), num(a, "y2"), dur));
            }
            case "longpress" -> { String x = num(a, "x"), y = num(a, "y"); c.addAll(List.of("swipe", x, y, x, y, "800")); }
            case "key" -> {
                Integer code = KEYS.get(String.valueOf(a.get("key")).toUpperCase());
                if (code == null) throw new IllegalArgumentException("不支持的按键：" + a.get("key"));
                c.addAll(List.of("keyevent", String.valueOf(code)));
            }
            case "text" -> {
                String t = String.valueOf(a.get("text"));
                if (t.isEmpty() || t.length() > 200) throw new IllegalArgumentException("文本长度需在 1–200 之间");
                if (!t.matches("[A-Za-z0-9 .,@_\\-]+")) throw new IllegalArgumentException("目前只支持英文字母、数字和 . , @ _ - 与空格（中文输入需要输入法支持，暂未实现）");
                c.addAll(List.of("text", t.replace(" ", "%s")));
            }
            default -> throw new IllegalArgumentException("不支持的操作类型：" + type);
        }
        return c;
    }

    private static String num(Map<String, Object> a, String k) {
        Object v = a.get(k);
        if (!(v instanceof Number n)) throw new IllegalArgumentException("缺少数字参数 " + k);
        int i = n.intValue();
        if (i < 0 || i > 20000) throw new IllegalArgumentException("参数 " + k + " 超出范围");
        return String.valueOf(i);
    }

    public void input(long deviceId, String type, Map<String, Object> args) {
        Target tg = serialOf(deviceId);
        String serial = tg.serial();
        List<String> cmd = new ArrayList<>(List.of(adb(), "-s", serial, "shell"));
        cmd.addAll(buildInput(type, args));
        String out = adbService.run(8, tg.dedicated(), cmd.toArray(new String[0]));
        if (out == null) throw new DeviceUnavailable("操作超时或设备已断开");
        if (!out.isBlank()) log.debug("input 输出：" + out.trim());
        last.keySet().removeIf(k -> k.startsWith(serial + "|"));     // 操作后丢弃缓存帧，下一帧要反映结果
    }

    // ------------------------------------------------------------------ 进程

    private static byte[] runBinary(int timeoutSec, int dedicatedPort, String... args) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.DISCARD);
        if (dedicatedPort > 0) pb.environment().put("ANDROID_ADB_SERVER_PORT", String.valueOf(dedicatedPort));
        Process p = pb.start();
        try {
            byte[] out = p.getInputStream().readAllBytes();
            if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) { p.destroyForcibly(); return null; }
            return out;
        } catch (InterruptedException e) {
            p.destroyForcibly(); Thread.currentThread().interrupt(); return null;
        }
    }
}
