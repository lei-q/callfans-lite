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
 * Python 脚本环境一键安装（python-build-standalone CPython 3.12 + 虚拟环境 + pip 安装 sma-autoui 依赖，
 * 下载源可选国内镜像 / 官方源）；Node 只给下载指引（体积大、各平台安装方式不同）。
 */
@Service
public class LiteEnvService {
    private static final Logger log = LoggerFactory.getLogger(LiteEnvService.class);

    public record Item(String key, String name, boolean required, boolean installed, String version, String detail,
                       boolean canInstall, String guide, String url) { }

    public static final class Job {
        public volatile String state = "idle";          // idle | running | done | failed
        public volatile String message = "";
        /** 安装完成后已自动写入环境变量，需要重启应用后生效 */
        public volatile boolean restartRequired = false;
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
        // node（autoui master / Appium 3 要求 22.22.2+ / 24.15+ / 26+）
        String node = findExe("node");
        String nodeV = node == null ? "" : firstLine(exec(8, node, "-v"), "");
        boolean nodeOk = node != null && NodeRuntimeInstaller.versionSupported(nodeV);
        boolean canInstallNode = !nodeOk && NodeRuntimeInstaller.supported();
        out.add(new Item("node", "Node.js", false, nodeOk, nodeV,
                node == null ? "安装 Appium 需要（autoui 要求 Node.js 22.22.2+ / 24.15+ / 26+，推荐内置 " + NodeRuntimeInstaller.NODE_VERSION + "）"
                        : (nodeOk ? node : "当前 Node.js " + nodeV + " 低于 Appium 3 / autoui 要求（22.22.2+ / 24.15+ / 26+）：" + node),
                canInstallNode,
                canInstallNode
                        ? "点「下载安装」自动下载 Node.js " + NodeRuntimeInstaller.NODE_VERSION + "（满足 22.22.2+ / 24.15+ / 26+）免安装版（约 30MB，国内镜像 + 官方源校验哈希），安装到 ~/.callfans/runtime/node 并自动加入 PATH。"
                        : "请安装 Node.js 22.22.2+ / 24.15+ / 26+（推荐点下载安装 " + NodeRuntimeInstaller.NODE_VERSION + "），装好后点「重新检测」。",
                "https://nodejs.org/zh-cn/download"));
        // appium（autoui master：Appium 3.x + UiAutomator2 8.x + images 插件 5.x）
        Path entry = AppiumRuntime.entry(home);
        boolean serverInstalled = AppiumRuntime.installed(home);
        boolean serverCompatible = serverInstalled && AppiumRuntime.appiumCompatible(home);
        boolean driver = AppiumRuntime.driverCompatible(home);
        boolean plugin = AppiumRuntime.imagesPluginCompatible(home);
        boolean local = serverCompatible && driver && plugin;
        // 本地已装 Appium 包但版本/驱动/插件不匹配时，即使 4723 上还挂着旧服务进程也不能算就绪
        boolean running = !serverInstalled && appiumRunning();
        String av = AppiumRuntime.appiumVersion(home);
        if (av == null) av = "";
        String appiumDetail;
        if (local) appiumDetail = entry.toString();
        else if (serverInstalled && !serverCompatible)
            appiumDetail = "Appium 版本不匹配（当前 " + av + "，需要 " + AppiumRuntime.APPIUM_VERSION + "），请点「下载安装」重装";
        else if (serverCompatible && !driver)
            appiumDetail = "缺少兼容的 UiAutomator2 驱动（需要 " + AppiumRuntime.UIAUTOMATOR2_VERSION + "），请点「下载安装」自动补装";
        else if (serverCompatible && !plugin)
            appiumDetail = "缺少 images 插件（需要 @" + "appium/images-plugin " + AppiumRuntime.IMAGES_PLUGIN_VERSION + "），请点「下载安装」自动补装";
        else if (running) appiumDetail = "检测到已在 " + appiumUrl + " 运行的 Appium";
        else appiumDetail = "执行脚本任务需要";
        out.add(new Item("appium", "Appium", true, local || running, av,
                appiumDetail,
                !(local || running) && node != null,
                node == null ? "先安装 Node.js（26.15.1），再回来点「下载安装」。"
                        : (nodeOk ? "点「下载安装」自动安装 Appium " + AppiumRuntime.APPIUM_VERSION + " + UiAutomator2 驱动 "
                        + AppiumRuntime.UIAUTOMATOR2_VERSION + " + images 插件 " + AppiumRuntime.IMAGES_PLUGIN_VERSION + "（约 150MB，需要联网，几分钟）。"
                        : "先升级 Node.js 到 22.22.2+ / 24.15+ / 26+，再安装 Appium。"),
                "https://appium.io/docs/zh/latest/quickstart/install/"));
        // python / 脚本环境
        LiteScriptRunner r = runner.getIfAvailable();
        String problem = r == null ? "脚本执行器未启用" : r.problem();
        boolean canInstallPython = r != null && r.canInstallRuntime();
        out.add(new Item("python", "Python 脚本环境", true, problem.isEmpty(), "", problem.isEmpty() ? "已就绪（sma-autoui " + PythonRuntimeInstaller.SMA_AUTOUI_VERSION + "）" : problem, canInstallPython,
                canInstallPython
                        ? "点「下载安装」自动下载 Python 3.12（免安装版），创建运行环境并安装内置的 sma-autoui " + PythonRuntimeInstaller.SMA_AUTOUI_VERSION + " 加固包及依赖到 ~/.callfans/runtime/py（约 300MB，需要联网，几分钟）；下载慢可切换下载源（国内镜像 / 官方源）。"
                        : "需要 Python 3.12 与 sma-autoui 依赖和脚本目录，放到 ~/.callfans/runtime/py 与 ~/.callfans/runtime/scripts（或联系管理员提供环境包）。",
                "https://www.python.org/downloads/"));
        return out;
    }

    /** 根据已安装的运行时重新生成环境变量配置（env.json / env.sh / shell 配置 / Windows 用户环境变量）。 */
    public Map<String, Object> configureEnv() {
        LiteEnvConfigurator.Plan plan = LiteEnvConfigurator.configure(home);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("vars", plan.vars());
        out.put("pathDirs", plan.pathDirs());
        out.put("restartRequired", true);
        out.put("message", "环境变量已配置，请重启应用后生效");
        return out;
    }

    // ---------------- 一键安装 ----------------

    public Job job(String key) { return jobs.computeIfAbsent(key, k -> new Job()); }

    /** 启动后台安装（下载源默认自动：国内镜像优先，失败换官方源）；已在运行则直接返回当前状态。 */
    public Job install(String key) {
        return install(key, "auto");
    }

    /**
     * 启动后台安装。source 只对 python 生效：auto / mirror（国内镜像优先）/ official（官方源优先），
     * 选定的源失败时会自动换另一个。
     */
    public Job install(String key, String source) {
        if (!key.equals("adb") && !key.equals("appium") && !key.equals("python") && !key.equals("node")) throw new IllegalArgumentException("不支持一键安装：" + key);
        String src = (key.equals("python") || key.equals("node")) ? PythonRuntimeInstaller.normalizeSource(source) : "auto";
        Job j = job(key);
        synchronized (j) {
            if ("running".equals(j.state)) return j;
            j.state = "running"; j.message = "开始…"; j.lines.clear(); j.restartRequired = false;
        }
        Thread t = new Thread(() -> {
            try {
                if (key.equals("adb")) installAdb(j);
                else if (key.equals("appium")) installAppium(j);
                else if (key.equals("node")) installNode(j, src);
                else installPython(j, src);
                LiteEnvConfigurator.Plan plan = LiteEnvConfigurator.configure(home);
                j.add("已自动配置环境变量" + (plan.empty() ? "" : "：" + String.join("、", plan.vars().keySet())
                        + (plan.pathDirs().isEmpty() ? "" : "，并加入 PATH")));
                j.restartRequired = true;
                j.state = "done"; j.message = "安装完成，已自动配置环境变量，请重启应用后生效";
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
        String node = findExe("node");
        if (node == null) throw new IllegalStateException("没有找到 Node.js，请先安装 Node.js " + NodeRuntimeInstaller.NODE_VERSION);
        String nodeV = firstLine(exec(8, node, "-v"), "");
        if (!NodeRuntimeInstaller.versionSupported(nodeV)) {
            throw new IllegalStateException("当前 Node.js " + nodeV + " 低于 autoui/Appium 3 要求（22.22.2+ / 24.15+ / 26+），请先升级 Node.js 到 " + NodeRuntimeInstaller.NODE_VERSION);
        }
        Path prefix = home.resolve("runtime/appium");
        Files.createDirectories(prefix);
        String[] registries = {"https://registry.npmmirror.com", "https://registry.npmjs.org"};
        List<String> npmCmd = AppiumRuntime.npmCommand(home);
        boolean ok = false;
        for (String reg : registries) {
            j.add("安装 Appium " + AppiumRuntime.APPIUM_VERSION + "（源：" + reg + "）…");
            List<String> cmd = new ArrayList<>(npmCmd);
            cmd.addAll(List.of("install", "--prefix", prefix.toString(), AppiumRuntime.APPIUM_PACKAGE,
                    "--no-audit", "--no-fund", "--registry", reg));
            if (run(j, 900, prefix, cmd.toArray(String[]::new)) == 0
                    && AppiumRuntime.appiumCompatible(home)) { ok = true; break; }
            j.add("这个源失败了，换下一个…");
        }
        if (!ok) throw new IllegalStateException("npm 安装 Appium " + AppiumRuntime.APPIUM_VERSION + " 失败（网络或权限问题，详见日志）");
        List<String> appiumCmd = AppiumRuntime.commandWith(home, "driver", "install", AppiumRuntime.UIAUTOMATOR2_DRIVER);
        if (appiumCmd == null) throw new IllegalStateException("安装后没有找到 appium 可执行入口（node_modules/appium/package.json 或 .bin）");
        Files.createDirectories(AppiumRuntime.appiumHome(home));
        if (AppiumRuntime.driverInstalled(home) && !AppiumRuntime.driverCompatible(home)) {
            j.add("检测到不兼容的 UiAutomator2 驱动，先卸载…");
            List<String> un = AppiumRuntime.commandWith(home, "driver", "uninstall", "uiautomator2");
            if (un == null || run(j, 300, prefix, un.toArray(String[]::new)) != 0 || AppiumRuntime.driverInstalled(home)) {
                AppiumRuntime.removeDriverFiles(home);
                j.add("已清理不兼容的驱动目录");
            }
            if (AppiumRuntime.driverInstalled(home))
                throw new IllegalStateException("清理不兼容的 UiAutomator2 驱动失败（详见日志）");
        }
        boolean driverOk = false;
        for (String reg : registries) {
            j.add("安装 UiAutomator2 驱动 " + AppiumRuntime.UIAUTOMATOR2_VERSION + "（源：" + reg + "）…");
            if (run(j, 900, prefix, Map.of("npm_config_registry", reg), appiumCmd.toArray(String[]::new)) == 0
                    && AppiumRuntime.driverCompatible(home)) { driverOk = true; break; }
            j.add("这个源失败了，换下一个…");
        }
        if (!driverOk) throw new IllegalStateException("安装 UiAutomator2 驱动 " + AppiumRuntime.UIAUTOMATOR2_VERSION + " 失败（详见日志）");
        // images 插件：autoui 的模板图片定位（AppiumBy.IMAGE）必需
        if (AppiumRuntime.imagesPluginInstalled(home) && !AppiumRuntime.imagesPluginCompatible(home)) {
            j.add("检测到不兼容的 images 插件，先卸载…");
            List<String> un = AppiumRuntime.commandWith(home, "plugin", "uninstall", AppiumRuntime.IMAGES_PLUGIN_NAME);
            if (un == null || run(j, 300, prefix, un.toArray(String[]::new)) != 0 || AppiumRuntime.imagesPluginInstalled(home)) {
                AppiumRuntime.removeImagesPluginFiles(home);
                j.add("已清理不兼容的 images 插件目录");
            }
            if (AppiumRuntime.imagesPluginInstalled(home))
                throw new IllegalStateException("清理不兼容的 images 插件失败（详见日志）");
        }
        boolean pluginOk = AppiumRuntime.imagesPluginCompatible(home);
        if (!pluginOk) {
            List<String> installPlugin = AppiumRuntime.commandWith(home, "plugin", "install", "--source=npm", AppiumRuntime.IMAGES_PLUGIN_SPEC);
            if (installPlugin == null) throw new IllegalStateException("找不到 Appium 可执行入口，无法安装 images 插件");
            for (String reg : registries) {
                j.add("安装 images 插件 " + AppiumRuntime.IMAGES_PLUGIN_VERSION + "（源：" + reg + "）…");
                if (run(j, 600, prefix, Map.of("npm_config_registry", reg), installPlugin.toArray(String[]::new)) == 0
                        && AppiumRuntime.imagesPluginCompatible(home)) { pluginOk = true; break; }
                j.add("这个源失败了，换下一个…");
            }
        }
        if (!pluginOk) throw new IllegalStateException("安装 images 插件 " + AppiumRuntime.IMAGES_PLUGIN_VERSION + " 失败（详见日志）");
        j.add("Appium 环境已就绪：Appium " + AppiumRuntime.APPIUM_VERSION + " + UiAutomator2 " + AppiumRuntime.UIAUTOMATOR2_VERSION
                + " + images " + AppiumRuntime.IMAGES_PLUGIN_VERSION);
    }

    private void installNode(Job j, String source) throws Exception {
        Path runtime = home.resolve("runtime");
        Files.createDirectories(runtime);
        j.add("正在安装 Node.js " + NodeRuntimeInstaller.NODE_VERSION + "（" + source + "）…");
        Path dir = NodeRuntimeInstaller.ensureNode(runtime, source, j::add);
        j.add("Node.js 已安装到 " + dir);
    }

    private void installPython(Job j, String source) throws Exception {
        Path runtime = home.resolve("runtime");
        Files.createDirectories(runtime);
        // 1) 基础 Python 3.12（python-build-standalone，固定版本 + sha256；国内镜像 / 官方源由 source 决定）
        Path base = PythonRuntimeInstaller.ensureBasePython(runtime, source, j::add);
        // 2) 虚拟环境 runtime/py（先建到临时目录，成功后整体搬过去，失败不留下半成品）
        Path venv = runtime.resolve("py");
        boolean createdVenv = false;
        Path py = PythonRuntimeInstaller.venvPython(home);
        if (py == null) {
            Path tmp = runtime.resolve(".py-venv-tmp");
            PythonRuntimeInstaller.deleteRecursively(tmp);
            j.add("创建 Python 虚拟环境（" + venv + "）…");
            if (run(j, 300, runtime, base.toString(), "-m", "venv", "--clear", tmp.toString()) != 0)
                throw new IllegalStateException("创建 Python 虚拟环境失败（详见日志）");
            if (PythonRuntimeInstaller.venvPythonIn(tmp) == null)
                throw new IllegalStateException("虚拟环境创建后没有找到 python 可执行文件");
            PythonRuntimeInstaller.deleteRecursively(venv);
            try {
                Files.move(tmp, venv, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.io.IOException e) {
                Files.move(tmp, venv, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            py = PythonRuntimeInstaller.venvPython(home);
            if (py == null) throw new IllegalStateException("虚拟环境创建后没有找到 python 可执行文件");
            createdVenv = true;
        } else {
            j.add("检测到已有运行时目录 " + venv + "，直接安装 / 修复依赖…");
        }
        // 已有虚拟环境可能由 uv 等工具创建且没有 pip（uv venv 默认不装 pip），先补上
        if (run(j, 60, runtime, py.toString(), "-m", "pip", "--version") != 0) {
            j.add("当前 Python 虚拟环境没有 pip，正在初始化 pip…");
            if (run(j, 180, runtime, py.toString(), "-m", "ensurepip", "--upgrade") != 0
                    || run(j, 60, runtime, py.toString(), "-m", "pip", "--version") != 0) {
                if (createdVenv) PythonRuntimeInstaller.deleteRecursively(venv);
                throw new IllegalStateException("Python 虚拟环境缺少 pip 且初始化失败（详见日志）");
            }
        }
        // 3) 安装随包内置的 sma-autoui 加固 wheel（不联网下载框架本体），再用 pip 补齐第三方依赖
        Path wheel = PythonRuntimeInstaller.releaseBundledWheel(home, PythonRuntimeInstaller.target());
        if (wheel == null) {
            if (createdVenv) PythonRuntimeInstaller.deleteRecursively(venv);
            throw new IllegalStateException("安装包里没有当前平台的内置 sma-autoui wheel（需要 " +
                    PythonRuntimeInstaller.WHEEL_RESOURCE_PATTERN + " 对应平台文件）");
        }
        j.add("安装内置框架 sma-autoui " + PythonRuntimeInstaller.SMA_AUTOUI_VERSION + "（" + wheel.getFileName() + "）及依赖…");
        // 已有环境里装的是同版本旧 wheel（缺少 OCR 子进程隔离修复）时，pip 会认为已满足而跳过安装；
        // 这里仅在缺少隔离文件时用 --force-reinstall --no-deps 替换框架本体（第三方依赖已存在，无需重装）。
        boolean requireOcrIsolation = PythonRuntimeInstaller.bundledWheelHasOcrIsolation(PythonRuntimeInstaller.target());
        boolean forceFrameworkReinstall = !createdVenv && requireOcrIsolation && !PythonRuntimeInstaller.installedHasOcrIsolation(home);
        boolean ok = false;
        for (String index : PythonRuntimeInstaller.pipIndexes(source)) {
            j.add("pip 安装内置 wheel 及依赖（pip 源：" + index + "）…");
            List<String> pipCmd = new ArrayList<>(List.of(py.toString(), "-m", "pip", "install",
                    "--disable-pip-version-check", "--no-input", "--progress-bar", "off", "--upgrade"));
            if (forceFrameworkReinstall) {
                pipCmd.add("--force-reinstall");
                pipCmd.add("--no-deps");
            }
            pipCmd.add("-i"); pipCmd.add(index); pipCmd.add(wheel.toString());
            int rc = run(j, 2400, runtime, pipCmd.toArray(String[]::new));
            if (rc == 0) { ok = true; break; }
            j.add("这个 pip 源失败了，换下一个…");
        }
        if (!ok) {
            if (createdVenv) PythonRuntimeInstaller.deleteRecursively(venv);
            throw new IllegalStateException("pip 安装内置 sma-autoui wheel 及依赖失败（网络或权限问题，详见日志）");
        }
        String want = PythonRuntimeInstaller.SMA_AUTOUI_VERSION;
        int check = run(j, 120, runtime, py.toString(), "-c",
                "import importlib.metadata as m, importlib.util, sys; sys.exit(0 if importlib.util.find_spec('sma_autoui') is not None and m.version('sma-autoui') == '"
                        + want + "' else 1)");
        if (check != 0) {
            if (createdVenv) PythonRuntimeInstaller.deleteRecursively(venv);
            throw new IllegalStateException("安装完成但无法导入 sma_autoui " + want + "（详见日志）");
        }
        if (requireOcrIsolation && !PythonRuntimeInstaller.installedHasOcrIsolation(home)) {
            if (createdVenv) PythonRuntimeInstaller.deleteRecursively(venv);
            throw new IllegalStateException("安装的内置 wheel 缺少 OCR 子进程隔离文件（vision/ocr_worker.py），请使用最新安装包");
        }
        j.add("Python 脚本环境已安装（sma-autoui " + want + "）：" + py);
    }

    private int run(Job j, int timeoutSec, Path dir, String... cmd) throws Exception {
        return run(j, timeoutSec, dir, Map.of(), cmd);
    }

    private int run(Job j, int timeoutSec, Path dir, Map<String, String> extraEnv, String... cmd) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true);
        Map<String, String> e = pb.environment();
        e.put("PATH", path());
        e.put("APPIUM_HOME", AppiumRuntime.appiumHome(home).toString());
        e.put("npm_config_cache", home.resolve("runtime/npm-cache").toString());
        e.putAll(extraEnv);
        e.put("PIP_CACHE_DIR", home.resolve("runtime/pip-cache").toString());
        e.put("PIP_DISABLE_PIP_VERSION_CHECK", "1");
        e.put("PYTHONUNBUFFERED", "1");
        e.put("PYTHONIOENCODING", "utf-8");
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
        List<String> d = new ArrayList<>(List.of(home.resolve("runtime/node/bin").toString(), home.resolve("runtime/node").toString(),
                "/opt/homebrew/bin", "/usr/local/bin", "/usr/bin", "/bin"));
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
