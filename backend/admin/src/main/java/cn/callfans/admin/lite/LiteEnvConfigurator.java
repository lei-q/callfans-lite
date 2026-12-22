package cn.callfans.admin.lite;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 运行环境下载完成后自动配置环境变量：
 * <ul>
 *   <li>生成 {@code <home>/runtime/env.json}，桌面外壳启动内置后端时读取并注入；</li>
 *   <li>macOS/Linux：写入 {@code runtime/env.sh} 并接入用户 shell 配置，同时用 {@code launchctl setenv} 更新当前登录会话；</li>
 *   <li>Windows：写入当前用户注册表环境变量（HKCU\Environment）。</li>
 * </ul>
 * 环境变量变更只对新启动的进程生效，因此安装完成后由界面提示用户重启应用。
 */
public final class LiteEnvConfigurator {
    public static final String MARK_BEGIN = "# >>> CallFans Lite runtime env >>>";
    public static final String MARK_END = "# <<< CallFans Lite runtime env <<<";

    public record Plan(List<String> pathDirs, Map<String, String> vars) {
        public boolean empty() { return pathDirs.isEmpty() && vars.isEmpty(); }
    }

    private LiteEnvConfigurator() { }

    /** 扫描 home/runtime 下已安装的组件，生成需要追加的环境变量。 */
    public static Plan buildPlan(Path home) {
        Path runtime = home.resolve("runtime").toAbsolutePath().normalize();
        List<String> dirs = new ArrayList<>();
        boolean win = isWindows();
        String exe = win ? ".exe" : "";
        Path adbDir = runtime.resolve("adb");
        Path adb = adbDir.resolve("adb" + exe);
        if (Files.isRegularFile(adb)) {
            addDir(dirs, adbDir);
            ensureAndroidSdk(runtime, adbDir, win);
            Path bin = runtime.resolve("bin");
            if (Files.isDirectory(bin)) addDir(dirs, bin);
        }
        Path nodeDir = runtime.resolve("node");
        Path nodeBin = nodeDir.resolve("bin");
        if (Files.isDirectory(nodeBin)) addDir(dirs, nodeBin);
        if (Files.isRegularFile(nodeDir.resolve(win ? "node.exe" : "node"))) addDir(dirs, nodeDir);
        Path appiumBin = runtime.resolve("appium").resolve("node_modules").resolve(".bin");
        if (Files.isExecutable(appiumBin.resolve(win ? "appium.cmd" : "appium")) || Files.isExecutable(appiumBin.resolve("appium"))) {
            addDir(dirs, appiumBin);
        }
        Path venv = runtime.resolve("py");
        Path pyBin = venv.resolve(win ? "Scripts" : "bin");
        if (Files.isDirectory(pyBin) && (Files.isRegularFile(pyBin.resolve("python.exe")) || Files.isRegularFile(pyBin.resolve("python"))
                || Files.isRegularFile(pyBin.resolve("python3")))) {
            addDir(dirs, pyBin);
        }
        Map<String, String> vars = new LinkedHashMap<>();
        if (Files.isRegularFile(adb)) {
            vars.put("ANDROID_HOME", runtime.resolve("sdk").toString());
            vars.put("ANDROID_SDK_ROOT", runtime.resolve("sdk").toString());
        }
        if (Files.isDirectory(runtime.resolve("appium"))) {
            vars.put("APPIUM_HOME", runtime.resolve("appium").resolve("home").toString());
        }
        if (Files.isDirectory(pyBin)) {
            vars.put("VIRTUAL_ENV", venv.toString());
        }
        return new Plan(List.copyOf(dirs), vars);
    }

    /** 下载安装完成后调用：写配置文件并（默认）更新系统用户环境变量。 */
    public static Plan configure(Path home) {
        return configure(home, true);
    }

    static Plan configure(Path home, boolean updateSystem) {
        return configure(home, updateSystem, Path.of(System.getProperty("user.home", "")));
    }

    static Plan configure(Path home, boolean updateSystem, Path userHome) {
        Plan plan = buildPlan(home);
        Path runtime = home.resolve("runtime").toAbsolutePath().normalize();
        try {
            Files.createDirectories(runtime);
            writeEnvJson(runtime, plan);
            if (!isWindows()) {
                Path envSh = runtime.resolve("env.sh");
                Files.writeString(envSh, shellScript(plan), StandardCharsets.UTF_8);
                List<Path> profiles = new ArrayList<>();
                for (String name : new String[]{".zshrc", ".zprofile", ".bashrc", ".bash_profile"}) {
                    Path p = userHome.resolve(name);
                    if (Files.isRegularFile(p)) profiles.add(p);
                }
                if (profiles.isEmpty()) profiles.add(userHome.resolve(".zshrc"));
                for (Path profile : profiles) sourceEnvScript(profile, envSh);
                if (updateSystem) applyUnixSession(plan);
            } else if (updateSystem) {
                applyWindowsUserEnv(plan);
            }
        } catch (Exception e) {
            // 配置失败不覆盖安装成功结果；日志里可查
            System.err.println("[lite-env] 自动配置环境变量失败: " + e.getMessage());
        }
        return plan;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static void addDir(List<String> out, Path dir) {
        String s = dir.toString();
        if (!out.contains(s)) out.add(s);
    }

    /** Android 工具默认找 $ANDROID_HOME/platform-tools/adb：把已下载的 adb 链接/复制过去。 */
    private static void ensureAndroidSdk(Path runtime, Path adbDir, boolean win) {
        try {
            Path tools = runtime.resolve("sdk").resolve("platform-tools");
            Files.createDirectories(tools);
            if (win) {
                for (String name : new String[]{"adb.exe", "AdbWinApi.dll", "AdbWinUsbApi.dll"}) {
                    Path src = adbDir.resolve(name);
                    if (!Files.isRegularFile(src)) continue;
                    Path dst = tools.resolve(name);
                    if (Files.exists(dst) && Files.size(dst) == Files.size(src)) continue;
                    Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
                }
            } else {
                Path src = adbDir.resolve("adb");
                Path dst = tools.resolve("adb");
                if (Files.isSymbolicLink(dst) || Files.exists(dst)) {
                    try { Files.delete(dst); } catch (IOException ignored) { }
                }
                try {
                    Files.createSymbolicLink(dst, src);
                } catch (Exception e) {
                    Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
                    dst.toFile().setExecutable(true, false);
                }
            }
        } catch (Exception ignored) { }
    }

    private static void writeEnvJson(Path runtime, Plan plan) throws IOException {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("path", plan.pathDirs());
        out.put("vars", plan.vars());
        Files.writeString(runtime.resolve("env.json"), new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(out), StandardCharsets.UTF_8);
    }

    private static String shellQuote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    static String shellScript(Plan plan) {
        StringBuilder b = new StringBuilder("# CallFans Lite 自动生成：运行环境环境变量（请勿手改）\n");
        for (var e : plan.vars().entrySet()) {
            b.append("export ").append(e.getKey()).append('=').append(shellQuote(e.getValue())).append('\n');
        }
        if (!plan.pathDirs().isEmpty()) {
            String joined = String.join(":", plan.pathDirs());
            b.append("_cf_lite_paths=").append(shellQuote(joined)).append('\n');
            b.append("case \":$PATH:\" in *\":$_cf_lite_paths:\"*) ;; *) export PATH=\"$_cf_lite_paths:$PATH\";; esac\n");
            b.append("unset _cf_lite_paths\n");
        }
        return b.toString();
    }

    static String upsertProfileBlock(String existing, String block) {
        String nl = existing == null ? "" : existing;
        int begin = nl.indexOf(MARK_BEGIN);
        int end = nl.indexOf(MARK_END);
        if (begin >= 0 && end > begin) {
            end += MARK_END.length();
            if (end < nl.length() && nl.charAt(end) == '\n') end++;
            return nl.substring(0, begin) + block + (end < nl.length() ? nl.substring(end) : "");
        }
        String prefix = nl.isEmpty() || nl.endsWith("\n") ? nl : nl + "\n";
        return prefix + (prefix.isEmpty() ? "" : "\n") + block;
    }

    private static void sourceEnvScript(Path profile, Path envSh) {
        try {
            String existing = Files.isRegularFile(profile) ? Files.readString(profile, StandardCharsets.UTF_8) : "";
            String block = MARK_BEGIN + "\n"
                    + "[ -f " + shellQuote(envSh.toString()) + " ] && . " + shellQuote(envSh.toString()) + "\n"
                    + MARK_END + "\n";
            String updated = upsertProfileBlock(existing, block);
            if (!updated.equals(existing)) Files.writeString(profile, updated, StandardCharsets.UTF_8);
        } catch (Exception ignored) { }
    }

    private static void applyUnixSession(Plan plan) {
        try {
            if (!Files.isExecutable(Path.of("/usr/bin/launchctl"))) return; // 仅 macOS
            Map<String, String> env = new LinkedHashMap<>(plan.vars());
            if (!plan.pathDirs().isEmpty()) {
                String current = System.getenv("PATH");
                Set<String> parts = new LinkedHashSet<>(plan.pathDirs());
                if (current != null) for (String p : current.split(java.io.File.pathSeparator)) if (!p.isBlank()) parts.add(p);
                env.put("PATH", String.join(java.io.File.pathSeparator, parts));
            }
            for (var e : env.entrySet()) {
                new ProcessBuilder("/bin/launchctl", "setenv", e.getKey(), e.getValue()).redirectErrorStream(true).start().waitFor();
            }
        } catch (Exception ignored) { }
    }

    private static void applyWindowsUserEnv(Plan plan) {
        try {
            if (!plan.pathDirs().isEmpty()) {
                String oldPath = readWindowsUserPath();
                List<String> parts = new ArrayList<>(plan.pathDirs());
                Set<String> seen = new LinkedHashSet<>();
                for (String p : parts) seen.add(p.toLowerCase(Locale.ROOT));
                if (oldPath != null) for (String p : oldPath.split(";")) {
                    if (!p.isBlank() && seen.add(p.toLowerCase(Locale.ROOT))) parts.add(p);
                }
                writeWindowsUserVar("PATH", String.join(";", parts), true);
            }
            for (var e : plan.vars().entrySet()) writeWindowsUserVar(e.getKey(), e.getValue(), false);
        } catch (Exception ignored) { }
    }

    private static String readWindowsUserPath() {
        try {
            Process p = new ProcessBuilder("reg", "query", "HKCU\\Environment", "/v", "PATH").redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            p.waitFor();
            for (String line : out.split("\\R")) {
                if (!line.contains("PATH")) continue;
                int i = line.indexOf("REG_EXPAND_SZ");
                int len = "REG_EXPAND_SZ".length();
                if (i < 0) { i = line.indexOf("REG_SZ"); len = "REG_SZ".length(); }
                if (i >= 0) return line.substring(i + len).trim();
            }
        } catch (Exception ignored) { }
        return null;
    }

    private static void writeWindowsUserVar(String name, String value, boolean expand) throws Exception {
        String type = expand ? "REG_EXPAND_SZ" : "REG_SZ";
        Process p = new ProcessBuilder("reg", "add", "HKCU\\Environment", "/v", name, "/t", type, "/d", value, "/f")
                .redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        p.waitFor();
    }
}
