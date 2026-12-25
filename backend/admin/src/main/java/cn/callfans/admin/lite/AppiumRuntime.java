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
     * 对齐 sma_autoui master（Appium 3.x / UiAutomator2 8.x / images 插件 5.x）：
     * autoui 的文档、会话代码和打包环境都以 Appium 3.x 为准（Node 要求 22.22.2+ / 24.15+ / 26+，
     * Lite 一键安装 26.15.1）。Appium 3.9.1 的 peer 要求 UiAutomator2 驱动 8.x（^3.0.0-rc.2）、
     * images 插件 5.x（^3.0.0-beta.0），因此固定为当前 3.x 线的最新兼容组合。
     */
    static final String APPIUM_VERSION = "3.9.1";
    static final String APPIUM_PACKAGE = "appium@" + APPIUM_VERSION;
    static final String UIAUTOMATOR2_VERSION = "8.7.3";
    static final String UIAUTOMATOR2_DRIVER = "uiautomator2@" + UIAUTOMATOR2_VERSION;
    static final String IMAGES_PLUGIN_NAME = "images";
    static final String IMAGES_PLUGIN_VERSION = "5.0.2";
    static final String IMAGES_PLUGIN_SPEC = "@appium/images-plugin@" + IMAGES_PLUGIN_VERSION;

    private AppiumRuntime() { }

    static Path appiumDir(Path home) {
        return home.resolve("runtime").resolve("appium");
    }

    /** Appium 扩展（驱动）目录：安装与运行时统一使用该 APPIUM_HOME。 */
    static Path appiumHome(Path home) {
        return appiumDir(home).resolve("home");
    }

    /** UiAutomator2 驱动是否已装到当前 APPIUM_HOME（Appium 驱动包名固定为 appium-uiautomator2-driver）。 */
    static Path driverDir(Path home) {
        return appiumHome(home).resolve("node_modules").resolve("appium-uiautomator2-driver");
    }

    static boolean driverInstalled(Path home) {
        return Files.isRegularFile(driverDir(home).resolve("package.json"));
    }

    /** 当前安装的 Appium 服务端版本（读 package.json；没装返回 null）。 */
    static String appiumVersion(Path home) {
        return packageVersion(appiumDir(home).resolve("node_modules").resolve("appium"));
    }

    /** 服务端版本是否为 Lite 固定的 autoui 对应版本（Appium 3.9.1；旧版 2/3.8 或 4.x 都需要重装）。 */
    static boolean appiumCompatible(Path home) {
        return APPIUM_VERSION.equals(appiumVersion(home));
    }

    /** images 插件目录：APPIUM_HOME/node_modules/@appium/images-plugin */
    static Path imagesPluginDir(Path home) {
        return appiumHome(home).resolve("node_modules").resolve("@appium").resolve("images-plugin");
    }

    static boolean imagesPluginInstalled(Path home) {
        return Files.isRegularFile(imagesPluginDir(home).resolve("package.json"));
    }

    /** images 插件是否与 Appium 3.9.1 对应（固定 5.0.2，peer appium ^3.0.0-beta.0）。 */
    static boolean imagesPluginCompatible(Path home) {
        if (!imagesPluginInstalled(home)) return false;
        return IMAGES_PLUGIN_VERSION.equals(packageVersion(imagesPluginDir(home)));
    }

    /** 清理 images 插件目录（CLI 卸载失败时兜底；不删除 extensions.yaml，避免影响驱动注册）。 */
    static void removeImagesPluginFiles(Path home) {
        Path dir = imagesPluginDir(home);
        if (!Files.exists(dir)) return;
        try (var walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (Exception ignored) { }
            });
        } catch (Exception ignored) { }
    }

    /** 驱动是否为 Lite 固定的 autoui 对应版本（UiAutomator2 8.7.3，peer appium ^3.0.0-rc.2）。 */
    static boolean driverCompatible(Path home) {
        if (!driverInstalled(home)) return false;
        return UIAUTOMATOR2_VERSION.equals(packageVersion(driverDir(home)));
    }

    /**
     * 强制清理当前 APPIUM_HOME 里的 uiautomator2 驱动文件与扩展清单（CLI 卸载失败时的兜底）。
     * 仅删除驱动目录，不动 Appium 服务端与其它文件。
     */
    static void removeDriverFiles(Path home) {
        Path dir = driverDir(home);
        if (Files.exists(dir)) {
            try (var walk = Files.walk(dir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (Exception ignored) { }
                });
            } catch (Exception ignored) { }
        }
        for (Path manifest : new Path[]{
                appiumHome(home).resolve("extensions.yaml"),
                appiumHome(home).resolve("node_modules").resolve(".cache").resolve("appium").resolve("extensions.yaml")}) {
            try { Files.deleteIfExists(manifest); } catch (Exception ignored) { }
        }
    }

    private static String packageVersion(Path pkgDir) {
        try {
            JsonNode root = JSON.readTree(Files.readString(pkgDir.resolve("package.json"), StandardCharsets.UTF_8));
            String v = root.path("version").asText("");
            return v.isBlank() ? null : v;
        } catch (Exception ignored) {
            return null;
        }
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

    /**
     * 跨平台执行 npm 的命令前缀：优先用 Lite 内置 Node 自带的 npm-cli.js，
     * 避免 Windows 上直接 CreateProcess npm.cmd 失败。
     */
    static List<String> npmCommand(Path home) {
        Path node = node(home);
        if (node != null) {
            List<Path> candidates = new ArrayList<>();
            Path bundled = home.resolve("runtime").resolve("node");
            candidates.add(bundled.resolve("lib/node_modules/npm/bin/npm-cli.js"));
            candidates.add(bundled.resolve("node_modules/npm/bin/npm-cli.js"));
            Path parent = node.getParent();
            if (parent != null) {
                if (parent.getParent() != null) {
                    candidates.add(parent.getParent().resolve("lib/node_modules/npm/bin/npm-cli.js"));
                }
                candidates.add(parent.resolve("node_modules/npm/bin/npm-cli.js"));
            }
            for (Path cli : candidates) {
                if (Files.isRegularFile(cli)) return List.of(node.toString(), cli.toString());
            }
        }
        if (isWindows()) return List.of("cmd.exe", "/c", "npm.cmd");
        return List.of("npm");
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
