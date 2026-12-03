package cn.callfans.admin.lite;

import cn.callfans.framework.runtime.RuntimeConfig;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** 连接测试：redis 用本机临时 redis-server 做真实 PING；xxl / minio 用本机假 HTTP 服务；mysql 只验证错误概括（没有真实 MySQL）。 */
class LiteConnectionTesterTest {
    static final String FAKE_PASS = "fake-pass-for-test";
    final LiteConnectionTester tester = new LiteConnectionTester();
    static Process redis;
    static int redisPort;
    @TempDir static Path dir;

    static String redisBinary() {
        String p = System.getProperty("lite.redis.binary");
        for (String c : new String[]{p, "/tmp/pp/redis-server"}) if (c != null && new File(c).canExecute()) return c;
        return null;
    }

    static int freePort(int from) throws Exception {
        for (int p = from; p < from + 200; p++) {
            try (ServerSocket s = new ServerSocket(p, 1, java.net.InetAddress.getByName("127.0.0.1"))) { return p; } catch (Exception ignored) { }
        }
        throw new IllegalStateException("no free port");
    }

    @BeforeAll static void startRedis() throws Exception {
        String bin = redisBinary();
        if (bin == null) return;
        redisPort = freePort(16379);
        redis = new ProcessBuilder(bin, "--port", String.valueOf(redisPort), "--bind", "127.0.0.1", "--save", "", "--appendonly", "no",
                "--requirepass", FAKE_PASS, "--dir", dir.toString()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        long end = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < end) {
            try (var s = new java.net.Socket("127.0.0.1", redisPort)) { return; } catch (Exception e) { Thread.sleep(100); }
        }
    }

    @AfterAll static void stopRedis() throws Exception {
        if (redis != null) { redis.destroy(); redis.waitFor(3, TimeUnit.SECONDS); }
    }

    private RuntimeConfig.Cache cache(String pass) {
        var c = new RuntimeConfig.Cache(); c.mode = "redis"; c.host = "127.0.0.1"; c.port = redisPort; c.database = 0; c.password = pass; return c;
    }

    @Test void redisRealPingWithPassword() {
        Assumptions.assumeTrue(redis != null, "没有可用的 redis-server，跳过真实 PING");
        var r = tester.redis(cache(FAKE_PASS));
        assertTrue(r.ok(), r.message() + " / " + r.detail());
        assertTrue(r.detail().contains("Redis 版本"));
        assertFalse(r.detail().contains(FAKE_PASS));
    }

    @Test void redisWrongPasswordIsAuthFailureAndNotLeaked() {
        Assumptions.assumeTrue(redis != null);
        var r = tester.redis(cache("wrong-pass-xyz"));
        assertFalse(r.ok());
        assertTrue(r.message().contains("认证失败"), r.message());
        assertFalse((r.message() + r.detail()).contains("wrong-pass-xyz"));
    }

    @Test void redisNoPasswordWhenRequired() {
        Assumptions.assumeTrue(redis != null);
        var r = tester.redis(cache(null));
        assertFalse(r.ok());
        assertTrue(r.message().contains("认证失败"), r.message());
    }

    @Test void redisConnectionRefused() throws Exception {
        var c = cache("x"); c.port = freePort(16600);
        var r = tester.redis(c);
        assertFalse(r.ok());
        assertTrue(r.message().contains("连接被拒绝") || r.message().contains("超时"), r.message());
    }

    @Test void redisTestIsReadOnly() {
        Assumptions.assumeTrue(redis != null);
        tester.redis(cache(FAKE_PASS));
        // 再连一次检查 dbsize 为 0：测试连接没有写入任何 key
        var c = cache(FAKE_PASS);
        io.lettuce.core.RedisClient cl = io.lettuce.core.RedisClient.create(io.lettuce.core.RedisURI.builder().withHost("127.0.0.1").withPort(redisPort).withPassword(FAKE_PASS.toCharArray()).build());
        try (var conn = cl.connect()) { assertEquals(0L, conn.sync().dbsize()); } finally { cl.shutdown(); }
    }

    @Test void xxlReachableAndLogin() throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/job-admin/login", ex -> {
            String form = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            boolean ok = form.contains("password=" + FAKE_PASS);
            byte[] b = (ok ? "{\"code\":200}" : "{\"code\":500,\"msg\":\"x\"}").getBytes(StandardCharsets.UTF_8);
            if (ok) ex.getResponseHeaders().add("Set-Cookie", "XXL_JOB_LOGIN_IDENTITY=abc; Path=/");
            ex.sendResponseHeaders(200, b.length); ex.getResponseBody().write(b); ex.close();
        });
        s.createContext("/job-admin/", ex -> { ex.sendResponseHeaders(200, -1); ex.close(); });
        s.start();
        try {
            var j = new RuntimeConfig.Job(); j.mode = "xxl"; j.adminAddresses = "http://127.0.0.1:" + s.getAddress().getPort() + "/job-admin/";
            var noAcct = tester.xxl(j);
            assertTrue(noAcct.ok());
            assertTrue(noAcct.detail().contains("未验证登录"));
            j.adminUser = "admin"; j.adminPassword = FAKE_PASS;
            var good = tester.xxl(j);
            assertTrue(good.ok(), good.message());
            j.adminPassword = "wrong-xyz";
            var bad = tester.xxl(j);
            assertFalse(bad.ok());
            assertTrue(bad.message().contains("认证失败"));
            assertFalse((bad.message() + bad.detail()).contains("wrong-xyz"));
        } finally { s.stop(0); }
    }

    @Test void xxlUnreachable() throws Exception {
        var j = new RuntimeConfig.Job(); j.mode = "xxl"; j.adminAddresses = "http://127.0.0.1:" + freePort(16700) + "/x/";
        var r = tester.xxl(j);
        assertFalse(r.ok());
        assertTrue(r.message().contains("连接被拒绝") || r.message().contains("无法连接") , r.message());
    }

    @Test void mysqlRefusedGivesReadableMessageWithoutPassword() throws Exception {
        var d = new RuntimeConfig.Db(); d.host = "127.0.0.1"; d.port = freePort(16800); d.username = "u"; d.password = "db-pass-xyz";
        var r = tester.mysql(d);
        assertFalse(r.ok());
        assertTrue(r.message().contains("连接被拒绝") || r.message().contains("超时") || r.message().startsWith("测试失败"), r.message());
        assertFalse((r.message() + r.detail()).contains("db-pass-xyz"));
        assertTrue(r.elapsedMs() < 8000);
    }

    @Test void minioForbiddenFromFakeServerIsAuthFailure() throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/", ex -> {
            byte[] b = ("<?xml version=\"1.0\"?><Error><Code>InvalidAccessKeyId</Code><Message>The access key id you provided does not exist</Message></Error>").getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/xml");
            ex.sendResponseHeaders(403, b.length); ex.getResponseBody().write(b); ex.close();
        });
        s.start();
        try {
            var st = new RuntimeConfig.Storage(); st.endpoint = "http://127.0.0.1:" + s.getAddress().getPort(); st.accessKey = "ak-test"; st.secretKey = "sk-xyz-test"; st.bucketPrefix = "cfbucket";
            var r = tester.minio(st);
            assertFalse(r.ok());
            assertTrue(r.message().contains("认证失败"), r.message());
            assertFalse((r.message() + r.detail()).contains("sk-xyz-test"));
        } finally { s.stop(0); }
    }

    @Test void minioBucketMissingIsReportedNotCreated() throws Exception {
        final boolean[] wrote = {false};
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/", ex -> {
            if (!ex.getRequestMethod().equals("HEAD") && !ex.getRequestMethod().equals("GET")) wrote[0] = true;
            if (ex.getRequestMethod().equals("GET") && ex.getRequestURI().getQuery() != null && ex.getRequestURI().getQuery().contains("location")) {
                byte[] b = "<?xml version=\"1.0\"?><LocationConstraint xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\"></LocationConstraint>".getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(200, b.length); ex.getResponseBody().write(b); ex.close(); return;
            }
            byte[] b = ("<?xml version=\"1.0\"?><Error><Code>NoSuchBucket</Code><Message>missing</Message><BucketName>cfbucket</BucketName></Error>").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(404, ex.getRequestMethod().equals("HEAD") ? -1 : b.length);
            if (!ex.getRequestMethod().equals("HEAD")) ex.getResponseBody().write(b);
            ex.close();
        });
        s.start();
        try {
            var st = new RuntimeConfig.Storage(); st.endpoint = "http://127.0.0.1:" + s.getAddress().getPort(); st.accessKey = "ak-test"; st.secretKey = "sk-test"; st.bucketPrefix = "cfbucket";
            var r = tester.minio(st);
            assertTrue(r.ok(), r.message() + " " + r.detail());
            assertTrue(r.detail().contains("尚不存在"));
            assertFalse(wrote[0], "测试连接不得写入/创建");
        } finally { s.stop(0); }
    }

    @Test void sanitizeStripsCredentialsAndLimitsLength() {
        String raw = "failed jdbc url mysql://root:hunter2@db.test:3306/x?password=hunter2&user=a and token=abc123 hunter2\nnext";
        String s = LiteConnectionTester.sanitize(raw, List.of("hunter2"));
        assertFalse(s.contains("hunter2"), s);
        assertFalse(s.contains("abc123"), s);
        assertFalse(s.contains("\n"));
        assertTrue(LiteConnectionTester.sanitize("x".repeat(500), List.of()).length() <= 201);
        assertEquals("连接被拒绝", LiteConnectionTester.summarize(new RuntimeException(new java.net.ConnectException("Connection refused"))));
        assertEquals("库不存在", LiteConnectionTester.summarize(new java.sql.SQLException("Unknown database 'x'", "42000", 1049)));
        assertEquals("认证失败：账号或密码错误", LiteConnectionTester.summarize(new java.sql.SQLException("Access denied for user", "28000", 1045)));
        assertEquals("无法解析主机名", LiteConnectionTester.summarize(new java.net.UnknownHostException("nohost.invalid")));
        assertEquals("连接超时", LiteConnectionTester.summarize(new java.net.SocketTimeoutException("Read timed out")));
    }
}
