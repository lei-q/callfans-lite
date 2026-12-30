package cn.callfans.admin.lite;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 带硬超时的子进程执行工具。
 * <p>JDK 里 {@code Process.getInputStream().readAllBytes()} 会在子进程不退出/管道被后台守护进程继承时永久阻塞，
 * 后面的 {@code waitFor(timeout)} 根本执行不到（Linux 上 adb 启动 daemon 后继承 stdout 就会卡死）。
 * 这里在独立线程读取输出，主线程严格按超时销毁进程（含子进程），保证任何调用都有上限。
 */
final class LiteProcess {
    private LiteProcess() { }

    record Result(int exitCode, String output) {
        boolean timedOut() { return exitCode < 0; }
    }

    /**
     * 运行命令并收集 stdout+stderr。超时/无法启动返回 null。
     */
    static Result run(int timeoutSec, Map<String, String> extraEnv, String... cmd) {
        Process p;
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
            if (extraEnv != null) pb.environment().putAll(extraEnv);
            p = pb.start();
        } catch (Exception e) {
            return null;
        }
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        Thread reader = new Thread(() -> {
            try (InputStream in = p.getInputStream()) {
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) >= 0) {
                    if (n > 0) buf.write(b, 0, n);
                }
            } catch (Exception ignored) { }
        }, "lite-proc-reader");
        reader.setDaemon(true);
        reader.start();
        try {
            boolean done = p.waitFor(Math.max(1, timeoutSec), TimeUnit.SECONDS);
            if (!done) {
                try { p.descendants().forEach(ProcessHandle::destroyForcibly); } catch (Exception ignored) { }
                p.destroyForcibly();
                try { p.waitFor(2, TimeUnit.SECONDS); } catch (Exception ignored) { }
                reader.join(500);
                return null;
            }
            reader.join(2000);
            return new Result(p.exitValue(), buf.toString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            try { p.descendants().forEach(ProcessHandle::destroyForcibly); } catch (Exception ignored) { }
            p.destroyForcibly();
            return null;
        }
    }
}
