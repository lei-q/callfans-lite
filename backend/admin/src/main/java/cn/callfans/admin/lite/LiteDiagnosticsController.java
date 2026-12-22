package cn.callfans.admin.lite;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.function.Supplier;

/**
 * 本机运行诊断（只读信息 + 重启 adb 服务）：供 AI 排查非代码问题。
 * 仅本机回环 + 已登录；日志和输出中的凭据统一脱敏。
 */
@RestController
@RequestMapping("/lite/diagnostics")
public class LiteDiagnosticsController {
    private final ObjectProvider<LiteAdbDeviceService> adb;
    private final Path home;
    private final int serverPort;
    private final String appVersion;

    @Autowired
    public LiteDiagnosticsController(ObjectProvider<LiteAdbDeviceService> adb,
                                     @Value("${callfans.home:${user.home}/.callfans}") String home,
                                     @Value("${server.port:13200}") int serverPort,
                                     @Value("${callfans.app.version:}") String appVersion) {
        this.adb = adb;
        this.home = Paths.get(home);
        this.serverPort = serverPort;
        this.appVersion = appVersion == null ? "" : appVersion;
    }

    @GetMapping("/system")
    public ResponseEntity<?> system(HttpServletRequest req) {
        return guard(req, this::systemInfo);
    }

    @GetMapping("/logs")
    public ResponseEntity<?> logs(@RequestParam(value = "lines", required = false, defaultValue = "80") int lines,
                                  HttpServletRequest req) {
        String keyword = req.getParameter("keyword");
        return guard(req, () -> logTail(lines, keyword));
    }

    @GetMapping("/adb")
    public ResponseEntity<?> adbStatus(HttpServletRequest req) {
        return guard(req, this::adbInfo);
    }

    @PostMapping("/adb/restart")
    public ResponseEntity<?> restartAdb(HttpServletRequest req) {
        return guard(req, this::restartAdbServer);
    }

    // ------------------------------------------------------------------

    private Map<String, Object> systemInfo() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("os", System.getProperty("os.name", ""));
        out.put("osVersion", System.getProperty("os.version", ""));
        out.put("arch", System.getProperty("os.arch", ""));
        out.put("javaVersion", System.getProperty("java.version", ""));
        out.put("appVersion", appVersion);
        out.put("backendPort", serverPort);
        out.put("home", home.toString());
        out.put("homeExists", Files.isDirectory(home));
        out.put("homeWritable", Files.isWritable(home));
        try {
            Path probe = Files.isDirectory(home) ? home : Path.of(System.getProperty("user.home", "."));
            FileStore fs = Files.getFileStore(probe);
            out.put("diskTotalMb", fs.getTotalSpace() / 1024 / 1024);
            out.put("diskFreeMb", fs.getUsableSpace() / 1024 / 1024);
        } catch (Exception ignored) { }
        Runtime rt = Runtime.getRuntime();
        out.put("jvmMaxMb", rt.maxMemory() / 1024 / 1024);
        out.put("jvmFreeMb", rt.freeMemory() / 1024 / 1024);

        Map<String, String> env = new LinkedHashMap<>();
        for (String k : new String[]{"ANDROID_HOME", "ANDROID_SDK_ROOT", "APPIUM_HOME", "VIRTUAL_ENV", "JAVA_HOME", "NODE_PATH", "NODE_OPTIONS"}) {
            String v = System.getenv(k);
            if (v != null && !v.isBlank()) env.put(k, v);
        }
        out.put("processEnv", env);
        String path = System.getenv("PATH");
        if (path != null) {
            List<String> dirs = new ArrayList<>(Arrays.asList(path.split(java.io.File.pathSeparator)));
            out.put("pathDirCount", dirs.size());
            out.put("pathHead", dirs.subList(0, Math.min(15, dirs.size())));
        }
        try {
            LiteEnvConfigurator.Plan plan = LiteEnvConfigurator.buildPlan(home);
            Map<String, Object> planned = new LinkedHashMap<>();
            planned.put("vars", plan.vars());
            planned.put("pathDirs", plan.pathDirs());
            out.put("runtimeEnvPlan", planned);
            out.put("runtimeEnvJsonExists", Files.isRegularFile(home.resolve("runtime").resolve("env.json")));
        } catch (Exception ignored) { }
        try {
            Path logDir = home.resolve("logs");
            List<Map<String, Object>> files = new ArrayList<>();
            if (Files.isDirectory(logDir)) {
                try (var s = Files.list(logDir)) {
                    s.filter(Files::isRegularFile).sorted((a, b) -> {
                        try { return Long.compare(Files.getLastModifiedTime(b).toMillis(), Files.getLastModifiedTime(a).toMillis()); }
                        catch (Exception e) { return 0; }
                    }).limit(8).forEach(p -> {
                        try {
                            Map<String, Object> f = new LinkedHashMap<>();
                            f.put("name", p.getFileName().toString());
                            f.put("sizeMb", Math.round(Files.size(p) / 1024.0 / 1024.0 * 10) / 10.0);
                            files.add(f);
                        } catch (Exception ignored) { }
                    });
                }
            }
            out.put("logFiles", files);
        } catch (Exception ignored) { }
        return out;
    }

    private Map<String, Object> logTail(int requested, String keyword) {
        int lines = Math.max(10, Math.min(200, requested));
        Path log = home.resolve("logs").resolve("backend-console.log");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("source", "logs/backend-console.log");
        out.put("exists", Files.isRegularFile(log));
        if (!Files.isRegularFile(log)) {
            out.put("text", "");
            out.put("note", "日志文件不存在，可能应用还没有输出日志");
            return out;
        }
        String tail = "";
        try (RandomAccessFile raf = new RandomAccessFile(log.toFile(), "r")) {
            long len = raf.length();
            int read = (int) Math.min(len, 96 * 1024L);
            byte[] buf = new byte[read];
            raf.seek(len - read);
            raf.readFully(buf);
            tail = new String(buf, StandardCharsets.UTF_8);
        } catch (Exception e) {
            out.put("text", "");
            out.put("note", "读取日志失败：" + e.getClass().getSimpleName());
            return out;
        }
        String[] all = tail.replace("\r\n", "\n").split("\n", -1);
        String kw = keyword == null ? "" : keyword.trim();
        if (!kw.isEmpty()) {
            String lower = kw.toLowerCase(java.util.Locale.ROOT);
            java.util.LinkedHashSet<Integer> keep = new java.util.LinkedHashSet<>();
            for (int i = 0; i < all.length; i++) {
                if (all[i].toLowerCase(java.util.Locale.ROOT).contains(lower)) {
                    for (int j = Math.max(0, i - 3); j <= Math.min(all.length - 1, i + 3); j++) keep.add(j);
                    if (keep.size() > lines * 2) break;
                }
            }
            out.put("keyword", kw);
            if (!keep.isEmpty()) {
                List<String> picked = new ArrayList<>();
                for (int idx : keep) picked.add(all[idx]);
                String text = redact(String.join("\n", picked));
                if (text.length() > 12000) text = text.substring(text.length() - 12000);
                out.put("text", text);
                out.put("lineCount", picked.size());
                out.put("matched", true);
                return out;
            }
            out.put("matched", false);
            out.put("note", "指定关键词在最近日志中没有命中，已返回最近日志尾部");
        }
        int from = Math.max(0, all.length - lines);
        String text = redact(String.join("\n", Arrays.copyOfRange(all, from, all.length)));
        if (text.length() > 12000) text = text.substring(text.length() - 12000);
        out.put("text", text);
        out.put("lineCount", Math.min(lines, all.length));
        return out;
    }

    private Map<String, Object> adbInfo() {
        Map<String, Object> out = new LinkedHashMap<>();
        LiteAdbDeviceService a = adb.getIfAvailable();
        String path = a == null ? null : a.locateAdb();
        out.put("adbInstalled", path != null);
        if (path != null) {
            out.put("adbPath", path);
            out.put("dedicatedPort", a.dedicatedPort());
            String devices = a.run(8, path, "devices", "-l");
            out.put("devicesOutput", sanitizeOutput(devices, 3000));
            String version = a.run(5, path, "version");
            out.put("version", firstLine(version));
        } else {
            out.put("note", "没有找到 adb，请先到 高性能设置 → 运行环境 安装 adb");
        }
        return out;
    }

    private Map<String, Object> restartAdbServer() {
        LiteAdbDeviceService a = adb.getIfAvailable();
        String path = a == null ? null : a.locateAdb();
        if (path == null) throw new IllegalArgumentException("没有找到 adb，请先到 高性能设置 → 运行环境 安装 adb");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("adbPath", path);
        out.put("outputs", sanitizeOutput(String.join("\n",
                nullToEmpty(a.run(8, path, "kill-server")),
                nullToEmpty(a.run(8, path, "start-server")),
                nullToEmpty(a.run(8, true, path, "kill-server")),
                nullToEmpty(a.run(8, true, path, "start-server"))), 2000));
        out.put("devicesOutput", sanitizeOutput(a.run(8, path, "devices", "-l"), 3000));
        out.put("message", "adb 服务已重启（包含 Lite 专用端口），设备连接可能短暂中断后自动恢复");
        return out;
    }

    // ------------------------------------------------------------------

    static String redact(String text) {
        if (text == null) return "";
        String s = text.replaceAll("(?i)(Bearer\\s+)[A-Za-z0-9._\\-]{8,}", "$1***");
        s = s.replaceAll("(?i)(://[^:/@\\s]+):[^@/\\s]+@", "$1:***@");
        s = s.replaceAll("(?i)((?:password|passwd|pwd|token|api[_-]?key|secret|authorization)\\s*[=:]\\s*\\\"?)[^\\s\\\",}]+", "$1***");
        return s;
    }

    private static String sanitizeOutput(String text, int max) {
        if (text == null) return "";
        String s = redact(text.strip());
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }

    private static String nullToEmpty(String s) { return s == null ? "" : s.strip(); }

    private static String firstLine(String s) {
        if (s == null) return "";
        String t = s.strip();
        int idx = t.indexOf('\n');
        return idx < 0 ? t : t.substring(0, idx).strip();
    }

    private ResponseEntity<?> guard(HttpServletRequest req, Supplier<Object> body) {
        if (!LiteRuntimeSwitchController.isLoopback(req)) return error(403, "只允许本机访问");
        try {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", 200); m.put("msg", "ok"); m.put("data", body.get());
            return ResponseEntity.ok(m);
        } catch (IllegalArgumentException e) {
            return error(400, e.getMessage());
        } catch (Exception e) {
            return error(500, "操作失败（" + e.getClass().getSimpleName() + "）");
        }
    }

    private static ResponseEntity<?> error(int code, String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code); m.put("msg", msg);
        return ResponseEntity.status(code).body(m);
    }
}
