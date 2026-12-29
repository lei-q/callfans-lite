package cn.callfans.admin.lite;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;

import jakarta.annotation.PreDestroy;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Lite 本地脚本执行器（阶段 3 的第一刀）：取代已废弃的 RPA 服务（Django/Celery），只负责「起 Python 子进程、记日志、取消、给出终态」。
 * 排队/准入/超时兜底/账号联动仍由 Java 现有链路负责；Java 通过 {@link LiteScriptController} 里与旧 RPA 同形的接口调用本类。
 * <ul>
 *   <li>脚本来源：随包发布的「一个脚本一个文件」脚本库 {@code <home>/runtime/scripts/by-id/<脚本id>.py}
 *       （{@link LiteBundledAssets} 从 classpath 释放，文件名即 {@code social_rpa_process.rpa_id}）；
 *       开发时配置了 {@code callfans.lite.script.home}（sma_autoui 检出目录）的，仍可先按 {@code script/**}/&lt;name&gt;.py 取最新代码。</li>
 *   <li>同一设备同时只跑一个脚本；全局并发上限 {@code max-concurrency}；硬超时 {@code timeout-hours}。</li>
 *   <li>日志写 {@code <home>/task-logs/<job>-<n>.log}，名称含 password/token/secret/key 等的变量值不进命令行日志。</li>
 * </ul>
 */
@Service
@ConditionalOnProperty(name = "callfans.lite.script.enabled", havingValue = "true")
public class LiteScriptRunner {
    private static final Logger log = LoggerFactory.getLogger(LiteScriptRunner.class);
    private static final Pattern SECRET_NAME = Pattern.compile("(?i).*(password|passwd|pwd|twofa|token|secret|key).*");
    private static final Pattern SAFE_NAME = Pattern.compile("^[A-Za-z0-9_.-]{1,64}$");
    private static final Pattern SAFE_DEVICE = Pattern.compile("^[A-Za-z0-9_.:@-]{1,128}$");

    public static final class Task {
        public final String id, device;
        public volatile String state = "Waiting", remark = "";
        public volatile long startTime, finishTime;
        volatile Process process;
        volatile boolean cancelRequested;
        Path logFile;
        Task(String id, String device) { this.id = id; this.device = device; }
    }

    public static final class Job {
        public final String id, name, scriptName;
        /** 集群任务提示（写在任务日志首行；普通任务为 null）。 */
        public final String notice;
        public final long createTime = System.currentTimeMillis();
        public final List<Task> tasks = new CopyOnWriteArrayList<>();
        Job(String id, String name, String scriptName) { this(id, name, scriptName, null); }
        Job(String id, String name, String scriptName, String notice) { this.id = id; this.name = name; this.scriptName = scriptName; this.notice = notice; }

        /** 聚合优先级 FAILED > TIMEOUT > CANCELED > SUCCESSFUL；还有未结束的则 Running/Waiting */
        public String state() {
            boolean running = false, waiting = false, failed = false, timeout = false, canceled = false;
            for (Task t : tasks) switch (t.state) {
                case "Running" -> running = true;
                case "Waiting" -> waiting = true;
                case "Failed" -> failed = true;
                case "Timeout" -> timeout = true;
                case "Canceled" -> canceled = true;
                default -> { }
            }
            if (running) return "Running";
            if (waiting) return "Waiting";
            if (failed) return "Failed";
            if (timeout) return "Timeout";
            if (canceled) return "Canceled";
            return "Successful";
        }
    }

    private final JdbcTemplate jdbc;
    private final Path home;
    private final Path scriptHome;
    private final String pythonConfig, appiumUrl, serverUrl;
    private final ObjectProvider<LiteAdbDeviceService> adbProvider;
    private final int timeoutHours;
    private final String redisHost, redisPort, redisPassword;
    private final Semaphore gate;
    /** 任务执行自动录屏；可选注入（lite.script.enabled 时才有这个 bean，测试构造器里为 null）。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LiteTaskRecordingService recording;
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> { var t = new Thread(r, "lite-script"); t.setDaemon(true); return t; });
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();
    private final Set<String> busyDevices = ConcurrentHashMap.newKeySet();

    public LiteScriptRunner(JdbcTemplate jdbc, ObjectProvider<LiteAdbDeviceService> adbProvider,
                            @Value("${callfans.home}") String home,
                            @Value("${callfans.lite.script.home:}") String scriptHome,
                            @Value("${callfans.lite.script.python:python3}") String python,
                            @Value("${callfans.lite.script.appium-url:http://127.0.0.1:4723/wd/hub}") String appiumUrl,
                            @Value("${callfans.lite.script.max-concurrency:8}") int max,
                            @Value("${callfans.lite.script.timeout-hours:24}") int timeoutHours,
                            @Value("${server.port:13200}") int port,
                            @Value("${callfans.rpa.baseUrl:}") String rpaBase,
                            @Value("${spring.data.redis.host:127.0.0.1}") String redisHost,
                            @Value("${spring.data.redis.port:6379}") String redisPort,
                            @Value("${spring.data.redis.password:}") String redisPassword) {
        this.redisHost = redisHost; this.redisPort = redisPort; this.redisPassword = redisPassword;
        this.jdbc = jdbc; this.adbProvider = adbProvider;
        this.home = Path.of(home);
        this.scriptHome = scriptHome == null || scriptHome.isBlank() ? null : Path.of(scriptHome).toAbsolutePath().normalize();
        this.pythonConfig = python == null || python.isBlank() ? "python3" : python;
        this.appiumUrl = appiumUrl;
        this.timeoutHours = timeoutHours;
        this.gate = new Semaphore(Math.max(1, max));
        this.serverUrl = "http://127.0.0.1:" + port;
        String expect = serverUrl + "/rpa-local";
        if (expect.equals(rpaBase)) log.info("本地脚本执行器已启用：脚本目录={}", this.scriptHome == null ? "(未配置)" : this.scriptHome);
        else log.warn("callfans.rpa.baseUrl={} 没有指向本地执行器（{}），「立即执行」仍会去请求旧 RPA 服务", rpaBase, expect);
    }

    /** 配置里没指定具体 python（默认 python3 / python）时才使用 runtime/py 虚拟环境 */
    private static boolean isDefaultPython(String p) {
        return p == null || p.isBlank() || "python3".equals(p) || "python".equals(p);
    }

    /** 实际使用的 Python：默认配置下优先 runtime/py 里安装的虚拟环境（运行中安装完成后立即生效） */
    String python() {
        if (isDefaultPython(pythonConfig)) {
            Path venv = PythonRuntimeInstaller.venvPython(home);
            if (venv != null) return venv.toString();
        }
        return pythonConfig;
    }

    /** 运维/界面用：缺不缺 Python 运行环境、能不能用「一键下载安装」解决 */
    public boolean canInstallRuntime() {
        return scriptHome == null && isDefaultPython(pythonConfig) && PythonRuntimeInstaller.supported();
    }

    /** 环境是否就绪：返回缺什么（空串 = 就绪） */
    public String problem() {
        if (scriptHome != null && !Files.isDirectory(scriptHome.resolve("sma_autoui"))) return "脚本目录里没有 sma_autoui/ 包：" + scriptHome;
        if (scriptHome == null && isDefaultPython(pythonConfig)) {
            Path py = PythonRuntimeInstaller.venvPython(home);
            if (py == null)
                return "Python 运行环境没有安装（" + home.resolve("runtime/py") + "：需要 Python 3.12 与 sma-autoui " + PythonRuntimeInstaller.SMA_AUTOUI_VERSION + "）";
            String current = PythonRuntimeInstaller.installedSmaAutouiVersion(home);
            if (!PythonRuntimeInstaller.SMA_AUTOUI_VERSION.equals(current))
                return "Python 运行环境框架版本不匹配（当前 " + (current == null ? "未安装" : current)
                        + "，需要 sma-autoui " + PythonRuntimeInstaller.SMA_AUTOUI_VERSION + "），请重新安装运行环境";
            if (PythonRuntimeInstaller.bundledWheelHasOcrIsolation(PythonRuntimeInstaller.target())
                    && !PythonRuntimeInstaller.installedHasOcrIsolation(home))
                return "Python 运行环境框架版本过旧（缺少 OCR 独立进程隔离修复），请重新安装运行环境";
        }
        return "";
    }

    /** 随包脚本库目录：<home>/runtime/scripts/by-id（LiteBundledAssets 释放）；配置了 script-home 时也算上它的 by-id */
    private List<Path> byIdRoots() {
        List<Path> roots = new ArrayList<>();
        roots.add(home.resolve("runtime/scripts/by-id").toAbsolutePath().normalize());
        if (scriptHome != null) roots.add(scriptHome.resolve("by-id").toAbsolutePath().normalize());
        return roots;
    }

    /** 按脚本 id 找随包文件；id 统一成 32 位小写十六进制 */
    private Path findById(String norm) {
        if (norm == null || !norm.matches("[0-9a-f]{32}")) return null;
        for (Path root : byIdRoots()) {
            Path f = root.resolve(norm + ".py").normalize();
            if (f.startsWith(root) && Files.isRegularFile(f)) return f;
        }
        return null;
    }

    /** 开发用：显式配置的 script-home/script 下按脚本名找（sma_autoui 检出目录）；旧版释放目录已废弃 */
    private Path repoScriptRoot() {
        if (scriptHome == null) return null;              // 安装包内的脚本只走 by-id，旧的 script/ 目录已作废
        Path r = scriptHome.resolve("script");
        return Files.isDirectory(r) ? r : null;
    }

    private Path findRepoScript(String name) {
        Path root = repoScriptRoot();
        if (root == null || name == null || !SAFE_NAME.matcher(name.endsWith(".py") ? name.substring(0, name.length() - 3) : name).matches()) return null;
        String file = name.endsWith(".py") ? name : name + ".py";
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(p -> p.getFileName().toString().equals(file) && Files.isRegularFile(p))
                    .filter(p -> { String rel = root.relativize(p).toString().replace('\\', '/'); return !rel.startsWith("test/") && !rel.startsWith("old/"); })
                    .map(p -> p.toAbsolutePath().normalize()).filter(p -> p.startsWith(root)).findFirst().orElse(null);
        } catch (IOException e) { return null; }
    }

    /**
     * process_id（rpa_process 的 UUID，带不带连字符都行）→ 脚本文件。
     * 优先随包的 {@code runtime/scripts/by-id/<id>.py}（文件名就是 id，和应用功能里配置的 script_id 一一对应）；
     * 开发态配置了 script-home 的先按名称取 sma-autoui 检出目录里的最新代码；
     * 都没有时才退回 social_rpa_process.code，写成 {@code <home>/scripts/<id>.py}（兼容旧库）。
     */
    Path resolveScript(String processId) {
        if (processId == null || processId.isBlank()) return null;
        String norm = processId.replace("-", "").toLowerCase();
        Path byId = findById(norm);
        String name = null, code = null;
        try {
            List<Map<String, Object>> r = jdbc.queryForList(
                    "SELECT name, code FROM social_rpa_process WHERE replace(lower(rpa_id),'-','') = ? AND deleted = 0 AND type = 'PYTHON' LIMIT 1", norm);
            if (!r.isEmpty()) { name = (String) r.get(0).get("name"); code = (String) r.get(0).get("code"); }
        } catch (Exception e) { log.warn("读取 social_rpa_process 失败：{}", e.getMessage()); }
        if (scriptHome != null && name != null) { Path f = findRepoScript(name); if (f != null) return f; }
        if (byId != null) return byId;
        if (name != null) { Path f = findRepoScript(name); if (f != null) return f; }
        if (code != null && !code.isBlank() && norm.matches("[0-9a-f]{32}")) {
            try {
                Path dir = home.resolve("scripts"); Files.createDirectories(dir);
                Path f = dir.resolve(norm + ".py");
                byte[] bytes = code.getBytes(StandardCharsets.UTF_8);
                if (!Files.exists(f) || !Arrays.equals(Files.readAllBytes(f), bytes)) Files.write(f, bytes);
                return f.toAbsolutePath().normalize();
            } catch (IOException e) { log.warn("写脚本文件失败：{}", e.getMessage()); }
        }
        if (name == null && SAFE_NAME.matcher(processId).matches()) return findRepoScript(processId); // 开发/联调：直接用脚本名
        return null;
    }

    // ---------------- 参数适配：旧表单变量名 → 新脚本参数名 ----------------
    /**
     * 现网平台库里应用功能的表单字段是旧脚本的变量名，新版脚本（sma-autoui master）的参数改了名（例如 seconds → run_seconds）。
     * 脚本用严格的 argparse，传进去不认识的参数会直接退出（`unrecognized arguments`）。这里的规则：
     * 脚本认识的变量原样传；脚本不认识、但在下表里有对应新名字、且脚本认识新名字的，改名后传；其余的忽略并在任务日志里写明。
     * 「认识哪些参数」靠对脚本跑一次 `--help` 得到（按脚本文件 + 修改时间缓存）；拿不到时一律原样传，保持旧行为。
     */
    private static final Map<String, String> ARG_ALIASES = Map.ofEntries(
            Map.entry("seconds", "run_seconds"), Map.entry("like_prob", "like_action_prob"), Map.entry("collect_prob", "collect_action_prob"),
            Map.entry("follow_prob", "follow_action_prob"), Map.entry("search_prob", "search_action_prob"), Map.entry("search_word", "search_keywords"),
            Map.entry("ces_threshold", "score_threshold"), Map.entry("collection_hot_post", "collect_hot_post"), Map.entry("use_llm", "enable_ai_agent"),
            Map.entry("follow_only_mode", "only_follow_page"), Map.entry("key_word", "comment_match_keywords"), Map.entry("is_commit_filter", "enable_commit_filter"));
    private static final Pattern HELP_FLAG = Pattern.compile("(?<![\\w-])-{1,2}([A-Za-z_][A-Za-z0-9_]*)");
    private final Map<String, Object[]> flagCache = new ConcurrentHashMap<>();

    /** 脚本认识的命令行参数名；拿不到（超时/失败）返回 null */
    Set<String> acceptedFlags(Path script) {
        try {
            long mtime = Files.getLastModifiedTime(script).toMillis();
            Object[] c = flagCache.get(script.toString());
            if (c != null && (long) c[0] == mtime) { @SuppressWarnings("unchecked") Set<String> r = (Set<String>) c[1]; return r; }
            Path shim = home.resolve("runtime/lite_run.py");
            if (!Files.exists(shim)) return null;
            ProcessBuilder pb = new ProcessBuilder(python(), shim.toString(), script.toString(), "--help").redirectErrorStream(true);
            pb.environment().put("PYTHONIOENCODING", "utf-8"); pb.environment().put("PYTHONUNBUFFERED", "1");
            pb.environment().put("NETWORK_MODE", "host"); pb.environment().put("PATH", childPath());
            if (scriptHome != null) pb.environment().put("PYTHONPATH", scriptHome.toString());
            Process p = pb.start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); return null; }
            Set<String> flags = new HashSet<>();
            for (String line : out.split("\\R")) {
                if (!line.matches("^\\s+-.*")) continue;                       // 只看 argparse 帮助里列参数的行
                Matcher m = HELP_FLAG.matcher(line);
                while (m.find()) flags.add(m.group(1));
            }
            if (!flags.contains("job_id") && !flags.contains("j")) return null;  // 输出不像 argparse 帮助（比如 import 失败），不据此过滤
            flagCache.put(script.toString(), new Object[]{mtime, flags});
            return flags;
        } catch (Exception e) { return null; }
    }

    List<String[]> adaptVariables(Path script, List<String[]> vars, List<String> notes) {
        Set<String> ok = acceptedFlags(script);
        if (ok == null) return vars;
        List<String[]> out = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (String[] v : vars) if (ok.contains(v[0])) used.add(v[0]);
        for (String[] v : vars) {
            if (ok.contains(v[0])) { out.add(v); continue; }
            String to = ARG_ALIASES.get(v[0]);
            if (to != null && ok.contains(to) && !used.contains(to)) {
                out.add(new String[]{to, v[1]}); used.add(to);
                notes.add("参数改名（旧表单变量 → 新脚本参数）：" + v[0] + " → " + to);
            } else {
                notes.add("忽略脚本不认识的参数：" + v[0] + "（该脚本没有这个参数）");
            }
        }
        return out;
    }

    /** 提交作业。返回 jobId；脚本/环境有问题时抛 IllegalArgumentException（带可读原因） */
    public Job run(String jobName, String processId, List<String> phones, List<String[]> variables) {
        return run(jobName, processId, phones, variables, null);
    }

    /** 提交作业（可带集群任务提示，写在每个任务日志首行）。 */
    public Job run(String jobName, String processId, List<String> phones, List<String[]> variables, String notice) {
        String prob = problem();
        if (!prob.isEmpty()) throw new IllegalArgumentException(prob);
        Path script = resolveScript(processId);
        if (script == null) throw new IllegalArgumentException("找不到脚本：process_id=" + processId + "（安装包内没有 by-id/" + processId + ".py，也没有同名脚本）");
        if (phones == null || phones.isEmpty()) throw new IllegalArgumentException("没有指定设备");
        for (String p : phones) if (p == null || !SAFE_DEVICE.matcher(p).matches()) throw new IllegalArgumentException("设备地址不合法");
        for (String[] v : variables) if (v[0] == null || !SAFE_NAME.matcher(v[0]).matches()) throw new IllegalArgumentException("变量名不合法：" + v[0]);

        String id = UUID.randomUUID().toString();
        Job job = new Job(id, jobName == null ? "" : jobName, script.getFileName().toString(), notice);
        jobs.put(id, job);
        int n = 0;
        for (String phone : phones) {
            Task t = new Task(id + "-" + (++n), phone);
            job.tasks.add(t);
            pool.submit(() -> execute(job, t, script, variables));
        }
        return job;
    }


    // ---------------- adb / Appium ----------------
    private Process appium;
    private final Object appiumLock = new Object();
    private final java.util.concurrent.atomic.AtomicInteger sysPort = new java.util.concurrent.atomic.AtomicInteger();

    private String adbExe() { var a = adbProvider == null ? null : adbProvider.getIfAvailable(); return a == null ? null : a.locateAdb(); }
    private int adbPort() { var a = adbProvider == null ? null : adbProvider.getIfAvailable(); return a == null ? 5037 : a.dedicatedPort(); }

    /** PATH：随包/下载的 adb、常见 node、随包 JDK 17 的 bin（桌面应用启动时没有登录 shell 的 PATH） */
    private String childPath() {
        List<String> p = new ArrayList<>();
        String adb = adbExe(); if (adb != null) p.add(Path.of(adb).getParent().toString());
        Path node = AppiumRuntime.node(home);
        if (node != null && node.getParent() != null) p.add(node.getParent().toString());
        Path appiumBin = AppiumRuntime.appiumDir(home).resolve("node_modules").resolve(".bin");
        if (Files.isDirectory(appiumBin)) p.add(appiumBin.toString());
        String runtimeNode = home.resolve("runtime/node").toString();
        if (!p.contains(runtimeNode)) p.add(runtimeNode);
        String jh = bundledJavaHome();
        if (jh != null) p.add(Path.of(jh, "bin").toString());
        p.addAll(List.of("/opt/homebrew/bin", "/usr/local/bin", "/usr/bin", "/bin"));
        String old = System.getenv("PATH"); if (old != null) p.add(old);
        return String.join(File.pathSeparator, p);
    }

    /** 随包精简 JDK 17 的 JAVA_HOME（后端进程的 java.home）；Appium UiAutomator2 驱动要求 JDK 11/17。 */
    private static String bundledJavaHome() {
        String jh = System.getProperty("java.home");
        if (jh == null || jh.isBlank()) return null;
        boolean win = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        Path java = Path.of(jh, "bin").resolve(win ? "java.exe" : "java");
        return Files.isRegularFile(java) ? jh : null;
    }

    private boolean appiumReady() {
        try {
            var c = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(2)).build();
            var r = c.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(appiumUrl + "/status")).timeout(java.time.Duration.ofSeconds(3)).build(),
                    java.net.http.HttpResponse.BodyHandlers.discarding());
            return r.statusCode() == 200;
        } catch (Exception e) { return false; }
    }

    /** 确保本机 Appium 在跑（没有就用 ~/.callfans/runtime/appium 里装好的启动）；返回 null=就绪，否则是可读的原因 */
    String ensureAppium() {
        boolean serverOk = AppiumRuntime.appiumCompatible(home);
        boolean driverOk = AppiumRuntime.driverCompatible(home);
        boolean pluginOk = AppiumRuntime.imagesPluginCompatible(home);
        if (appiumReady() && serverOk && driverOk && pluginOk && !appiumServerStartedBeforeDriver()) return null;
        synchronized (appiumLock) {
            boolean changed = false;
            // 先确保 Appium 服务端版本与 autoui master 对齐（Appium 3.9.1）；旧版/不匹配运行目录自动重装
            if (!AppiumRuntime.appiumCompatible(home)) {
                if (appiumReady()) stopAppiumServers();
                String err = ensureAppiumServer();
                if (err != null) return err;
                changed = true;
            }
            // Appium 只安装服务端时无法创建 Android 会话，必须先确保 UiAutomator2 驱动在当前 APPIUM_HOME 中
            if (!AppiumRuntime.driverCompatible(home)) {
                String err = ensureAppiumDriver();
                if (err != null) return err;
                changed = true;
            }
            // autoui 模板图片定位（AppiumBy.IMAGE）依赖 images 插件
            if (!AppiumRuntime.imagesPluginCompatible(home)) {
                String err = ensureImagesPlugin();
                if (err != null) return err;
                changed = true;
            }
            // 刚安装/升级服务端、驱动或插件，或当前 4723 上的服务早于它们启动，都必须重启 Appium 才能加载
            if (appiumReady() && (changed || appiumServerStartedBeforeDriver())) {
                log.info("重启 Appium 以加载驱动/images 插件…");
                stopAppiumServers();
            }
            if (appiumReady()) return null;
            List<String> base = AppiumRuntime.commandWith(home, "--address", "127.0.0.1",
                    "--port", String.valueOf(java.net.URI.create(appiumUrl).getPort()), "--base-path", "/wd/hub");
            if (base == null || base.isEmpty()) {
                Path appiumPkg = AppiumRuntime.appiumDir(home).resolve("node_modules").resolve("appium");
                return "Appium 没有安装（" + appiumPkg + "），也没有在 " + appiumUrl + " 运行的实例";
            }
            List<String> appiumCmd = new ArrayList<>(base);
            if (AppiumRuntime.imagesPluginCompatible(home)) appiumCmd.add("--use-plugins=images");
            String adb = adbExe();
            if (adb == null) return "找不到 adb";
            try {
                Path sdk = home.resolve("runtime/sdk/platform-tools"); Files.createDirectories(sdk);
                Path link = sdk.resolve(Path.of(adb).getFileName());
                if (!Files.exists(link)) Files.createSymbolicLink(link, Path.of(adb));
                Files.createDirectories(home.resolve("logs"));
                Files.createDirectories(AppiumRuntime.appiumHome(home));
                ProcessBuilder pb = new ProcessBuilder(appiumCmd)
                        .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(home.resolve("logs/appium.log").toFile()));
                Map<String, String> e = pb.environment();
                e.put("APPIUM_HOME", AppiumRuntime.appiumHome(home).toString());
                e.put("PATH", childPath());
                String javaHome = bundledJavaHome();
                if (javaHome != null) e.put("JAVA_HOME", javaHome);
                e.put("npm_config_cache", home.resolve("runtime/npm-cache").toString());
                e.put("ANDROID_HOME", home.resolve("runtime/sdk").toString()); e.put("ANDROID_SDK_ROOT", home.resolve("runtime/sdk").toString());
                e.put("ANDROID_ADB_SERVER_PORT", String.valueOf(adbPort()));
                appium = pb.start();
                try { Files.writeString(home.resolve("runtime/appium/appium.pid"), String.valueOf(appium.pid())); } catch (Exception ignored) { }
                for (int i = 0; i < 60; i++) { if (appiumReady()) { log.info("Appium 已启动（{}）", appiumUrl); return null; } if (!appium.isAlive()) break; Thread.sleep(1000); }
                return "Appium 启动失败，见 " + home.resolve("logs/appium.log");
            } catch (Exception ex) { return "Appium 启动异常：" + ex.getMessage(); }
        }
    }

    /** 安装/升级 Appium 服务端到 autoui master 对应版本；返回 null=成功。 */
    String ensureAppiumServer() {
        if (AppiumRuntime.appiumCompatible(home)) return null;
        Path node = AppiumRuntime.node(home);
        if (node == null) return "找不到 Node.js，无法安装 Appium " + AppiumRuntime.APPIUM_VERSION;
        String nodeV = "";
        try {
            Process p = new ProcessBuilder(node.toString(), "-v").redirectErrorStream(true).start();
            nodeV = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
            p.waitFor(15, TimeUnit.SECONDS);
        } catch (Exception ignored) { }
        if (!NodeRuntimeInstaller.versionSupported(nodeV)) {
            return "当前 Node.js " + nodeV + " 低于 autoui/Appium 3 要求（22.22.2+ / 24.15+ / 26+），请先安装 Node.js " + NodeRuntimeInstaller.NODE_VERSION;
        }
        Path prefix = AppiumRuntime.appiumDir(home);
        try {
            Files.createDirectories(prefix);
            Files.createDirectories(home.resolve("logs"));
        } catch (Exception ex) {
            return "准备 Appium 安装目录失败：" + ex.getMessage();
        }
        log.warn("未检测到兼容的 Appium {}，自动安装/升级…", AppiumRuntime.APPIUM_VERSION);
        List<String> npmBase = AppiumRuntime.npmCommand(home);
        String[] registries = {"https://registry.npmmirror.com", "https://registry.npmjs.org"};
        for (String reg : registries) {
            List<String> cmd = new ArrayList<>(npmBase);
            cmd.addAll(List.of("install", "--prefix", prefix.toString(), AppiumRuntime.APPIUM_PACKAGE,
                    "--no-audit", "--no-fund", "--registry", reg));
            int rc = runAppiumCli(cmd, reg, 900);
            if (rc == 0 && AppiumRuntime.appiumCompatible(home)) {
                log.info("Appium {} 自动安装/升级完成（源：{}）", AppiumRuntime.APPIUM_VERSION, reg);
                return null;
            }
        }
        return "Appium " + AppiumRuntime.APPIUM_VERSION + " 自动安装/升级失败，见 " + home.resolve("logs/appium.log");
    }

    /** 安装/升级 images 插件到 autoui master 对应版本；返回 null=成功。 */
    String ensureImagesPlugin() {
        if (AppiumRuntime.imagesPluginCompatible(home)) return null;
        try {
            Files.createDirectories(home.resolve("logs"));
            Files.createDirectories(AppiumRuntime.appiumHome(home));
        } catch (Exception ex) {
            return "准备 Appium 插件目录失败：" + ex.getMessage();
        }
        if (AppiumRuntime.imagesPluginInstalled(home)) {
            log.warn("检测到不兼容的 images 插件，先卸载…");
            List<String> un = AppiumRuntime.commandWith(home, "plugin", "uninstall", AppiumRuntime.IMAGES_PLUGIN_NAME);
            if (un == null || runAppiumCli(un, null, 120) != 0 || AppiumRuntime.imagesPluginInstalled(home)) {
                AppiumRuntime.removeImagesPluginFiles(home);
            }
            if (AppiumRuntime.imagesPluginInstalled(home)) {
                return "清理不兼容的 images 插件失败，见 " + home.resolve("logs/appium.log");
            }
        }
        List<String> base = AppiumRuntime.commandWith(home, "plugin", "install", "--source=npm", AppiumRuntime.IMAGES_PLUGIN_SPEC);
        if (base == null) return "Appium 缺少 images 插件，且找不到 Appium 可执行入口";
        log.warn("Appium 缺少 images 插件，自动安装 {}…", AppiumRuntime.IMAGES_PLUGIN_SPEC);
        String[] registries = {"https://registry.npmmirror.com", "https://registry.npmjs.org"};
        for (String reg : registries) {
            int rc = runAppiumCli(base, reg, 600);
            if (rc == 0 && AppiumRuntime.imagesPluginCompatible(home)) {
                log.info("images 插件 {} 自动安装完成（源：{}）", AppiumRuntime.IMAGES_PLUGIN_VERSION, reg);
                return null;
            }
        }
        return "Appium 缺少 images 插件，自动安装失败，见 " + home.resolve("logs/appium.log");
    }

    /** 找到属于本应用运行目录的 Appium 服务进程（包括旧版本遗留、当前进程未记录的进程）。 */
    private List<ProcessHandle> appiumProcesses() {
        List<ProcessHandle> out = new ArrayList<>();
        if (appium != null && appium.isAlive()) out.add(appium.toHandle());
        long self = ProcessHandle.current().pid();
        Path entry = AppiumRuntime.entry(home);
        String needle = entry == null ? null : entry.toString();
        boolean win = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        String cmpNeedle = needle == null ? null : (win ? needle.toLowerCase(Locale.ROOT) : needle);
        if (cmpNeedle != null) {
            ProcessHandle.allProcesses().forEach(ph -> {
                if (ph.pid() == self) return;
                try {
                    String cmd = ph.info().commandLine().orElse("");
                    if (cmd.isEmpty()) return;
                    String cmp = win ? cmd.toLowerCase(Locale.ROOT) : cmd;
                    if (cmp.contains(cmpNeedle) && !out.contains(ph)) out.add(ph);
                } catch (Exception ignored) { }
            });
        }
        try {
            Path pf = home.resolve("runtime/appium/appium.pid");
            if (Files.isRegularFile(pf)) {
                long pid = Long.parseLong(Files.readString(pf).trim());
                if (pid != self) {
                    ProcessHandle.of(pid).filter(ProcessHandle::isAlive).ifPresent(ph -> {
                        if (out.contains(ph)) return;
                        try {
                            String cmd = ph.info().commandLine().orElse("");
                            if (cmd.isEmpty() || (cmpNeedle != null && (win ? cmd.toLowerCase(Locale.ROOT) : cmd).contains(cmpNeedle))) out.add(ph);
                        } catch (Exception ignored) { }
                    });
                }
            }
        } catch (Exception ignored) { }
        return out;
    }

    /** 当前在跑的 Appium 服务是否早于驱动/images 插件安装时间启动（启动时没有加载它们，需要重启）。 */
    private boolean appiumServerStartedBeforeDriver() {
        try {
            java.time.Instant installed = null;
            for (Path marker : new Path[]{
                    AppiumRuntime.driverDir(home).resolve("package.json"),
                    AppiumRuntime.imagesPluginDir(home).resolve("package.json")}) {
                if (!Files.isRegularFile(marker)) continue;
                java.time.Instant t = Files.getLastModifiedTime(marker).toInstant();
                if (installed == null || t.isAfter(installed)) installed = t;
            }
            if (installed == null) return false;
            List<ProcessHandle> procs = appium != null && appium.isAlive() ? List.of(appium.toHandle()) : appiumProcesses();
            for (ProcessHandle ph : procs) {
                var started = ph.info().startInstant();
                if (started.isPresent() && started.get().isBefore(installed)) return true;
            }
        } catch (Exception ignored) { }
        return false;
    }

    /** 停掉本应用运行目录对应的所有 Appium 服务进程，等待端口释放。 */
    private void stopAppiumServers() {
        List<ProcessHandle> procs = appiumProcesses();
        for (ProcessHandle ph : procs) {
            try { ph.descendants().forEach(ProcessHandle::destroy); ph.destroy(); } catch (Exception ignored) { }
        }
        appium = null;
        try { Files.deleteIfExists(home.resolve("runtime/appium/appium.pid")); } catch (Exception ignored) { }
        for (int i = 0; i < 30 && appiumReady(); i++) sleepQuiet(250);
        for (ProcessHandle ph : procs) {
            if (ph.isAlive()) {
                try { ph.descendants().forEach(ProcessHandle::destroyForcibly); ph.destroyForcibly(); } catch (Exception ignored) { }
            }
        }
        for (int i = 0; i < 30 && appiumReady(); i++) sleepQuiet(250);
    }

    private static void sleepQuiet(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
    }

    /** 缺少 UiAutomator2 驱动时自动补装（已有旧版本运行目录升级上来时常见）；返回 null=成功。 */
    String ensureAppiumDriver() {
        if (AppiumRuntime.driverCompatible(home)) return null;
        try {
            Files.createDirectories(home.resolve("logs"));
            Files.createDirectories(AppiumRuntime.appiumHome(home));
        } catch (Exception ex) {
            return "准备 Appium 驱动目录失败：" + ex.getMessage();
        }
        // 已安装但版本不匹配（例如旧版 8.7.0 或 Appium 4 用的 10.x 驱动）时，Appium CLI 会拒绝重复安装，必须先卸载
        if (AppiumRuntime.driverInstalled(home)) {
            log.warn("检测到不兼容的 UiAutomator2 驱动，先卸载…");
            List<String> un = AppiumRuntime.commandWith(home, "driver", "uninstall", "uiautomator2");
            if (un == null || runAppiumCli(un, null, 120) != 0 || AppiumRuntime.driverInstalled(home)) {
                AppiumRuntime.removeDriverFiles(home);
            }
            if (AppiumRuntime.driverInstalled(home)) {
                return "清理不兼容的 UiAutomator2 驱动失败，见 " + home.resolve("logs/appium.log");
            }
        }
        List<String> base = AppiumRuntime.commandWith(home, "driver", "install", AppiumRuntime.UIAUTOMATOR2_DRIVER);
        if (base == null) return "Appium 缺少 UiAutomator2 驱动，且找不到 Appium 可执行入口";
        log.warn("Appium 缺少兼容的 UiAutomator2 驱动，自动安装…");
        String[] registries = {"https://registry.npmmirror.com", "https://registry.npmjs.org"};
        for (String reg : registries) {
            int rc = runAppiumCli(base, reg, 300);
            if (rc == 0 && AppiumRuntime.driverCompatible(home)) {
                log.info("UiAutomator2 驱动自动安装完成（源：{}）", reg);
                return null;
            }
        }
        return "Appium 缺少 UiAutomator2 驱动，自动安装失败，见 " + home.resolve("logs/appium.log");
    }

    /** 以正确的 APPIUM_HOME / PATH / npm 源执行 Appium CLI，输出追加到 logs/appium.log。返回退出码，超时/异常为 -1。 */
    private int runAppiumCli(List<String> cmd, String registry, int timeoutSec) {
        Process p = null;
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd)
                    .directory(AppiumRuntime.appiumDir(home).toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.appendTo(home.resolve("logs/appium.log").toFile()));
            Map<String, String> e = pb.environment();
            e.put("APPIUM_HOME", AppiumRuntime.appiumHome(home).toString());
            e.put("PATH", childPath());
            e.put("npm_config_cache", home.resolve("runtime/npm-cache").toString());
            if (registry != null) e.put("npm_config_registry", registry);
            p = pb.start();
            boolean done = p.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!done) {
                p.descendants().forEach(ProcessHandle::destroy);
                p.destroyForcibly();
                return -1;
            }
            return p.exitValue();
        } catch (Exception ex) {
            log.warn("运行 Appium CLI 失败：{}", ex.getMessage());
            if (p != null) p.destroyForcibly();
            return -1;
        }
    }

    /** 网络设备（ip:port）先在 Lite 专用 adb server 上连接；USB 设备不需要 */
    private String connectDevice(String device) {
        if (!device.contains(":")) return null;
        String adb = adbExe(); if (adb == null) return "找不到 adb";
        try {
            ProcessBuilder pb = new ProcessBuilder(adb, "connect", device).redirectErrorStream(true);
            pb.environment().put("ANDROID_ADB_SERVER_PORT", String.valueOf(adbPort()));
            Process p = pb.start(); String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            p.waitFor(15, TimeUnit.SECONDS);
            if (out.contains("connected to") || out.contains("already connected")) return null;
            return "adb 连接设备失败：" + out.trim();
        } catch (Exception e) { return "adb 连接异常：" + e.getMessage(); }
    }

    /**
     * 启动后自动把旧版内置框架 wheel 替换为带 OCR 子进程隔离的新 wheel（同版本 pip 不会自动重装）。
     * 仅在已有虚拟环境、版本号匹配但缺少 vision/ocr_worker.py 时执行，离线使用安装包内置 wheel，无需网络。
     */
    private volatile Thread frameworkUpgradeThread;

    @EventListener(ApplicationReadyEvent.class)
    public void upgradeBundledFrameworkIfNeeded() {
        Thread th = new Thread(() -> {
            try {
                if (scriptHome != null) return;
                if (PythonRuntimeInstaller.venvPython(home) == null) return;
                if (!PythonRuntimeInstaller.SMA_AUTOUI_VERSION.equals(PythonRuntimeInstaller.installedSmaAutouiVersion(home))) return;
                if (PythonRuntimeInstaller.installedHasOcrIsolation(home)) return;
                synchronized (LiteScriptRunner.class) {
                    if (PythonRuntimeInstaller.installedHasOcrIsolation(home)) return;
                    boolean anyRunning = jobs.values().stream()
                            .flatMap(j -> j.tasks.stream())
                            .anyMatch(x -> "Running".equals(x.state) || "Waiting".equals(x.state));
                    if (anyRunning) return;
                    PythonRuntimeInstaller.Target target = PythonRuntimeInstaller.target();
                    if (target == null || !PythonRuntimeInstaller.bundledWheelHasOcrIsolation(target)) return;
                    Path wheel = PythonRuntimeInstaller.releaseBundledWheel(home, target);
                    Path py = PythonRuntimeInstaller.venvPython(home);
                    if (wheel == null || py == null) return;
                    ProcessBuilder pb = new ProcessBuilder(py.toString(), "-m", "pip", "install",
                            "--disable-pip-version-check", "--no-input", "--progress-bar", "off",
                            "--force-reinstall", "--no-deps", wheel.toString())
                            .directory(home.resolve("runtime").toFile()).redirectErrorStream(true);
                    Process p = pb.start();
                    String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    boolean done = p.waitFor(120, java.util.concurrent.TimeUnit.SECONDS);
                    if (!done) p.destroyForcibly();
                    if (done && p.exitValue() == 0 && PythonRuntimeInstaller.installedHasOcrIsolation(home)) {
                        log.info("Python 运行环境框架已自动升级（OCR 子进程隔离）");
                    } else {
                        log.warn("自动升级 Python 运行环境框架失败：{}", out.strip());
                    }
                }
            } catch (Exception e) {
                log.warn("自动升级 Python 运行环境框架异常：{}", e.toString());
            }
        }, "lite-framework-upgrade");
        th.setDaemon(true);
        frameworkUpgradeThread = th;
        th.start();
    }

    private void execute(Job job, Task t, Path script, List<String[]> variables) {
        boolean gated = false, claimed = false;
        try {
            // 若启动时的框架自动升级还在进行，先等它完成（最多 30 秒），避免首个任务用旧 wheel 启动
            Thread up = frameworkUpgradeThread;
            if (up != null && up.isAlive()) {
                try { up.join(30_000); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
            }
            gate.acquire(); gated = true;
            if (t.cancelRequested) { finish(t, "Canceled", "取消"); return; }
            claimed = busyDevices.add(t.device);
            if (!claimed) { finish(t, "Failed", "设备正被另一个脚本占用"); return; }
            Path logDir = home.resolve("task-logs"); Files.createDirectories(logDir);
            t.logFile = logDir.resolve(t.id + ".log");
            String pre = ensureAppium();
            if (pre == null) pre = connectDevice(t.device);
            if (pre != null) { Files.writeString(t.logFile, "[lite] " + pre + "\n", StandardCharsets.UTF_8); finish(t, "Failed", pre); return; }
            if (t.cancelRequested) { finish(t, "Canceled", "取消"); return; }

            String[] hostPort = t.device.split(":");
            Path shim = home.resolve("runtime/lite_run.py"); Files.createDirectories(shim.getParent());
            try (InputStream in = LiteScriptRunner.class.getResourceAsStream("/lite/lite_run.py")) {
                byte[] b = in.readAllBytes();
                if (!Files.exists(shim) || !Arrays.equals(Files.readAllBytes(shim), b)) Files.write(shim, b);
            }
            List<String> cmd = new ArrayList<>(List.of(python(), "-u", shim.toString(), script.toString(),
                    "-j", job.id, "-d", t.device, "-p", "Android", "-u", appiumUrl));
            cmd.add("-a"); cmd.add(String.valueOf(adbPort()));
            cmd.add("-s"); cmd.add(String.valueOf(8200 + Math.floorMod(sysPort.getAndIncrement(), 800))); // UIA2 systemPort：并发任务不能撞
            cmd.add("-v"); cmd.add("{}");
            List<String> shown = new ArrayList<>(cmd);
            List<String> notes = new ArrayList<>();
            variables = adaptVariables(script, variables, notes);
            for (String[] v : variables) {
                cmd.add("-" + v[0]); cmd.add(v[1] == null ? "" : v[1]);
                shown.add("-" + v[0]); shown.add(SECRET_NAME.matcher(v[0]).matches() ? "***" : String.valueOf(v[1]));
            }
            Path work = scriptHome != null ? scriptHome : home.resolve("scripts"); Files.createDirectories(work);
            ProcessBuilder pb = new ProcessBuilder(cmd).directory(work.toFile()).redirectErrorStream(true);
            Map<String, String> env = pb.environment();
            env.put("PATH", childPath()); env.put("ANDROID_ADB_SERVER_PORT", String.valueOf(adbPort()));
            env.put("PYTHONUNBUFFERED", "1"); env.put("PYTHONIOENCODING", "utf-8");
            if (scriptHome != null) env.put("PYTHONPATH", scriptHome.toString());
            env.put("NOTIFY_ENABLED", "0"); env.put("PROXY_ENABLED", "0");
            env.put("SERVER_URL", serverUrl);
            env.put("REDIS_HOST", redisHost); env.put("REDIS_PORT", redisPort); env.put("REDIS_PASSWORD", redisPassword);
            env.put("DB_HOST", "127.0.0.1"); env.put("TDENGINE_HOST", "127.0.0.1"); // Lite 没有 MySQL/TDengine：快速失败，不去解析现网主机名
            env.put("NETWORK_MODE", "host");
            env.put("SMA_ARTIFACT_DIR", logDir.resolve(t.id + "-artifacts").toString());
            // 关闭 FrameHub 的 scrcpy H.264 / PyAV 原生后台解码线程：Lite 任务截图统一走 Appium 兜底，
            // 避免 PyAV/FFmpeg 原生库与 OCR 的 OpenCV/ONNX 原生库互相干扰或在后台线程崩溃。
            env.put("SMA_FRAME_HUB", "0");
            try (BufferedWriter w = Files.newBufferedWriter(t.logFile, StandardCharsets.UTF_8)) {
                if (job.notice != null && !job.notice.isBlank()) { w.write("[lite] " + job.notice); w.newLine(); }
                w.write("[lite] 启动: " + String.join(" ", shown)); w.newLine();
                for (String note : notes) { w.write("[lite] " + note); w.newLine(); }
                w.flush();
                t.startTime = System.currentTimeMillis(); t.state = "Running";
                Process p;
                try { p = pb.start(); } catch (IOException e) { w.write("[lite] 无法启动 Python：" + e.getMessage()); finish(t, "Failed", "无法启动 Python（" + python() + "）"); return; }
                t.process = p;
                // 任务开始执行即开始录屏（设备不支持时只记日志，不影响任务）
                if (recording != null) {
                    try { recording.start(t.id, t.device); } catch (Exception e) { log.debug("启动任务录屏失败：{}", e.toString()); }
                }
                if (t.cancelRequested) kill(p);
                Thread reader = new Thread(() -> {
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                        String line; long bytes = 0;
                        while ((line = r.readLine()) != null) {
                            if (line.length() > 8192) line = line.substring(0, 8192) + "…";
                            if (bytes < 50L * 1024 * 1024) { w.write(line); w.newLine(); w.flush(); bytes += line.length() + 1; }
                        }
                    } catch (IOException ignored) { }
                }, "lite-script-log"); reader.setDaemon(true); reader.start();
                boolean done = p.waitFor(timeoutHours, TimeUnit.HOURS);
                if (!done) { kill(p); reader.join(2000); finish(t, "Timeout", "超过 " + timeoutHours + " 小时"); return; }
                reader.join(2000);
                int code = p.exitValue();
                if (t.cancelRequested) finish(t, "Canceled", "取消");
                else if (code == 0) finish(t, "Successful", "");
                else finish(t, "Failed", "脚本退出码 " + code + lastLine(t.logFile));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); finish(t, "Failed", "被中断");
        } catch (Exception e) {
            log.warn("脚本执行异常 {}: {}", t.id, e.toString()); finish(t, "Failed", "执行器异常：" + e.getClass().getSimpleName());
        } finally {
            if (claimed) busyDevices.remove(t.device);
            if (gated) gate.release();
        }
    }

    private void finish(Task t, String state, String remark) {
        t.state = state; t.remark = remark; t.finishTime = System.currentTimeMillis();
        if (recording != null) {
            try { recording.stop(t.id); } catch (Exception e) { log.debug("结束任务录屏失败：{}", e.toString()); }
        }
        Job job = jobs.get(t.id.substring(0, t.id.lastIndexOf('-')));
        if (job != null && job.tasks.stream().noneMatch(x -> "Waiting".equals(x.state) || "Running".equals(x.state))) {
            String st = job.state(), jid = job.id; long end = t.finishTime / 1000;
            pool.submit(() -> notifyBackend(jid, st, end));
        }
    }

    /**
     * 作业全部结束后回调后端 {@code POST /social/device/task/callback}——旧 RPA 服务（Celery）跑完脚本就是这样通知 Java 的；
     * 后端据此发布「任务状态同步事件」，由 SyncTaskStatusListen 做终态处理（父任务置终态、设备池、风控、通知、释放槽位等）。
     * 以前 Lite 的执行器没有这一步，只有每 5 秒的扫描任务改子任务日志，父任务就一直停在「执行中」。
     * 回调只处理仍处于中间态的任务日志，所以要赶在扫描任务把子任务日志改掉之前（毫秒级）；任务日志还没绑上 rpaJobId 时先等（最多 30 秒）。
     */
    void notifyBackend(String jobId, String state, long endSeconds) {
        try {
            for (int i = 0; i < 60; i++) {
                Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM social_system_task_log WHERE rpa_job_id = ? AND task_status IN ('IN_EXECUTION','IN_QUEUE','BE_EXECUTED')", Integer.class, jobId);
                if (n != null && n > 0) break;
                Integer any = jdbc.queryForObject("SELECT COUNT(*) FROM social_system_task_log WHERE rpa_job_id = ?", Integer.class, jobId);
                if (any != null && any > 0) { log.info("任务回调：作业 {} 的任务日志已是终态，无需回调", jobId); return; }
                Thread.sleep(500);                       // 日志还没绑定 rpaJobId（极快结束的任务）：等一下
            }
            String body = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(Map.of("rpaJobId", jobId, "state", state.equals("Timeout") ? "Timeout" : state, "endTime", endSeconds));
            var req = java.net.http.HttpRequest.newBuilder(java.net.URI.create(serverUrl + "/social/device/task/callback"))
                    .timeout(java.time.Duration.ofSeconds(20)).header("Content-Type", "application/json")
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body)).build();
            var r = java.net.http.HttpClient.newHttpClient().send(req, java.net.http.HttpResponse.BodyHandlers.ofString());
            log.info("任务回调：作业 " + jobId + " state=" + state + " → HTTP " + r.statusCode());
        } catch (InterruptedException e) { Thread.currentThread().interrupt();
        } catch (Exception e) { log.warn("任务回调失败（扫描任务会兜底）：" + e.getMessage()); }
    }

    /** 取消指定设备（序列号/ip:port）上排队或运行中的脚本任务，不影响同作业其它设备。 */
    public int cancelDevice(String device) {
        if (device == null || device.isBlank()) return 0;
        int n = 0;
        for (Job job : jobs.values()) {
            for (Task t : job.tasks) {
                if (!device.equals(t.device)) continue;
                if (!"Waiting".equals(t.state) && !"Running".equals(t.state)) continue;
                t.cancelRequested = true;
                Process p = t.process;
                if (p != null) kill(p);
                n++;
            }
        }
        return n;
    }

    /** 取消：幂等；先标记，再杀整棵进程树（先 destroy，5 秒后强杀） */
    public boolean cancel(String jobId) {
        Job job = jobs.get(jobId);
        if (job == null) return false;
        for (Task t : job.tasks) {
            if (!"Waiting".equals(t.state) && !"Running".equals(t.state)) continue;
            t.cancelRequested = true;
            Process p = t.process;
            if (p != null) kill(p);
        }
        return true;
    }

    private void kill(Process p) {
        List<ProcessHandle> all = new ArrayList<>(); p.descendants().forEach(all::add);
        all.forEach(ProcessHandle::destroy); p.destroy();
        pool.submit(() -> {
            try { Thread.sleep(5000); } catch (InterruptedException ignored) { }
            all.forEach(ProcessHandle::destroyForcibly); if (p.isAlive()) p.destroyForcibly();
        });
    }

    public Job job(String id) { return jobs.get(id); }

    /** 该设备是否有运行中或排队中的脚本任务（集群 WiFi 直连前的忙碌判定）。 */
    public boolean isDeviceBusy(String device) {
        if (device == null) return false;
        if (busyDevices.contains(device)) return true;
        for (Job j : jobs.values()) {
            for (Task t : j.tasks) {
                if (device.equals(t.device) && ("Waiting".equals(t.state) || "Running".equals(t.state))) return true;
            }
        }
        return false;
    }

    /** 排队中 + 运行中的设备任务数（自动更新据此判断是否空闲）。 */
    public int activeCount() {
        int n = 0;
        for (Job j : jobs.values()) for (Task t : j.tasks) if ("Waiting".equals(t.state) || "Running".equals(t.state)) n++;
        return n;
    }

    public Optional<Job> jobByName(String name) { return jobs.values().stream().filter(j -> j.name.equals(name)).max(Comparator.comparingLong(j -> j.createTime)); }

    /** 日志里 TEXT_LINK>…<TEXT_LINK 之间的发帖链接 */
    public String link(String jobId) {
        Job job = jobs.get(jobId);
        if (job == null) return null;
        for (Task t : job.tasks) {
            if (t.logFile == null || !Files.isRegularFile(t.logFile)) continue;
            try (Stream<String> s = Files.lines(t.logFile, StandardCharsets.UTF_8)) {
                for (String line : (Iterable<String>) s::iterator) {
                    int a = line.indexOf("TEXT_LINK>"), b = line.indexOf("<TEXT_LINK");
                    if (a >= 0 && b > a) return line.substring(a + 10, b).trim();
                }
            } catch (IOException | java.io.UncheckedIOException ignored) { }
        }
        return null;
    }


    private static final Pattern SECRET_VALUE = Pattern.compile("(?i)(password|passwd|pwd|twofa|token|secret|api[_-]?key|authorization)([\"']?\\s*[:=]\\s*[\"']?)([^\\s\"',}&]+)");
    /** 日志展示前脱敏：名称含 password/token/secret/key 的值替换为 *** */
    static String redact(String text) { return SECRET_VALUE.matcher(text).replaceAll("$1$2***"); }

    private static String lastLine(Path f) {
        try {
            if (f == null || !Files.isRegularFile(f)) return "";
            long size = Files.size(f);
            try (RandomAccessFile r = new RandomAccessFile(f.toFile(), "r")) {
                long from = Math.max(0, size - 4096); r.seek(from);
                byte[] b = new byte[(int) (size - from)]; r.readFully(b);
                String[] lines = new String(b, StandardCharsets.UTF_8).split("\\R");
                for (int i = lines.length - 1; i >= 0; i--) {
                    String l = lines[i].trim();
                    if (!l.isEmpty() && !l.startsWith("File ") && !l.startsWith("^")) return "：" + redact(l.length() > 200 ? l.substring(0, 200) + "…" : l);
                }
            }
        } catch (IOException ignored) { }
        return "";
    }

    public record LogChunk(String text, long offset, boolean finished) { }

    /** 任务日志（从字节偏移 offset 起，最多 256KB；脱敏）。taskId = 「作业号-序号」。找不到返回 null。 */
    public LogChunk readLog(String rawTaskId, long offset) {
        final String taskId = rawTaskId != null && rawTaskId.matches("[0-9a-f-]{36}") ? rawTaskId + "-1" : rawTaskId; // 只给了作业号
        if (taskId == null || !taskId.matches("[0-9a-f-]{36}-\\d{1,4}")) return null;
        Path f = home.resolve("task-logs").resolve(taskId + ".log").normalize();
        if (!f.startsWith(home.resolve("task-logs").normalize())) return null;
        Job job = jobs.get(taskId.substring(0, taskId.lastIndexOf('-')));
        if (!Files.isRegularFile(f)) {
            // 还在排队、日志文件没建出来：返回空，让页面继续等
            if (job != null && job.tasks.stream().anyMatch(t -> t.id.equals(taskId) && "Waiting".equals(t.state))) return new LogChunk("", 0, false);
            return null;
        }
        boolean finished = true;
        if (job != null) for (Task t : job.tasks) if (t.id.equals(taskId)) finished = !("Waiting".equals(t.state) || "Running".equals(t.state));
        try (RandomAccessFile r = new RandomAccessFile(f.toFile(), "r")) {
            long size = r.length();
            long from = Math.min(Math.max(0, offset), size);
            int n = (int) Math.min(256 * 1024, size - from);
            byte[] b = new byte[n]; r.seek(from); r.readFully(b);
            // 不在多字节字符中间截断：回退到最后一个换行
            int end = n;
            if (from + n < size) { int i = n - 1; while (i > 0 && b[i] != '\n') i--; if (i > 0) end = i + 1; }
            String text = redact(new String(b, 0, end, StandardCharsets.UTF_8));
            long next = from + end;
            return new LogChunk(text, next, finished && next >= size);
        } catch (IOException e) { return null; }
    }

    /** 可用脚本清单（替代 getProcess） */
    public List<Map<String, String>> processes() {
        List<Map<String, String>> out = new ArrayList<>();
        try {
            for (Map<String, Object> r : jdbc.queryForList("SELECT rpa_id, name FROM social_rpa_process WHERE deleted = 0 AND rpa_id IS NOT NULL"))
                out.add(Map.of("id", String.valueOf(r.get("rpa_id")), "name", String.valueOf(r.get("name")), "version", "latest"));
        } catch (Exception ignored) { }
        return out;
    }

    @PreDestroy
    void shutdown() {
        if (appium != null) { appium.descendants().forEach(ProcessHandle::destroy); appium.destroy(); }
        try { Files.deleteIfExists(home.resolve("runtime/appium/appium.pid")); } catch (Exception ignored) { }
        jobs.values().forEach(j -> j.tasks.forEach(t -> { t.cancelRequested = true; Process p = t.process; if (p != null) { p.descendants().forEach(ProcessHandle::destroyForcibly); p.destroyForcibly(); } }));
        pool.shutdownNow();
    }

    public static String text(JsonNode n, String f) { return n != null && n.hasNonNull(f) ? n.get(f).asText() : null; }
}
