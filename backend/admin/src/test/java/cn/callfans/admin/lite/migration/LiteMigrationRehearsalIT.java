package cn.callfans.admin.lite.migration;

import cn.callfans.framework.runtime.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * P5 演练：用本机真实数据的快照，对测试 MySQL / MinIO 做故障注入、并发写入、多轮切换回滚。默认跳过。
 * 环境变量：CALLFANS_IT_REAL_HOME（真实 ~/.callfans，只读）、CALLFANS_IT_MYSQL_PORT、CALLFANS_IT_MINIO、CALLFANS_IT_MINIO_AK/SK。
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class LiteMigrationRehearsalIT {
    static String env(String k) { return System.getenv(k); }
    static final String DB = "cf_p5_rehearsal";
    @TempDir static Path home;
    static int port;
    static RuntimeConfigService cs;
    static Map<String, Long> originalCounts;

    static String jdbc(String db) { return "jdbc:mysql://127.0.0.1:" + port + "/" + db + "?useSSL=false&allowPublicKeyRetrieval=true"; }

    static LiteMigrationService svc(String dbMode, String stMode) {
        return new LiteMigrationService(new MockEnvironment().withProperty("callfans.home", home.toString())
                .withProperty("callfans.db.mode", dbMode).withProperty("callfans.storage.mode", stMode), new MaintenanceGate());
    }

    static LiteMigrationService.Job await(LiteMigrationService s, String kind) throws Exception {
        LiteMigrationService.Job j = s.start(kind);
        for (int i = 0; i < 1200 && "running".equals(j.status); i++) Thread.sleep(250);
        System.out.println("== " + kind + " → " + j.status + "：" + j.message + "（" + j.millis + " ms）");
        j.steps.forEach(st -> System.out.println("   " + st.status + " " + st.name + " " + st.millis + "ms " + st.detail));
        j.summary.forEach((k, v) -> System.out.println("   · " + k + " = " + v));
        if (!"ok".equals(j.status)) j.log.stream().limit(15).forEach(l -> System.out.println("   log: " + l));
        return j;
    }

    static Map<String, Long> counts(Path sqlite) throws Exception {
        Map<String, Long> m = new TreeMap<>();
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + sqlite); Statement st = c.createStatement()) {
            List<String> ts = new ArrayList<>();
            try (ResultSet r = st.executeQuery("select name from sqlite_master where type='table' and name not like 'sqlite_%'")) { while (r.next()) ts.add(r.getString(1)); }
            for (String t : ts) try (ResultSet r = st.executeQuery("select count(*) from `" + t + "`")) { r.next(); m.put(t, r.getLong(1)); }
        }
        return m;
    }

    @BeforeAll
    static void setUp() throws Exception {
        assumeTrue(env("CALLFANS_IT_REAL_HOME") != null && env("CALLFANS_IT_MINIO_AK") != null, "未配置演练环境，跳过");
        port = Integer.parseInt(env("CALLFANS_IT_MYSQL_PORT"));
        try (Connection c = DriverManager.getConnection(jdbc(""), "root", ""); Statement st = c.createStatement()) {
            st.execute("DROP DATABASE IF EXISTS `" + DB + "`");
            st.execute("DROP DATABASE IF EXISTS `cf_p5_foreign`");
        }
        Path real = Path.of(env("CALLFANS_IT_REAL_HOME"));
        Files.createDirectories(home.resolve("db"));
        // 真实库只读取快照
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:file:" + real.resolve("db/app.sqlite") + "?mode=ro"); Statement st = c.createStatement()) {
            st.execute("VACUUM INTO '" + home.resolve("db/app.sqlite") + "'");
        }
        try (var w = Files.walk(real.resolve("storage"))) {
            for (Path p : (Iterable<Path>) w::iterator) {
                Path t = home.resolve("storage").resolve(real.resolve("storage").relativize(p).toString());
                if (Files.isDirectory(p)) Files.createDirectories(t); else Files.copy(p, t);
            }
        }
        originalCounts = counts(home.resolve("db/app.sqlite"));
        System.out.println("真实数据快照：" + originalCounts.size() + " 张表，" + originalCounts.values().stream().mapToLong(Long::longValue).sum() + " 行");
        cs = new RuntimeConfigService(new RuntimeConfigStore(home));
        cs.save("db", Map.of("host", "127.0.0.1", "port", port, "username", "root", "password", "", "dbNames", Map.of("standard", DB)), 0);
        cs.save("storage", Map.of("endpoint", env("CALLFANS_IT_MINIO"), "accessKey", env("CALLFANS_IT_MINIO_AK"), "secretKey", env("CALLFANS_IT_MINIO_SK"), "bucketPrefix", "p5"), 0);
    }

    @Test @Order(1)
    void failureInjectionLeavesConfigUntouched() throws Exception {
        LiteMigrationService s = svc("sqlite", "local");
        // 1. 数据库口令错误
        cs.save("db", Map.of("password", "wrong-password"), 0);
        LiteMigrationService.Job j = await(s, "precheck");
        assertEquals("failed", j.status);
        assertTrue(j.message.contains("认证失败") || j.message.contains("账号或密码"), j.message);
        assertFalse(j.message.contains("wrong-password"), "错误信息不能带出口令");
        cs.save("db", Map.of("password", ""), 0);
        // 2. 别人的非空库：不能覆盖
        try (Connection c = DriverManager.getConnection(jdbc(""), "root", ""); Statement st = c.createStatement()) {
            st.execute("CREATE DATABASE cf_p5_foreign");
            st.execute("CREATE TABLE cf_p5_foreign.social_app_form (id bigint primary key, x varchar(10))");
            st.execute("INSERT INTO cf_p5_foreign.social_app_form VALUES (1,'keep')");
        }
        cs.save("db", Map.of("dbNames", Map.of("standard", "cf_p5_foreign")), 0);
        j = await(s, "trial");
        assertEquals("failed", j.status, "别人的库不能被清空");
        try (Connection c = DriverManager.getConnection(jdbc("cf_p5_foreign"), "root", ""); Statement st = c.createStatement(); ResultSet r = st.executeQuery("select x from social_app_form where id=1")) {
            assertTrue(r.next());
            assertEquals("keep", r.getString(1), "原有数据必须保留");
        }
        cs.save("db", Map.of("dbNames", Map.of("standard", DB)), 0);
        // 3. MinIO 不可达：切换失败、配置不变、停写解除
        String goodEp = cs.current().storage.endpoint;
        cs.save("storage", Map.of("endpoint", "http://127.0.0.1:1"), 0);
        j = await(s, "cutover");
        assertEquals("failed", j.status);
        assertEquals("sqlite", cs.current().db.mode, "失败不能改配置");
        assertEquals("local", cs.current().storage.mode);
        assertFalse(s.gateOn(), "失败后必须解除停写");
        cs.save("storage", Map.of("endpoint", goodEp), 0);
    }

    @Test @Order(2)
    void cutoverUnderConcurrentWritesEitherRetriesOrGivesUpWithoutChangingConfig() throws Exception {
        LiteMigrationService s = svc("sqlite", "local");
        assertEquals("ok", await(s, "trial").status);
        AtomicBoolean stop = new AtomicBoolean();
        Path live = home.resolve("db/app.sqlite");
        Thread w = new Thread(() -> {
            try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + live); Statement st = c.createStatement()) {
                st.execute("PRAGMA busy_timeout=5000");
                while (!stop.get()) { st.execute("UPDATE social_account_active SET total_fans=total_fans+1 WHERE id=1"); Thread.sleep(150); }
            } catch (Exception ignored) { /* 测试写入线程 */ }
        });
        w.start();
        LiteMigrationService.Job j;
        try { j = await(s, "cutover"); } finally { stop.set(true); w.join(); }
        System.out.println("并发写入下的切换结果：" + j.status + "，重试日志条数=" + j.log.stream().filter(l -> l.contains("重新迁移")).count());
        assertEquals("failed", j.status, "持续写入时不应声称成功：快照之后的写入没法保证带过去");
        assertEquals("sqlite", cs.current().db.mode);
        assertFalse(s.gateOn());
    }

    @Test @Order(3)
    void fullCycleTwiceThenDataEqualsOriginal() throws Exception {
        for (int round = 1; round <= 2; round++) {
            System.out.println("————— 第 " + round + " 轮：切换 → 回滚 —————");
            LiteMigrationService s = svc("sqlite", "local");
            LiteMigrationService.Job cut = await(s, "cutover");
            assertEquals("ok", cut.status, cut.message);
            assertEquals("mysql", cs.current().db.mode);
            LiteMigrationService s2 = svc("mysql", "minio");
            LiteMigrationService.Job rb = await(s2, "rollback");
            assertEquals("ok", rb.status, rb.message);
            assertEquals("sqlite", cs.current().db.mode);
            assertEquals("local", cs.current().storage.mode);
        }
        Map<String, Long> after = counts(home.resolve("db/app.sqlite"));
        // 第 2 项测试里并发线程可能改过 social_account_active 的值，但行数不变
        assertEquals(originalCounts, after, "两轮往返之后每张表的行数必须与原始快照一致");
        try (var l = Files.list(home.resolve("db"))) { assertTrue(l.filter(p -> p.getFileName().toString().contains("pre-rollback")).count() >= 2, "每轮回滚都保留了旧文件"); }
    }
}
