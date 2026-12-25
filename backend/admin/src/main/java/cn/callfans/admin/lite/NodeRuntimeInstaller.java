package cn.callfans.admin.lite;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Node.js 一键安装（不依赖系统 Node）：
 * 下载固定版本的 Node.js 免安装包（macOS/Linux 为 .tar.gz，Windows 为 .zip），校验 SHA-256 后解压到
 * {@code runtime/node}，随后由 {@link LiteEnvConfigurator} 自动写入 PATH 等环境变量。
 * 下载源可选国内镜像（npmmirror）或官方源（nodejs.org），一个失败自动换另一个。
 */
public final class NodeRuntimeInstaller {
    public static final String NODE_VERSION = "26.15.1";
    static final String MIRROR_BASE = "https://npmmirror.com/mirrors/node/v" + NODE_VERSION + "/";
    static final String OFFICIAL_BASE = "https://nodejs.org/dist/v" + NODE_VERSION + "/";

    public record Target(String asset, String sha256, boolean zip, String topDir) { }

    private static final Map<String, Target> TARGETS = Map.of(
            "mac-aarch64", new Target("node-v26.15.1-darwin-arm64.tar.gz", "61736b6519adcc3142aba5a7cffe0763cd750f96b58a27ea4c95f109d9fe6515", false, "node-v26.15.1-darwin-arm64"),
            "mac-x86_64", new Target("node-v26.15.1-darwin-x64.tar.gz", "e03baed9ebdf74d98987bff133984d3546458ace517fe6669c6e995ff0c61a32", false, "node-v26.15.1-darwin-x64"),
            "win-x86_64", new Target("node-v26.15.1-win-x64.zip", "d2547f11d5f9b9d227c73ae32ce7c47ea9acfdf1fe77421268909c5e0c37de1e", true, "node-v26.15.1-win-x64"),
            "win-aarch64", new Target("node-v26.15.1-win-arm64.zip", "41319cc1ed09ff2ec785fcc23343867d03e9479c5ebed3546a7fa50fb220729a", true, "node-v26.15.1-win-arm64"),
            "linux-x86_64", new Target("node-v26.15.1-linux-x64.tar.gz", "1866b4e5a0116e006cdffd40c32980429760613406df18fa5e8900efd0a662cd", false, "node-v26.15.1-linux-x64"),
            "linux-aarch64", new Target("node-v26.15.1-linux-arm64.tar.gz", "445cbe20f8dd106dabd470c81bcb0f7758684dac81dc2b68dffcb8af6de927b5", false, "node-v26.15.1-linux-arm64")
    );

    private NodeRuntimeInstaller() { }

    static String osFamily(String osName) {
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        if (os.contains("mac") || os.contains("darwin")) return "mac";
        if (os.contains("win")) return "win";
        if (os.contains("linux")) return "linux";
        return "";
    }

    static String archName(String osArch) {
        String a = osArch == null ? "" : osArch.toLowerCase(Locale.ROOT);
        if (a.equals("aarch64") || a.equals("arm64")) return "aarch64";
        if (a.equals("amd64") || a.equals("x86_64") || a.equals("x64")) return "x86_64";
        return "";
    }

    public static Target target() {
        return target(System.getProperty("os.name", ""), System.getProperty("os.arch", ""));
    }

    static Target target(String osName, String osArch) {
        return TARGETS.get(osFamily(osName) + "-" + archName(osArch));
    }

    public static boolean supported() {
        return target() != null;
    }

    /**
     * 对齐 autoui master（tools/desktop/env.py、package.ps1）的 Appium 3 Node 要求：
     * ^22.22.2 || ^24.15.0 || >=26.0.0。接受 "v26.15.1" / "26.15.1"。
     */
    public static boolean versionSupported(String version) {
        if (version == null) return false;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)").matcher(version);
        if (!m.find()) return false;
        try {
            int major = Integer.parseInt(m.group(1));
            int minor = Integer.parseInt(m.group(2));
            int patch = Integer.parseInt(m.group(3));
            if (major >= 26) return true;
            if (major == 24) return minor > 15 || (minor == 15 && patch >= 0);
            if (major == 22) return minor > 22 || (minor == 22 && patch >= 2);
        } catch (NumberFormatException ignored) { }
        return false;
    }

    static String downloadUrl(String source, Target t) {
        return ("official".equals(source) ? OFFICIAL_BASE : MIRROR_BASE) + t.asset();
    }

    public static Path nodeDir(Path home) {
        return home.resolve("runtime").resolve("node");
    }

    static Path nodeExecutable(Path dir) {
        for (String rel : new String[]{"bin/node", "bin/node.exe", "node.exe", "node"}) {
            Path p = dir.resolve(rel);
            if (Files.isRegularFile(p)) return p;
        }
        return null;
    }

    static boolean isNodeVersion(Path exe) {
        try {
            Process p = new ProcessBuilder(exe.toString(), "-v").redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!p.waitFor(15, TimeUnit.SECONDS)) { p.destroyForcibly(); return false; }
            return out.contains("v" + NODE_VERSION);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 确保 {@code runtime/node} 下有可用的 Node.js（没有就下载、校验、解压），返回安装目录。
     * @param log 进度日志回调
     */
    public static Path ensureNode(Path runtime, String source, Consumer<String> log) throws Exception {
        Path installDir = runtime.resolve("node");
        Path existing = nodeExecutable(installDir);
        if (existing != null && isNodeVersion(existing)) {
            log.accept("检测到已有 Node.js v" + NODE_VERSION + "：" + existing);
            return installDir;
        }
        Target t = target();
        if (t == null) throw new IOException("当前平台暂不支持一键安装 Node.js（支持 macOS / Windows / Linux 的 x64 / arm64）");
        Files.createDirectories(runtime);
        Path dlDir = runtime.resolve("dl");
        Files.createDirectories(dlDir);
        Path archive = dlDir.resolve(t.asset());
        boolean downloaded = false;
        List<String> errors = new ArrayList<>();
        for (String src : PythonRuntimeInstaller.sourceOrder(source)) {
            String url = downloadUrl(src, t);
            log.accept("下载 Node.js " + NODE_VERSION + "（" + PythonRuntimeInstaller.sourceLabel(src) + "）：" + url);
            try {
                PythonRuntimeInstaller.download(url, archive, t.sha256(), (got, total) -> {
                    if (total > 0) log.accept("已下载 " + mb(got) + " / " + mb(total) + " MB（" + (int) Math.min(100, got * 100 / total) + "%）");
                    else log.accept("已下载 " + mb(got) + " MB");
                });
                downloaded = true;
                break;
            } catch (Exception e) {
                String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                log.accept("这个下载源失败（" + msg + "），换下一个…");
                errors.add(PythonRuntimeInstaller.sourceLabel(src) + "：" + msg);
            }
        }
        if (!downloaded) throw new IOException("无法下载 Node.js（所有下载源都失败了：" + String.join("；", errors) + "）");

        log.accept("校验通过，正在解压 Node.js 到 " + installDir + " …");
        Path tmp = runtime.resolve(".node-extract");
        PythonRuntimeInstaller.deleteRecursively(tmp);
        if (t.zip()) extractZip(archive, tmp, t.topDir());
        else PythonRuntimeInstaller.extractTarGz(archive, tmp, t.topDir());
        Path unpacked = nodeExecutable(tmp);
        if (unpacked == null) {
            PythonRuntimeInstaller.deleteRecursively(tmp);
            throw new IOException("解压后没有找到 Node.js 可执行文件");
        }
        PythonRuntimeInstaller.deleteRecursively(installDir);
        try {
            Files.move(tmp, installDir, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, installDir, StandardCopyOption.REPLACE_EXISTING);
        }
        Files.deleteIfExists(archive);
        Path node = nodeExecutable(installDir);
        if (node == null || !isNodeVersion(node)) throw new IOException("安装 Node.js 后校验失败");
        log.accept("Node.js v" + NODE_VERSION + " 已安装：" + node);
        return installDir;
    }

    /** 解压 Node.js Windows zip：剥掉顶层目录，拒绝绝对路径与 .. 路径穿越。 */
    static void extractZip(Path zip, Path dest, String topDir) throws IOException {
        Path base = dest.toAbsolutePath().normalize();
        Files.createDirectories(base);
        String dir = topDir == null ? "" : topDir.replace('\\', '/');
        while (dir.endsWith("/")) dir = dir.substring(0, dir.length() - 1);
        String prefix = dir.isEmpty() ? "" : dir + "/";
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(Files.newInputStream(zip)))) {
            ZipEntry e;
            while ((e = zis.getNextEntry()) != null) {
                String name = e.getName().replace('\\', '/');
                while (name.startsWith("./")) name = name.substring(2);
                if (name.startsWith("/")) throw new IOException("非法的归档路径：" + e.getName());
                for (String seg : name.split("/")) if ("..".equals(seg)) throw new IOException("非法的归档路径：" + e.getName());
                if (!prefix.isEmpty()) {
                    if (!name.startsWith(prefix)) continue;
                    name = name.substring(prefix.length());
                }
                if (name.isEmpty()) continue;
                Path target = base.resolve(name).normalize();
                if (!target.startsWith(base)) throw new IOException("非法的归档路径：" + e.getName());
                if (e.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.deleteIfExists(target);
                    try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(target))) {
                        copy(zis, out);
                    }
                }
            }
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[64 * 1024];
        int n;
        while ((n = in.read(buf)) >= 0) if (n > 0) out.write(buf, 0, n);
    }

    private static String mb(long bytes) {
        return String.format(Locale.ROOT, "%.1f", bytes / 1024.0 / 1024.0);
    }
}
