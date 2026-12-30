package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 首次运行时下载 adb（Android platform-tools），而不是打进安装包：
 * 国内镜像（腾讯云）优先，官方源作对照——两个来源的 sha256 必须一致才安装（「latest」包没有固定哈希可写死，这是次优的完整性保证）。
 * 只解出 adb 本体（Windows 再加两个 dll），其余文件不落盘；解压路径经过校验，不会写到目标目录之外。
 */
public final class AdbRuntimeInstaller {
    private static final Log log = LogFactory.getLog(AdbRuntimeInstaller.class);

    static final String[] SOURCES = {
            "https://mirrors.cloud.tencent.com/AndroidSDK/platform-tools-latest-%s.zip",
            "https://dl.google.com/android/repository/platform-tools-latest-%s.zip",
    };

    private AdbRuntimeInstaller() { }

    public static String platformName() {
        String os = System.getProperty("os.name", "").toLowerCase();
        return os.contains("win") ? "windows" : os.contains("mac") ? "darwin" : "linux";
    }

    /** 下载并安装到 {@code dir}；返回 adb 可执行文件路径。失败抛 IOException。 */
    public static Path install(Path dir) throws IOException, InterruptedException {
        String plat = platformName();
        HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(15)).build();
        byte[][] zips = new byte[SOURCES.length][];
        String[] sums = new String[SOURCES.length];
        java.util.List<java.util.concurrent.CompletableFuture<HttpResponse<byte[]>>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < SOURCES.length; i++) {
            String url = String.format(SOURCES[i], plat);
            futures.add(http.sendAsync(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(120)).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray()));
        }
        for (int i = 0; i < SOURCES.length; i++) {
            String url = String.format(SOURCES[i], plat);
            try {
                HttpResponse<byte[]> r = futures.get(i).get(125, java.util.concurrent.TimeUnit.SECONDS);
                if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode());
                byte[] body = r.body();
                if (body == null || body.length < 1024) throw new IOException("响应内容异常");
                zips[i] = body;
                sums[i] = sha256(body);
                log.info("已下载 " + url + "（" + body.length / 1024 + " KB，sha256=" + sums[i] + "）");
            } catch (Exception e) {
                String msg = e.getCause() == null ? e.getMessage() : e.getCause().getClass().getSimpleName() + ": " + e.getCause().getMessage();
                log.warn("下载失败：" + url + "：" + msg);
                futures.get(i).cancel(true);
            }
        }
        int ok = 0; byte[] chosen = null; String chosenSum = null; String chosenUrl = null;
        for (int i = 0; i < SOURCES.length; i++) {
            if (zips[i] == null) continue;
            ok++;
            if (chosen == null) { chosen = zips[i]; chosenSum = sums[i]; chosenUrl = String.format(SOURCES[i], plat); }
            else if (!chosenSum.equals(sums[i])) throw new IOException("两个下载源的 sha256 不一致，拒绝安装（可能被篡改或镜像未同步）");
        }
        if (chosen == null) throw new IOException("所有下载源都失败（腾讯云镜像与 dl.google.com 均不可达）");
        if (ok < 2) log.warn("只有一个下载源可用（" + chosenUrl + "），跳过双源 sha256 交叉校验");
        return extract(chosen, dir, "windows".equals(plat));
    }

    /** 只解出 adb（及 Windows 的 dll）。公开给测试。 */
    static Path extract(byte[] zip, Path dir, boolean windows) throws IOException {
        Set<String> wanted = windows ? Set.of("adb.exe", "AdbWinApi.dll", "AdbWinUsbApi.dll") : Set.of("adb");
        Files.createDirectories(dir);
        Path base = dir.toAbsolutePath().normalize();
        Path adb = null;
        try (ZipInputStream z = new ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                if (e.isDirectory()) continue;
                String name = e.getName();
                if (!name.startsWith("platform-tools/")) continue;
                String file = name.substring("platform-tools/".length());
                if (!wanted.contains(file)) continue;            // 白名单文件名，天然排除了带路径的条目
                Path target = base.resolve(file).normalize();
                if (!target.startsWith(base)) throw new IOException("非法的压缩包路径：" + name);
                Path tmp = Files.createTempFile(base, ".adb-", ".tmp");
                try {
                    Files.copy(z, tmp, StandardCopyOption.REPLACE_EXISTING);
                    if (!windows) tmp.toFile().setExecutable(true, false);
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } finally { Files.deleteIfExists(tmp); }
                if (file.startsWith("adb")) adb = target;
            }
        }
        if (adb == null) throw new IOException("压缩包里没有 adb");
        return adb;
    }

    private static String sha256(byte[] b) throws IOException {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IOException(e); }
    }
}
