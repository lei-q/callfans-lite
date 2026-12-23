package cn.callfans.admin.lite;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Appium 启动命令解析（跨平台）：
 * npm 在 Windows 上生成的 {@code node_modules/.bin/appium} 是 Unix shell 脚本，直接 CreateProcess 会报
 * 「不是有效的 Win32 应用程序」(error=193)。这里统一改为用 Node 直接运行 appium 包 package.json 中 bin 指向的 JS 入口，
 * 不依赖 .bin 下的平台包装脚本；找不到 Node/入口时再回退到 .bin/appium.cmd（Windows）或 .bin/appium（Unix）。
 */
final class AppiumRuntime {
    private static final ObjectMapper JSON = new ObjectMapper();
    /**
     * 固定 Appium 服务端与驱动版本：Appium 2.19.0 对应 UiAutomator2 驱动 4.2.9。
     * 不能装最新的 uiautomator2（5+ 要求 Appium 3/4，Appium 2 安装会直接报版本不兼容）。
     */
    static final String APPIUM_PACKAGE = "appium@2.19.0";
    static final String UIAUTOMATOR2_DRIVER = "uiautomator2@4.2.9";

    private AppiumRuntime() { }

    static Path appiumDir(Path home) {
        return home.resolve("runtime").resolve("appium");
    }

    /** Appium 扩展（驱动）目录：安装与运行时统一使用该 APPIUM_HOME。 */
    static Path appiumHome(Path home) {
        return appiumDir(home).resolve("home");
    }

    /** UiAutomator2 驱动是否已装到当前 APPIUM_HOME（Appium 2 驱动包名固定为 appium-uiautomator2-driver）。 */
    static boolean driverInstalled(Path home) {
        return Files.isRegularFile(appiumHome(home)
                .resolve("node_modules").resolve("appium-uiautomator2-driver").resolve("package.json"));
    }

    static Path node(Path home) {
        Path bundled = NodeRuntimeInstaller.nodeExecutable(home.resolve("runtime").resolve("node"));
        if (bundled != null) return bundled;
        String exe = isWindows() ? "node.exe" : "node";
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            for (String dir : pathEnv.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
                if (dir.isBlank()) continue;
                Path p = Path.of(dir, exe);
                try { if (Files.isRegularFile(p)) return p; } catch (Exception ignored) { }
            }
        }
        if (isWindows()) {
            for (String dir : new String[]{
                    System.getenv("ProgramFiles") == null ? "" : System.getenv("ProgramFiles") + "\\nodejs",
                    System.getenv("ProgramFiles(x86)") == null ? "" : System.getenv("ProgramFiles(x86)") + "\\nodejs",
                    System.getenv("LOCALAPPDATA") == null ? "" : System.getenv("LOCALAPPDATA") + "\\Programs\\nodejs"}) {
                if (dir.isBlank()) continue;
                Path p = Path.of(dir, "node.exe");
                try { if (Files.isRegularFile(p)) return p; } catch (Exception ignored) { }
            }
        } else {
            for (String p : new String[]{"/opt/homebrew/bin/node", "/usr/local/bin/node", "/usr/bin/node"}) {
                Path f = Path.of(p);
                if (Files.isRegularFile(f)) return f;
            }
        }
        return null;
    }

    /** appium 包 package.json 中 bin 指向的 JS 入口（如 index.js / build/lib/main.js）。 */
    static Path entry(Path home) {
        Path pkgDir = appiumDir(home).resolve("node_modules").resolve("appium");
        Path pkgJson = pkgDir.resolve("package.json");
        if (!Files.isRegularFile(pkgJson)) return null;
        try {
            JsonNode root = JSON.readTree(Files.readString(pkgJson, StandardCharsets.UTF_8));
            JsonNode bin = root.path("bin");
            String rel = "";
            if (bin.isTextual()) rel = bin.asText("");
            else if (bin.isObject() && bin.has("appium")) rel = bin.path("appium").asText("");
            if (!rel.isBlank()) {
                Path f = pkgDir.resolve(rel).normalize();
                if (f.startsWith(pkgDir.normalize()) && Files.isRegularFile(f)) return f;
            }
        } catch (Exception ignored) { }
        for (String rel : new String[]{"index.js", "build/lib/main.js", "build/lib/cli.js", "bin/appium.js"}) {
            Path f = pkgDir.resolve(rel);
            if (Files.isRegularFile(f)) return f;
        }
        return null;
    }

    /** 是否已安装且可启动（有 appium 入口 + 可用 Node）。 */
    static boolean installed(Path home) {
        return entry(home) != null && node(home) != null;
    }

    /**
     * 返回不带参数的可执行命令前缀：优先 [node, appium/index.js]；回退 .bin 包装脚本。
     * 返回 null 表示未安装。
     */
    static List<String> command(Path home) {
        Path entry = entry(home);
        Path node = node(home);
        if (entry != null && node != null) return List.of(node.toString(), entry.toString());
        Path binDir = appiumDir(home).resolve("node_modules").resolve(".bin");
        if (isWindows()) {
            Path cmd = binDir.resolve("appium.cmd");
            if (Files.isRegularFile(cmd)) return List.of("cmd.exe", "/c", cmd.toString());
        } else {
            Path shim = binDir.resolve("appium");
            if (Files.isExecutable(shim)) return List.of(shim.toString());
        }
        return null;
    }

    static List<String> commandWith(Path home, String... args) {
        List<String> base = command(home);
        if (base == null) return null;
        List<String> out = new ArrayList<>(base);
        for (String a : args) if (a != null) out.add(a);
        return out;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }
}
