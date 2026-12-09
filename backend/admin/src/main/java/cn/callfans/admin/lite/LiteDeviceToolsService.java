package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 设备工具：原来社媒前端的 WebAdb 组件通过浏览器里的 adb WebSocket 下发这些 shell 命令；Lite 没有那条通道，
 * 所以由后端用 adb 执行（只接受白名单操作，参数严格校验）。包含：旋转/分辨率/清理后台/截图到相册/系统设置/打开网址/启动应用、
 * 文件管理（列目录/下载/上传/新建文件夹/删除/重命名）、已安装应用列表、安装 APK。
 */
@Service
public class LiteDeviceToolsService {
    private static final Log log = LogFactory.getLog(LiteDeviceToolsService.class);

    private final LiteDeviceScreenService screen;
    private final LiteAdbDeviceService adbService;

    public LiteDeviceToolsService(LiteDeviceScreenService screen, LiteAdbDeviceService adbService) {
        this.screen = screen;
        this.adbService = adbService;
    }

    public static class BadRequest extends RuntimeException { public BadRequest(String m) { super(m); } }

    // ------------------------------------------------------------------ 公共

    private String adb() {
        String a = adbService.locateAdb();
        if (a == null) throw new LiteDeviceScreenService.DeviceUnavailable("还没有可用的 adb（正在下载或下载失败，见日志）");
        return a;
    }

    /** shell 单引号转义 */
    static String q(String s) { return "'" + s.replace("'", "'\\''") + "'"; }

    private String shell(long deviceId, int timeoutSec, String command) {
        LiteDeviceScreenService.Target tg = screen.serialOf(deviceId);
        String out = adbService.run(timeoutSec, tg.dedicated(), adb(), "-s", tg.serial(), "shell", command);
        if (out == null) throw new LiteDeviceScreenService.DeviceUnavailable("操作超时或设备已断开");
        return out;
    }

    // ------------------------------------------------------------------ 即时操作

    private static final Pattern SIZE = Pattern.compile("^(\\d{3,4})x(\\d{3,4})$");
    private static final Pattern PKG = Pattern.compile("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$");
    private static final Pattern URL = Pattern.compile("^https?://[A-Za-z0-9._~:/?#\\[\\]@!$&'()*+,;=%-]{1,500}$");
    /** dumpsys activity recents 里的一条任务：realActivity={包名/Activity} */
    private static final Pattern RECENT_PKG = Pattern.compile("realActivity=\\{([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)/");

    public String action(long deviceId, String op, Map<String, Object> a) {
        switch (op == null ? "" : op) {
            case "rotate" -> { return rotate(deviceId); }
            case "rotate_reset" -> {
                shell(deviceId, 10, "wm fixed-to-user-rotation default >/dev/null 2>&1; settings put system accelerometer_rotation 1");
                return "已恢复系统自动旋转";
            }
            case "size" -> {
                Matcher m = SIZE.matcher(String.valueOf(a.get("size")));
                if (!m.matches()) throw new BadRequest("分辨率格式应为 宽x高，例如 1080x1920");
                int w = Integer.parseInt(m.group(1)), h = Integer.parseInt(m.group(2));
                if (w < 320 || h < 320 || w > 4000 || h > 4000) throw new BadRequest("分辨率超出范围（320–4000）");
                shell(deviceId, 8, "wm size " + w + "x" + h);
                return "分辨率已改为 " + w + "x" + h;
            }
            case "size_reset" -> { shell(deviceId, 8, "wm size reset"); return "分辨率已恢复"; }
            case "clear_tasks" -> { return clearTasks(deviceId); }
            case "screenshot_album" -> {
                String name = System.currentTimeMillis() + "-" + new Random().nextInt(100000) + ".png";
                String p = "/sdcard/Pictures/Screenshots/" + name;
                shell(deviceId, 20, "mkdir -p /sdcard/Pictures/Screenshots; screencap -p " + p
                        + "; am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://" + p + " >/dev/null 2>&1");
                return "已截图到设备相册：" + p;
            }
            case "settings" -> { shell(deviceId, 8, "am start -a android.settings.SETTINGS"); return "已打开系统设置"; }
            case "go_url" -> {
                String url = String.valueOf(a.get("url"));
                if (!URL.matcher(url).matches()) throw new BadRequest("网址必须以 http:// 或 https:// 开头，且不含空白和非法字符");
                shell(deviceId, 8, "am start -a android.intent.action.VIEW -d " + q(url));
                return "已在设备上打开网址";
            }
            case "open_app" -> {
                String pkg = String.valueOf(a.get("package"));
                if (!PKG.matcher(pkg).matches() || pkg.length() > 200) throw new BadRequest("应用包名不合法");
                String out = shell(deviceId, 10, "monkey -p " + pkg + " -c android.intent.category.LAUNCHER 1");
                if (out.contains("No activities found")) throw new BadRequest("这个应用没有可启动的界面");
                return "已启动 " + pkg;
            }
            case "reboot_adb" -> {          // 仅本机 USB / 局域网真机：没有 AIBOX 节点接口，用 adb reboot
                LiteDeviceScreenService.Target tg = screen.serialOf(deviceId);
                adbService.run(10, tg.dedicated(), adb(), "-s", tg.serial(), "reboot");
                return "已发送重启指令";
            }
            default -> throw new BadRequest("不支持的操作：" + op);
        }
    }

    // ------------------------------------------------------------------ 旋转 / 清理后台

    /**
     * 旋转一档。只写 user_rotation 对桌面、部分游戏等「固定方向」的应用无效（设置值变了但画面不动），
     * 所以每次都先打开系统级「固定按用户旋转出图」（wm fixed-to-user-rotation，Android 12+）再锁定方向；
     * 老系统没有这个命令时它只是报错，忽略即可。恢复系统自动旋转由 rotate_reset 负责。
     * 改完再看一次实际画面尺寸：横竖没变就明确报错，不返回假的成功提示
     * （0°↔180°、90°↔270° 尺寸相同，光看尺寸区分不了，按设置值汇报）。
     */
    private String rotate(long deviceId) {
        String cur = shell(deviceId, 8, "settings get system user_rotation").trim();
        int n = cur.matches("[0-3]") ? (Integer.parseInt(cur) + 1) % 4 : 1;
        int[] base = baseSize(shell(deviceId, 8, "wm size"));
        shell(deviceId, 12, "wm fixed-to-user-rotation enabled >/dev/null 2>&1; "
                + "settings put system accelerometer_rotation 0; settings put system user_rotation " + n
                + "; wm user-rotation lock " + n + " >/dev/null 2>&1");
        if (!matches(base, screenSize(deviceId), n)) {
            throw new LiteDeviceScreenService.DeviceUnavailable("设备没有旋转：当前页面锁定了方向，请先回到桌面或支持横屏的应用再试");
        }
        return "已旋转到 " + n * 90 + "°";
    }

    /** 清理后台：把「最近任务」里的用户应用 force-stop 掉再回桌面（am kill-all 在 Android 12+ 基本杀不掉东西）。 */
    private String clearTasks(long deviceId) {
        Set<String> userApps = packages(shell(deviceId, 20, "pm list packages -3"));
        Set<String> kill = new LinkedHashSet<>();
        Matcher m = RECENT_PKG.matcher(shell(deviceId, 15, "dumpsys activity recents"));
        while (m.find()) {
            String pkg = m.group(1);
            // 自动化代理（Appium 等）是平台任务在用的，不当作要清理的「后台应用」
            if (userApps.contains(pkg) && PKG.matcher(pkg).matches() && !pkg.startsWith("io.appium.")) kill.add(pkg);
        }
        for (String pkg : kill) shell(deviceId, 10, "am force-stop " + pkg);
        shell(deviceId, 8, "input keyevent 3");
        return kill.isEmpty() ? "已清理后台并回到桌面" : "已清理 " + kill.size() + " 个后台应用并回到桌面";
    }

    /** pm list packages 输出 → 包名集合（保持原顺序）。 */
    static Set<String> packages(String pmOut) {
        Set<String> out = new LinkedHashSet<>();
        if (pmOut == null) return out;
        for (String line : pmOut.split("\\R")) {
            line = line.trim();
            if (line.startsWith("package:")) out.add(line.substring(8).trim());
        }
        return out;
    }

    /** wm size 输出 → 逻辑尺寸：有 Override size 用 override，否则用 Physical size。 */
    static int[] baseSize(String wmSizeOut) {
        int[] o = sizeAfter(wmSizeOut, "Override size:");
        return o != null ? o : sizeAfter(wmSizeOut, "Physical size:");
    }

    private static int[] sizeAfter(String out, String key) {
        if (out == null) return null;
        int i = out.indexOf(key);
        if (i < 0) return null;
        Matcher m = Pattern.compile("^\\s*(\\d{3,5})x(\\d{3,5})").matcher(out.substring(i + key.length()));
        return m.find() ? new int[]{Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))} : null;
    }

    /**
     * screencap PNG 头里的宽高：{@code screencap -p | dd bs=1 skip=16 count=8 | od -An -tu1} 输出 8 个字节。
     * 读不到（有些设备没有 od/dd、或屏幕已灭）返回 null。
     */
    static int[] pngSize(String odOut) {
        if (odOut == null) return null;
        String[] p = odOut.trim().split("\\s+");
        if (p.length != 8) return null;
        try {
            int w = 0, h = 0;
            for (int i = 0; i < 4; i++) {
                w = (w << 8) | Integer.parseInt(p[i]);
                h = (h << 8) | Integer.parseInt(p[i + 4]);
            }
            return w > 0 && h > 0 && w <= 10000 && h <= 10000 ? new int[]{w, h} : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 画面是否已经是 rotation 对应的横/竖方向；读不到任何尺寸时不判定（返回 true）。 */
    static boolean matches(int[] base, int[] actual, int rotation) {
        if (base == null || actual == null) return true;
        int w = rotation % 2 == 0 ? base[0] : base[1];
        int h = rotation % 2 == 0 ? base[1] : base[0];
        return actual[0] == w && actual[1] == h;
    }

    private int[] screenSize(long deviceId) {
        return pngSize(shell(deviceId, 10, "screencap -p | dd bs=1 skip=16 count=8 2>/dev/null | od -An -tu1"));
    }

    // ------------------------------------------------------------------ 应用

    public List<Map<String, String>> apps(long deviceId, boolean system) {
        String out = shell(deviceId, 20, system ? "pm list packages" : "pm list packages -3");
        List<Map<String, String>> list = new ArrayList<>();
        for (String line : out.split("\\R")) {
            line = line.trim();
            if (!line.startsWith("package:")) continue;
            String pkg = line.substring(8);
            if (PKG.matcher(pkg).matches()) list.add(Map.of("package", pkg));
        }
        list.sort(Comparator.comparing(m -> m.get("package")));
        return list;
    }

    public String installApk(long deviceId, Path apk) throws IOException {
        LiteDeviceScreenService.Target tg = screen.serialOf(deviceId);
        String out = adbService.run(300, tg.dedicated(), adb(), "-s", tg.serial(), "install", "-r", "-t", apk.toString());
        if (out == null) throw new LiteDeviceScreenService.DeviceUnavailable("安装超时或设备已断开");
        if (!out.contains("Success")) throw new BadRequest("安装失败：" + out.trim().replaceAll("\\s+", " "));
        return "安装成功";
    }

    // ------------------------------------------------------------------ 文件管理

    public record Entry(String name, boolean dir, boolean link, long size, String time) { }

    private static final Pattern LS = Pattern.compile(
            "^([\\-dlcbps])[rwxsStT\\-]{9}\\S*\\s+\\d+\\s+\\S+\\s+\\S+\\s+(\\d+)\\s+(\\d{4}-\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}|\\w{3}\\s+\\d+\\s+[\\d:]{4,5})\\s+(.+)$");

    /** 路径校验：绝对路径、无 NUL/换行、不含 ..、长度有限 */
    static String cleanPath(String p) {
        if (p == null || p.isEmpty() || p.length() > 1024 || p.charAt(0) != '/') throw new BadRequest("路径必须是以 / 开头的绝对路径");
        if (p.indexOf('\0') >= 0 || p.indexOf('\n') >= 0 || p.indexOf('\r') >= 0) throw new BadRequest("路径含非法字符");
        for (String seg : p.split("/")) if (seg.equals("..")) throw new BadRequest("路径不能包含 ..");
        return p.length() > 1 && p.endsWith("/") ? p.substring(0, p.length() - 1) : p;
    }

    /** 写操作（上传/新建/删除/重命名）只允许这几个位置，避免误删系统文件 */
    private static final List<String> WRITE_ROOTS = List.of("/sdcard", "/storage/emulated/0", "/storage/self/primary", "/data/local/tmp", "/mnt/sdcard");
    static String writablePath(String p) {
        String c = cleanPath(p);
        for (String r : WRITE_ROOTS) if (c.startsWith(r + "/")) return c;   // 根目录本身不允许被改
        throw new BadRequest("出于安全，只能在 /sdcard、/storage/emulated/0、/data/local/tmp 里新建、上传、删除或重命名");
    }

    public List<Entry> list(long deviceId, String path) {
        String dir = cleanPath(path);
        String out = shell(deviceId, 20, "ls -lA " + q(dir.equals("/") ? "/" : dir + "/") + " 2>&1");
        List<Entry> res = new ArrayList<>();
        for (String line : out.split("\\R")) {
            if (line.startsWith("total") || line.isBlank()) continue;
            Matcher m = LS.matcher(line.trim());
            if (!m.matches()) {
                if (line.contains("Permission denied") || line.contains("No such file") || line.contains("Not a directory"))
                    throw new BadRequest(line.trim());
                continue;
            }
            String name = m.group(4);
            boolean link = m.group(1).equals("l");
            if (link && name.contains(" -> ")) name = name.substring(0, name.indexOf(" -> "));
            res.add(new Entry(name, m.group(1).equals("d"), link, Long.parseLong(m.group(2)), m.group(3)));
        }
        // 符号链接是不是目录要再问一次：一次 test -d 批量判断
        List<Entry> links = res.stream().filter(Entry::link).toList();
        if (!links.isEmpty()) {
            StringBuilder cmd = new StringBuilder();
            for (Entry e : links) cmd.append("[ -d ").append(q(dir + "/" + e.name())).append(" ] && echo D:").append(e.name().replace("\n", "")).append("; ");
            Set<String> dirs = new HashSet<>();
            for (String l : shell(deviceId, 15, cmd.toString()).split("\\R")) if (l.startsWith("D:")) dirs.add(l.substring(2));
            res = new ArrayList<>(res.stream().map(e -> e.link() && dirs.contains(e.name()) ? new Entry(e.name(), true, true, e.size(), e.time()) : e).toList());
        }
        res.sort(Comparator.comparing((Entry e) -> !e.dir()).thenComparing(e -> e.name().toLowerCase()));
        return res;
    }

    /** 下载：把设备文件流式写给调用方；返回字节数。 */
    public long download(long deviceId, String path, OutputStream sink) throws IOException {
        String p = cleanPath(path);
        LiteDeviceScreenService.Target tg = screen.serialOf(deviceId);
        ProcessBuilder pb = new ProcessBuilder(adb(), "-s", tg.serial(), "exec-out", "cat " + q(p)).redirectError(ProcessBuilder.Redirect.DISCARD);
        if (tg.dedicated()) pb.environment().put("ANDROID_ADB_SERVER_PORT", String.valueOf(adbService.dedicatedPort()));
        Process proc = pb.start();
        long total = 0;
        try (InputStream in = proc.getInputStream()) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) { sink.write(buf, 0, n); total += n; }
        } finally {
            proc.destroy();
        }
        return total;
    }

    public void upload(long deviceId, String dir, String fileName, Path local) {
        String d = writablePath(dir.endsWith("/") ? dir + "x" : dir + "/x");      // 借用 writablePath 校验目录位于允许的根之下
        d = d.substring(0, d.length() - 2);
        String name = cleanFileName(fileName);
        LiteDeviceScreenService.Target tg = screen.serialOf(deviceId);
        String out = adbService.run(600, tg.dedicated(), adb(), "-s", tg.serial(), "push", local.toString(), d + "/" + name);
        if (out == null) throw new LiteDeviceScreenService.DeviceUnavailable("上传超时或设备已断开");
        if (out.contains("error") || out.contains("failed") || out.contains("No such")) throw new BadRequest("上传失败：" + out.trim().replaceAll("\\s+", " "));
        log.info("已上传 " + name + " → " + d);
    }

    static String cleanFileName(String n) {
        if (n == null) throw new BadRequest("缺少文件名");
        String s = n.replace('\\', '/');
        s = s.substring(s.lastIndexOf('/') + 1).trim();
        if (s.isEmpty() || s.equals(".") || s.equals("..") || s.length() > 200 || s.chars().anyMatch(c -> c < 32)) throw new BadRequest("文件名不合法");
        return s;
    }

    public void mkdir(long deviceId, String path) {
        String p = writablePath(path);
        String out = shell(deviceId, 10, "mkdir -p " + q(p) + " 2>&1");
        if (!out.isBlank()) throw new BadRequest(out.trim());
    }

    public void delete(long deviceId, String path) {
        String p = writablePath(path);
        String out = shell(deviceId, 60, "rm -rf " + q(p) + " 2>&1");
        if (!out.isBlank()) throw new BadRequest(out.trim());
    }

    public void rename(long deviceId, String from, String toName) {
        String f = writablePath(from);
        String name = cleanFileName(toName);
        String to = f.substring(0, f.lastIndexOf('/')) + "/" + name;
        writablePath(to);
        String out = shell(deviceId, 10, "mv " + q(f) + " " + q(to) + " 2>&1");
        if (!out.isBlank()) throw new BadRequest(out.trim());
    }

    static byte[] utf8(String s) { return s.getBytes(StandardCharsets.UTF_8); }
}
