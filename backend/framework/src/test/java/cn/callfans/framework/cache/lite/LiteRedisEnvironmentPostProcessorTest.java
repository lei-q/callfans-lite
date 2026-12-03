package cn.callfans.framework.cache.lite;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 需要一个 redis-server 可执行文件：用系统属性 -Dlite.redis.binary=/path/to/redis-server 指定，没有则跳过。
 */
class LiteRedisEnvironmentPostProcessorTest {

    @Configuration
    static class Empty { }

    @AfterAll
    static void cleanup() { EmbeddedRedis.stopForTests(); }

    private static Path binary() {
        String b = System.getProperty("lite.redis.binary");
        Assumptions.assumeTrue(b != null && Files.isRegularFile(Paths.get(b)), "未提供 -Dlite.redis.binary，跳过");
        return Paths.get(b);
    }

    private static String send(int port, String... commands) throws Exception {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 1000);
            s.setSoTimeout(1500);
            OutputStream out = s.getOutputStream();
            for (String c : commands) out.write((c + "\r\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            Thread.sleep(200);
            byte[] buf = new byte[512];
            int n = s.getInputStream().read(buf);
            return n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
        }
    }

    @Test
    void redisModeDoesNothing() {
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(Empty.class)
                .web(WebApplicationType.NONE).properties("callfans.cache.mode=redis").run()) {
            assertNull(ctx.getEnvironment().getPropertySources().get(LiteRedisEnvironmentPostProcessor.SOURCE_NAME));
        }
    }

    @Test
    void localModeStartsRedisAndInjectsProperties(@org.junit.jupiter.api.io.TempDir Path tmp) throws Exception {
        Path bin = binary();
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(Empty.class)
                .web(WebApplicationType.NONE)
                .properties("callfans.cache.mode=local",
                        "callfans.cache.local.binary=" + bin,
                        "callfans.cache.local.dir=" + tmp.resolve("cache"),
                        "spring.data.redis.host=should-be-overridden",
                        "spring.data.redis.port=1").run()) {
            var env = ctx.getEnvironment();
            assertEquals("127.0.0.1", env.getProperty("spring.data.redis.host"));
            int port = env.getProperty("spring.data.redis.port", Integer.class);
            String pw = env.getProperty("spring.data.redis.password");
            assertTrue(port > 1 && pw != null && pw.length() >= 24);

            // 1) 带口令可以用
            String ok = send(port, "AUTH " + pw, "SET k v", "GET k");
            assertTrue(ok.contains("+OK") && ok.contains("$1\r\nv"), ok);
            // 2) 不带口令不能用
            assertTrue(send(port, "GET k").startsWith("-NOAUTH"), "无口令应被拒绝");
            // 3) 口令没有留在配置文件里
            assertFalse(Files.exists(tmp.resolve("cache/redis-lite.conf")), "配置文件应在就绪后删除");
            // 4) 口令不在命令行里
            long pid = Long.parseLong(Files.readString(tmp.resolve("cache/redis.pid")).trim());
            String cmd = ProcessHandle.of(pid).orElseThrow().info().commandLine().orElse("");
            assertFalse(cmd.contains(pw), "口令不应出现在命令行");

            // 5) 进程被强杀后，同一端口、同一口令自动重启，且 AOF 数据仍在
            send(port, "AUTH " + pw, "CONFIG SET appendfsync always");
            send(port, "AUTH " + pw, "SET persisted yes");
            ProcessHandle.of(pid).orElseThrow().destroyForcibly();
            String again = "";
            for (int i = 0; i < 60; i++) {
                Thread.sleep(250);
                try {
                    again = send(port, "AUTH " + pw, "GET persisted");
                    if (again.contains("yes")) break;
                } catch (Exception ignored) { }
            }
            assertTrue(again.contains("yes"), "重启后应能读到 AOF 里的数据，实际：" + again);
            long newPid = Long.parseLong(Files.readString(tmp.resolve("cache/redis.pid")).trim());
            assertNotEquals(pid, newPid);
        }
    }

    @Test
    void missingBinaryFailsClearly() {
        EmbeddedRedis.stopForTests();
        Exception e = assertThrows(Exception.class, () -> new SpringApplicationBuilder(Empty.class)
                .web(WebApplicationType.NONE)
                .properties("callfans.cache.mode=local", "callfans.cache.local.binary=/nonexistent/redis-server").run());
        Throwable r = e; while (r.getCause() != null) r = r.getCause();
        assertTrue(String.valueOf(r.getMessage()).contains("找不到内置 Redis"), r.getMessage());
    }

    @Test
    void redissonAndLettuceWorkWithGeneratedPassword(@org.junit.jupiter.api.io.TempDir Path tmp) throws Exception {
        Path bin = binary();
        EmbeddedRedis.stopForTests();
        try (ConfigurableApplicationContext ctx = new SpringApplicationBuilder(Empty.class)
                .web(WebApplicationType.NONE)
                .properties("callfans.cache.mode=local", "callfans.cache.local.binary=" + bin,
                        "callfans.cache.local.dir=" + tmp.resolve("cache2")).run()) {
            var env = ctx.getEnvironment();
            String host = env.getProperty("spring.data.redis.host");
            int port = env.getProperty("spring.data.redis.port", Integer.class);
            String pw = env.getProperty("spring.data.redis.password");

            // Lettuce（backend 的 RedisConfig 就是用 host/port/password 建 LettuceConnectionFactory）
            var cfg = new org.springframework.data.redis.connection.RedisStandaloneConfiguration(host, port);
            cfg.setPassword(pw);
            var cf = new org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory(cfg);
            cf.afterPropertiesSet();
            var tpl = new org.springframework.data.redis.core.StringRedisTemplate(cf);
            tpl.afterPropertiesSet();
            tpl.opsForValue().set("lt:k", "v");
            assertEquals("v", tpl.opsForValue().get("lt:k"));
            cf.destroy();

            // Redisson（带口令；分布式锁）
            var rc = new org.redisson.config.Config();
            rc.useSingleServer().setAddress("redis://" + host + ":" + port).setPassword(pw);
            var redisson = org.redisson.Redisson.create(rc);
            try {
                var lock = redisson.getLock("lt:lock");
                assertTrue(lock.tryLock(1, 5, java.util.concurrent.TimeUnit.SECONDS));
                lock.unlock();
                redisson.getBucket("lt:b").set("x");
                assertEquals("x", redisson.getBucket("lt:b").get());
            } finally {
                redisson.shutdown();
            }

            // 错误口令连不上
            var bad = new org.redisson.config.Config();
            bad.useSingleServer().setAddress("redis://" + host + ":" + port).setPassword("wrong").setRetryAttempts(0);
            assertThrows(Exception.class, () -> org.redisson.Redisson.create(bad).shutdown());
        }
    }
}
