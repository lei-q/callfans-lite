package cn.callfans.admin.lite.migration;

import cn.callfans.framework.runtime.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.*;
import java.sql.*;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 迁移向导全流程联调（需要本机 MySQL 和 MinIO，默认跳过）。
 * 运行：CALLFANS_IT_SQLITE=/path/源库副本.sqlite CALLFANS_IT_MYSQL_PORT=13306 CALLFANS_IT_MINIO=http://127.0.0.1:19000
 *      CALLFANS_IT_MINIO_AK=… CALLFANS_IT_MINIO_SK=… mvn -pl admin test -Dtest=LiteMigrationServiceIT
 * MySQL 用 root 空密码（仅测试环境）；库名 cf_it_wizard 每次先删后建。
 */
class LiteMigrationServiceIT {
    @TempDir Path home;

    private static String env(String k) { return System.getenv(k); }

    private LiteMigrationService service(String dbMode, String storageMode) {
        MockEnvironment e = new MockEnvironment()
                .withProperty("callfans.home", home.toString())
                .withProperty("callfans.db.mode", dbMode)
                .withProperty("callfans.storage.mode", storageMode);
        return new LiteMigrationService(e, new MaintenanceGate());
    }

    private LiteMigrationService.Job await(LiteMigrationService s, String kind) throws Exception {
        LiteMigrationService.Job j = s.start(kind);
        for (int i = 0; i < 600 && "running".equals(j.status); i++) Thread.sleep(500);
        System.out.println("== " + kind + " → " + j.status + "：" + j.message + "（" + j.millis + " ms）");
        j.steps.forEach(st -> System.out.println("   " + st.status + " " + st.name + " " + st.millis + "ms " + st.detail));
        if (!"ok".equals(j.status)) j.log.forEach(l -> System.out.println("   log: " + l));
        return j;
    }

    @Test
    void wizardEndToEnd() throws Exception {
        assumeTrue(env("CALLFANS_IT_SQLITE") != null && env("CALLFANS_IT_MINIO_AK") != null, "未配置联调环境，跳过");
        int port = Integer.parseInt(env("CALLFANS_IT_MYSQL_PORT"));
        String dbName = "cf_it_wizard";
        try (Connection c = DriverManager.getConnection("jdbc:mysql://127.0.0.1:" + port + "/?useSSL=false&allowPublicKeyRetrieval=true", "root", "");
             Statement st = c.createStatement()) { st.execute("DROP DATABASE IF EXISTS `" + dbName + "`"); }

        Files.createDirectories(home.resolve("db"));
        Path live = home.resolve("db/app.sqlite");
        Files.copy(Path.of(env("CALLFANS_IT_SQLITE")), live);
        Path bucket = home.resolve("storage/social-media");
        Files.createDirectories(bucket);
        Files.writeString(bucket.resolve("a.txt"), "hello");
        Files.writeString(bucket.resolve("中文名.md"), "# 文档");

        RuntimeConfigService cs = new RuntimeConfigService(new RuntimeConfigStore(home));
        cs.save("db", Map.of("host", "127.0.0.1", "port", port, "username", "root", "password", "", "dbNames", Map.of("standard", dbName)), 0);
        cs.save("storage", Map.of("endpoint", env("CALLFANS_IT_MINIO"), "accessKey", env("CALLFANS_IT_MINIO_AK"), "secretKey", env("CALLFANS_IT_MINIO_SK"), "bucketPrefix", "itw"), 0);

        LiteMigrationService s = service("sqlite", "local");
        assertEquals("ok", await(s, "precheck").status);
        assertEquals("ok", await(s, "backup").status);
        LiteMigrationService.Job trial = await(s, "trial");
        assertEquals("ok", trial.status, trial.message);
        assertTrue(((Number) trial.summary.get("rowsMigrated")).longValue() > 1000);
        // 再试一次：库已是向导灌过的，应能清空重导
        assertEquals("ok", await(s, "trial").status);

        LiteMigrationService.Job cut = await(s, "cutover");
        assertEquals("ok", cut.status, cut.message);
        assertTrue(cut.restartRequired);
        assertTrue(s.gateOn(), "切换成功后保持只读直到重启");
        RuntimeConfig after = cs.current();
        assertEquals("mysql", after.db.mode);
        assertEquals("minio", after.storage.mode);
        assertTrue(s.state().backupFile != null && Files.isRegularFile(Path.of(s.state().backupFile)));

        // —— 模拟重启后（MySQL / MinIO 模式）又产生了新数据，然后回滚 ——
        long marker = System.currentTimeMillis();
        try (Connection c = DriverManager.getConnection("jdbc:mysql://127.0.0.1:" + port + "/" + dbName + "?useSSL=false&allowPublicKeyRetrieval=true", "root", "");
             Statement st = c.createStatement()) {
            st.execute("UPDATE social_account_active SET total_fans=777, total_active_time=3.7 WHERE id=1");
        }
        io.minio.MinioClient mc = io.minio.MinioClient.builder().endpoint(env("CALLFANS_IT_MINIO")).credentials(env("CALLFANS_IT_MINIO_AK"), env("CALLFANS_IT_MINIO_SK")).build();
        byte[] extra = "新增文件".getBytes();
        mc.putObject(io.minio.PutObjectArgs.builder().bucket("itw-social-media").object("new-after-switch.txt").stream(new java.io.ByteArrayInputStream(extra), extra.length, -1).build());

        LiteMigrationService s2 = service("mysql", "minio");
        assertThrows(RuntimeConfigException.class, () -> s2.start("trial"), "高性能模式下不能再做试迁移");
        LiteMigrationService.Job rb = await(s2, "rollback");
        assertEquals("ok", rb.status, rb.message);
        assertEquals("sqlite", cs.current().db.mode);
        assertEquals("local", cs.current().storage.mode);
        assertEquals("new-after-switch.txt", Files.list(bucket).map(p -> p.getFileName().toString()).filter(n -> n.startsWith("new-")).findFirst().orElse(null), "切换后产生的文件被拉回");
        assertTrue(Files.list(home.resolve("db")).anyMatch(p -> p.getFileName().toString().contains("pre-rollback")), "旧 SQLite 改名保留");
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + live); Statement st = c.createStatement(); ResultSet r = st.executeQuery("PRAGMA integrity_check")) {
            r.next();
            assertEquals("ok", r.getString(1));
        }
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + live); Statement st = c.createStatement(); ResultSet r = st.executeQuery("select total_fans, total_active_time from social_account_active where id=1")) {
            r.next();
            assertEquals(777, r.getInt(1), "切换后在 MySQL 里产生的修改回滚后还在");
            assertEquals(3.7, r.getDouble(2), 1e-9);
        }
    }
}
