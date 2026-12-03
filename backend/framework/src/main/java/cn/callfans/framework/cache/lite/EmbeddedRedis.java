package cn.callfans.framework.cache.lite;

import org.apache.commons.logging.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

/**
 * Lite 模式下随应用启动的「内置 Redis 兼容进程」（只监听 127.0.0.1，随机口令，随 JVM 退出）。
 * <p>
 * 设计要点：
 * <ul>
 *   <li>口令只写在一个 0600 的临时配置文件里，进程就绪后立刻删除——不出现在命令行（ps 可见）里，也不长期落盘。</li>
 *   <li>启动前按 pid 文件清理上次异常退出遗留的同名进程，避免占用数据目录。</li>
 *   <li>进程意外退出时在<b>同一端口、同一口令</b>下自动重启（5 分钟内最多 5 次），已有的客户端连接池会自行重连。</li>
 *   <li>数据默认开启 AOF（everysec），应用重启后缓存仍在；可关闭。</li>
 * </ul>
 */
public final class EmbeddedRedis {
    private static final Object LOCK = new Object();
    private static EmbeddedRedis instance;

    private final Log log;
    private final Path binary;
    private final Path dir;
    private final boolean persist;
    private final int port;
    private final String password;
    private volatile Process process;
    private volatile boolean closing;
    private volatile boolean lifecycleBound;
    private final java.util.concurrent.CountDownLatch closed = new java.util.concurrent.CountDownLatch(1);
    private final long[] restartTimes = new long[5];
    private int restartIdx;

    private EmbeddedRedis(Log log, Path binary, Path dir, int port, boolean persist) {
        this.log = log;
        this.binary = binary;
        this.dir = dir;
        this.persist = persist;
        this.port = port > 0 ? port : freeLoopbackPort();
        byte[] b = new byte[24];
        new SecureRandom().nextBytes(b);
        this.password = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    /** 启动（同一 JVM 内只会启动一次，重复调用返回同一实例）。失败抛 IllegalStateException。 */
    public static EmbeddedRedis startOnce(Log log, Path binary, Path dir, int port, boolean persist) {
        synchronized (LOCK) {
            if (instance != null) return instance;
            if (!Files.isRegularFile(binary)) {
                throw new IllegalStateException("找不到内置 Redis 可执行文件：" + binary
                        + "（callfans.cache.local.binary 可指定路径；Lite 安装包会把它放在 runtime/redis/ 下）");
            }
            EmbeddedRedis r = new EmbeddedRedis(log, binary, dir, port, persist);
            try {
                Files.createDirectories(dir);
                r.killStale();
                r.launch();
            } catch (IOException e) {
                throw new IllegalStateException("启动内置 Redis 失败：" + e.getMessage(), e);
            }
            // JVM 收到 SIGTERM 时：Spring 容器若已接管（bindToLifecycle），要等它先把用到 Redis 的组件停完再关 Redis，
            // 否则容器关闭会卡在「重连已死的 Redis」上；最多等 20 秒。容器没起来就直接关。
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                if (r.lifecycleBound) {
                    try { r.closed.await(20, TimeUnit.SECONDS); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
                }
                r.close();
            }, "embedded-redis-shutdown"));
            instance = r;
            return r;
        }
    }

    public static EmbeddedRedis current() {
        synchronized (LOCK) { return instance; }
    }

    /** 仅供测试：停止并清空单例。 */
    public static void stopForTests() {
        synchronized (LOCK) {
            if (instance != null) { instance.close(); instance = null; }
        }
    }

    public int port() { return port; }
    public String password() { return password; }
    public String host() { return "127.0.0.1"; }
    public boolean isAlive() { Process p = process; return p != null && p.isAlive(); }

    // ------------------------------------------------------------------ 启动 / 重启

    private void launch() throws IOException {
        Path conf = dir.resolve("redis-lite.conf");
        writeOwnerOnly(conf, config());
        Path logFile = dir.resolve("redis.log");
        Process p = new ProcessBuilder(binary.toAbsolutePath().toString(), conf.toAbsolutePath().toString())
                .directory(dir.toFile())
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()))
                .start();
        try {
            waitReady(p);
        } catch (IOException e) {
            p.destroyForcibly();
            throw e;
        } finally {
            try { Files.deleteIfExists(conf); } catch (IOException ignored) { }
        }
        process = p;
        Files.writeString(dir.resolve("redis.pid"), Long.toString(p.pid()));
        log.info("内置 Redis 已就绪：127.0.0.1:" + port + "，pid=" + p.pid() + "，数据目录=" + dir
                + (persist ? "（AOF 开启）" : "（不持久化）"));
        p.onExit().thenRun(() -> onExit(p));
    }

    private String config() {
        String d = dir.toAbsolutePath().toString().replace('\\', '/');
        StringBuilder sb = new StringBuilder();
        sb.append("bind 127.0.0.1\n")
          .append("port ").append(port).append('\n')
          .append("protected-mode yes\n")
          .append("requirepass \"").append(password).append("\"\n")
          .append("dir \"").append(d).append("\"\n")
          .append("daemonize no\n")
          .append("save \"\"\n")
          .append("appendonly ").append(persist ? "yes" : "no").append('\n')
          .append("appendfsync everysec\n");
        return sb.toString();
    }

    private void onExit(Process p) {
        if (closing || p != process) return;
        long now = System.currentTimeMillis();
        long oldest = restartTimes[restartIdx];
        if (oldest != 0 && now - oldest < TimeUnit.MINUTES.toMillis(5)) {
            log.error("内置 Redis 在 5 分钟内已重启 5 次，不再重试；缓存不可用。退出码=" + p.exitValue() + "，日志：" + dir.resolve("redis.log"));
            return;
        }
        restartTimes[restartIdx] = now;
        restartIdx = (restartIdx + 1) % restartTimes.length;
        log.warn("内置 Redis 意外退出（退出码 " + p.exitValue() + "），1 秒后在同一端口重启");
        try {
            Thread.sleep(1000);
            if (!closing) launch();
        } catch (Exception e) {
            log.error("内置 Redis 重启失败：" + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ 关闭 / 清理

    /** 由 Spring 生命周期接管关闭时机（见 LiteRedisLifecycle）。 */
    void bindToLifecycle() { lifecycleBound = true; }

    public void close() {
        try { doClose(); } finally { closed.countDown(); }
    }

    private void doClose() {
        closing = true;
        Process p = process;
        if (p == null) return;
        try {
            p.destroy(); // POSIX 下是 SIGTERM，Redis 会先 flush AOF 再退出
            if (!p.waitFor(5, TimeUnit.SECONDS)) p.destroyForcibly();
        } catch (InterruptedException e) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
        }
        try { Files.deleteIfExists(dir.resolve("redis.pid")); } catch (IOException ignored) { }
    }

    /** 上次应用被强杀时，Redis 可能还活着：按 pid 文件找到并结束它（只结束命令名含 redis-server 的进程）。 */
    private void killStale() {
        Path pidFile = dir.resolve("redis.pid");
        try {
            if (!Files.isRegularFile(pidFile)) return;
            long pid = Long.parseLong(Files.readString(pidFile).trim());
            ProcessHandle.of(pid)
                    .filter(h -> h.info().command().map(c -> c.toLowerCase().contains("redis-server")).orElse(false))
                    .ifPresent(h -> {
                        log.warn("发现上次遗留的内置 Redis 进程 pid=" + pid + "，先结束它");
                        h.destroy();
                        try { h.onExit().get(5, TimeUnit.SECONDS); } catch (Exception e) { h.destroyForcibly(); }
                    });
            Files.deleteIfExists(pidFile);
        } catch (Exception e) {
            log.warn("清理遗留进程时出错（忽略）：" + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ 工具

    private static void writeOwnerOnly(Path file, String content) throws IOException {
        Files.deleteIfExists(file);
        try {
            Files.createFile(file, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException e) {
            Files.createFile(file); // Windows：文件位于当前用户目录下，随后很快删除
        }
        Files.writeString(file, content, StandardCharsets.UTF_8, StandardOpenOption.TRUNCATE_EXISTING);
    }

    private static int freeLoopbackPort() {
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return s.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException("无法分配本地端口", e);
        }
    }

    private void waitReady(Process p) throws IOException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            if (!p.isAlive()) {
                throw new IOException("内置 Redis 启动后立即退出（退出码 " + p.exitValue() + "），请查看 " + dir.resolve("redis.log"));
            }
            if (ping()) return;
            try { Thread.sleep(100); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("等待内置 Redis 就绪时被中断"); }
        }
        throw new IOException("内置 Redis 10 秒内未就绪，请查看 " + dir.resolve("redis.log"));
    }

    private boolean ping() {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 300);
            s.setSoTimeout(500);
            OutputStream out = s.getOutputStream();
            byte[] pw = password.getBytes(StandardCharsets.UTF_8);
            out.write(("*2\r\n$4\r\nAUTH\r\n$" + pw.length + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(pw);
            out.write("\r\n*1\r\n$4\r\nPING\r\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            InputStream in = s.getInputStream();
            byte[] buf = new byte[64];
            int n = in.read(buf);
            String resp = n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
            return resp.contains("+PONG");
        } catch (IOException e) {
            return false;
        }
    }
}
