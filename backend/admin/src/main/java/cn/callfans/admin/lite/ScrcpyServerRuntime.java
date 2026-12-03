package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;

/**
 * scrcpy 服务端（Apache-2.0，设备端用来读写剪贴板、注入输入的小程序）：首次使用时下载，不打进安装包。
 * 版本固定为 3.1，sha256 固定（与官方仓库 install_release.sh 和 doc/build.md 公布的值一致）；哈希不符一律拒绝。
 */
public final class ScrcpyServerRuntime {
    private static final Log log = LogFactory.getLog(ScrcpyServerRuntime.class);

    public static final String VERSION = "3.1";
    public static final String SHA256 = "958f0944a62f23b1f33a16e9eb14844c1a04b882ca175a738c16d23cb22b86c0";
    static final String[] SOURCES = {
            "https://github.com/Genymobile/scrcpy/releases/download/v3.1/scrcpy-server-v3.1",
            "https://ghfast.top/https://github.com/Genymobile/scrcpy/releases/download/v3.1/scrcpy-server-v3.1",   // 国内加速代理，仍受哈希校验保护
    };

    private ScrcpyServerRuntime() { }

    public static Path jarPath(Path dir) { return dir.resolve("scrcpy-server-v" + VERSION + ".jar"); }

    /** 保证 jar 已就位且哈希正确；需要时下载。失败抛 IOException。 */
    public static synchronized Path ensure(Path dir) throws IOException, InterruptedException {
        Path jar = jarPath(dir);
        if (Files.isRegularFile(jar) && SHA256.equals(sha256(Files.readAllBytes(jar)))) return jar;
        HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(8)).build();
        // 各来源并行下载，谁先拿到「哈希正确」的文件就用谁（哈希固定，所以代理源不会带来风险）；每个来源最多等 30 秒
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(SOURCES.length);
        java.util.concurrent.ExecutorCompletionService<byte[]> cs = new java.util.concurrent.ExecutorCompletionService<>(pool);
        try {
            for (String url : SOURCES) {
                cs.submit(() -> {
                    HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
                    if (r.statusCode() != 200) throw new IOException(url + " HTTP " + r.statusCode());
                    String got = sha256(r.body());
                    if (!SHA256.equals(got)) throw new IOException(url + " 的 sha256 不符，已丢弃");
                    log.info("已下载 scrcpy 服务端 v" + VERSION + "（" + url + "）");
                    return r.body();
                });
            }
            IOException last = null;
            for (int i = 0; i < SOURCES.length; i++) {
                try {
                    byte[] body = cs.take().get();
                    verifyAndStore(body, dir);
                    return jar;
                } catch (java.util.concurrent.ExecutionException e) {
                    last = new IOException(String.valueOf(e.getCause() == null ? e.getMessage() : e.getCause().getMessage()));
                    log.warn("下载 scrcpy 服务端失败：" + last.getMessage());
                }
            }
            throw new IOException("无法下载 scrcpy 服务端：" + (last == null ? "" : last.getMessage()));
        } finally {
            pool.shutdownNow();
        }
    }

    /** 校验哈希后原子写入；哈希不符抛 IOException，不会留下文件。公开给测试。 */
    static Path verifyAndStore(byte[] body, Path dir) throws IOException {
        String got = sha256(body);
        if (!SHA256.equals(got)) throw new IOException("scrcpy 服务端 sha256 不符（期望 " + SHA256 + "，实际 " + got + "），拒绝使用");
        Files.createDirectories(dir);
        Path tmp = Files.createTempFile(dir, ".scrcpy-", ".tmp");
        try {
            Files.write(tmp, body);
            Path jar = jarPath(dir);
            Files.move(tmp, jar, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return jar;
        } finally { Files.deleteIfExists(tmp); }
    }

    static String sha256(byte[] b) throws IOException {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b)); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IOException(e); }
    }
}
