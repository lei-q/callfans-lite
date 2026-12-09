package cn.callfans.admin.lite;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * 运行环境检测与引导：安装包里不带 adb / Appium / Node / Python，装好后在这里检测，缺什么就引导用户下载。
 * adb 一键下载（国内镜像 + 官方源比对哈希）；Appium 在已有 Node 时一键安装到 ~/.callfans/runtime/appium；
 * Node / Python 只给下载指引（体积大、各平台安装方式不同）。
 */
@Service
public class LiteEnvService {
    private static final Logger log = LoggerFactory.getLogger(LiteEnvService.class);

    public record Item(String key, String name, boolean required, boolean installed, String version, String detail,
                       boolean canInstall, String guide, String url) { }

    public static final class Job {
        public volatile String state = "idle";          // idle | running | done | failed
        public volatile String message = "";
        public final Deque<String> lines = new ArrayDeque<>();
        synchronized void add(String l) { lines.addLast(l.length() > 300 ? l.substring(0, 300) : l); while (lines.size() > 40) lines.removeFirst(); }
        public synchronized List<String> tail() { return new ArrayList<>(lines); }
    }

    private final ObjectProvider<LiteAdbDeviceService> adb;
    private final ObjectProvider<LiteScriptRunner> runner;
    private final Path home;
    private final String appiumUrl;
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();

    @Autowired
    public LiteEnvService(ObjectProvider<LiteAdbDeviceService> adb, ObjectProvider<LiteScriptRunner> runner,
                          @Value("${callfans.home:${user.home}/.callfans}") String home,
                          @Value("${callfans.lite.script.appium-url:http://127.0.0.1:4723/wd/hub}") String appiumUrl) {
        this.adb = adb; this.runner = runner; this.home = Path.of(home); this.appiumUrl = appiumUrl;
    }

    // ---------------- 检测 ----------------

    public List<Item> check() {
        List<Item> out = new ArrayList<>();
        // adb
        LiteAdbDeviceService a = adb.getIfAvailable();
        String adbPath = a == null ? null : a.locateAdb();
        out.add(new Item("adb", "adb（Android 调试桥）", true, adbPath != null, adbPath == null ? "" : firstLine(exec(8, adbPath, "version"), "Android Debug Bridge version"),
                adbPath == null ? "连接真机/云机、投屏和执行任务都需要" : adbPath, adbPath == null,
                "点「下载安装」自动下载官方 platform-tools（约 10MB，国内镜像 + 官方源校验哈希）；也可自己安装后在配置里设置 callfans.adb.path。",
                "https://developer.android.com/tools/releases/platform-tools"));
        // node
        String node = findExe("node");
        String nodeV = node == null ? "" : firstLine(exec(8, node, "-v"), "");
        out.add(new Item("node", "Node.js", false, node != null, nodeV, node == null ? "安装 Appium 需要（版本 18 以上）" : node, false,
                "请到官网下载安装 LTS 版本（macOS 也可用 brew install node），装好后点「重新检测」。", "https://nodejs.org/zh-cn/download"));
        // appium
        Path bin = home.resolve("runtime/appium/node_modules/.bin/appium");
        boolean local = Files.isExecutable(bin);
        boolean running = !local && appiumRunning();
        String av = local ? pkgVersion(home.resolve("runtime/appium/node_modules/appium/package.json")) : "";
        out.add(new Item("appium", "Appium", true, local || running, av,
                local ? bin.toString() : running ? "检测到已在 " + appiumUrl + " 运行的 Appium" : "执行脚本任务需要",
                !(local || running) && node != null,
                node == null ? "先安装 Node.js，再回来点「下载安装」。" : "点「下载安装」自动安装 Appium 2 和 UiAutomator2 驱动（约 100MB，需要联网，几分钟）。",
                "https://appium.io/docs/zh/latest/quickstart/install/"));
        // python / 脚本环境
        LiteScriptRunner r = runner.getIfAvailable();
        String problem = r == null ? "脚本执行器未启用" : r.problem();
        out.add(new Item("python", "Python 脚本环境", true, problem.isEmpty(), "", problem.isEmpty() ? "已就绪" : problem, false,
                "需要 Python 3.12 与 sma-autoui 依赖和脚本目录，放到 ~/.callfans/runtime/py 与 ~/.callfans/runtime/scripts（或联系管理员提供环境包）。",
                "https://www.python.org/downloads/"));
        return out;
    }

    // ---------------- 一键安装 ----------------

    public Job job(String key) { return jobs.computeIfAbsent(key, k -> new Job()); }

    /** 启动后台安装；已在运行则直接返回当前状态。 */
    public Job install(String key) {
        if (!key.equals("adb") && !key.equals("appium")) throw new IllegalArgumentException("不支持一键安装：" + key);
        Job j = job(key);
        synchronized (j) {
            if ("running".equals(j.state)) return j;
            j.state = "running"; j.message = "开始…"; j.lines.clear();
        }
        Thread t = new Thread(() -> {
            try {
                if (key.equals("adb")) installAdb(j); else installAppium(j);
                j.state = "done"; j.message = "安装完成";
            } catch (Exception e) {
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                j.state = "failed"; j.message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                log.warn("安装 {} 失败：{}", key, j.message);
            }
        }, "env-install-" + key);
        t.setDaemon(true);
        t.start();
        return j;
    }

    private void installAdb(Job j) throws Exception {
        LiteAdbDeviceService a = adb.getIfAvailable();
        if (a == null) throw new IllegalStateException("设备服务未启用");
        j.add("正在下载 adb（国内镜像与官方源各下载一次并比对哈希）…");
        j.add("已安装到 " + a.downloadAdbNow());
    }

    private void installAppium(Job j) throws Exception {
        String node = findExe("node"), npm = findExe("npm");
        if (node == null || npm == null) throw new IllegalStateException("没有找到 Node.js / npm，请先安装 Node.js");
        Path prefix = home.resolve("runtime/appium");
        Files.createDirectories(prefix);
        String[] registries = {"https://registry.npmmirror.com", "https://registry.npmjs.org"};
        boolean ok = false;
        for (String reg : registries) {
            j.add("安装 Appium（源：" + reg + "）…");
            if (run(j, 900, prefix, npm, "install", "--prefix", prefix.toString(), "appium@2", "--no-audit", "--no-fund", "--registry", reg) == 0) { ok = true; break; }
            j.add("这个源失败了，换下一个…");
        }
        if (!ok) throw new IllegalStateException("npm 安装 Appium 失败（网络或权限问题，详见日志）");
        Path bin = prefix.resolve("node_modules/.bin/appium");
        if (!Files.isExecutable(bin)) throw new IllegalStateException("安装后没有找到 appium 可执行文件");
        j.add("安装 UiAutomator2 驱动…");
        if (run(j, 900, prefix, bin.toString(), "driver", "install", "uiautomator2") != 0)
            throw new IllegalStateException("安装 UiAutomator2 驱动失败（详见日志）");
    }

    private int run(Job j, int timeoutSec, Path dir, String... cmd) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true);
        Map<String, String> e = pb.environment();
        e.put("PATH", path());
        e.put("APPIUM_HOME", home.resolve("runtime/appium/home").toString());
        e.put("npm_config_cache", home.resolve("runtime/npm-cache").toString());
        Process p = pb.start();
        Thread reader = new Thread(() -> {
            try (var br = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String l; while ((l = br.readLine()) != null) if (!l.isBlank()) j.add(l.strip());
            } catch (java.io.IOException ignored) { }
        });
        reader.setDaemon(true); reader.start();
        if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) { p.destroyForcibly(); j.add("超时（" + timeoutSec + " 秒）"); return -1; }
        reader.join(2000);
        return p.exitValue();
    }

    // ---------------- 工具 ----------------

    private List<String> searchDirs() {
        List<String> d = new ArrayList<>(List.of(home.resolve("runtime/node/bin").toString(), "/opt/homebrew/bin", "/usr/local/bin", "/usr/bin", "/bin"));
        Path nvm = Path.of(System.getProperty("user.home"), ".nvm/versions/node");
        if (Files.isDirectory(nvm)) {
            try (var s = Files.list(nvm)) { s.sorted(Comparator.reverseOrder()).forEach(v -> d.add(v.resolve("bin").toString())); } catch (java.io.IOException ignored) { }
        }
        String env = System.getenv("PATH");
        if (env != null) d.addAll(Arrays.asList(env.split(File.pathSeparator)));
        return d;
    }

    private String path() { return String.join(File.pathSeparator, searchDirs()); }

    String findExe(String name) {
        boolean win = System.getProperty("os.name", "").toLowerCase().contains("win");
        for (String d : searchDirs()) {
            for (String n : win ? new String[]{name + ".exe", name + ".cmd"} : new String[]{name}) {
                Path p = Path.of(d, n);
                if (Files.isRegularFile(p) && Files.isExecutable(p)) return p.toString();
            }
        }
        return null;
    }

    private boolean appiumRunning() {
        try {
            var c = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(2)).build();
            return c.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(appiumUrl + "/status")).timeout(java.time.Duration.ofSeconds(3)).build(),
                    java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
        } catch (Exception e) { return false; }
    }

    private static String pkgVersion(Path pkg) {
        try {
            var m = java.util.regex.Pattern.compile("\"version\"\\s*:\\s*\"([^\"]+)\"").matcher(Files.readString(pkg));
            return m.find() ? m.group(1) : "";
        } catch (Exception e) { return ""; }
    }

    private static String firstLine(String s, String strip) {
        if (s == null) return "";
        String l = s.strip().split("\\R")[0];
        return strip.isEmpty() ? l : l.replace(strip, "").strip();
    }

    private String exec(int sec, String... cmd) {
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
            pb.environment().put("PATH", path());
            Process p = pb.start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(sec, TimeUnit.SECONDS)) { p.destroyForcibly(); return ""; }
            return out;
        } catch (Exception e) { return ""; }
    }
}
