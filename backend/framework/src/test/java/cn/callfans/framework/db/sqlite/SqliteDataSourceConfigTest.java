package cn.callfans.framework.db.sqlite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class SqliteDataSourceConfigTest {

    @Import(SqliteDataSourceConfig.class)
    static class App { }

    private ConfigurableApplicationContext start(Path db) {
        return new SpringApplicationBuilder(App.class).web(WebApplicationType.NONE)
                .properties("callfans.db.mode=sqlite", "callfans.db.sqlite.path=" + db, "callfans.timezone=" + java.time.ZoneId.systemDefault())
                .run();
    }

    private static String one(Connection c, String sql) throws Exception {
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery(sql)) { r.next(); return r.getString(1); }
    }

    @Test
    void createsBaselineSchemaOnEmptyDbAndIsIdempotent(@TempDir Path tmp) throws Exception {
        Path db = tmp.resolve("sub/app.sqlite");
        try (ConfigurableApplicationContext ctx = start(db)) {
            DataSource ds = ctx.getBean(DataSource.class);
            try (Connection c = ds.getConnection()) {
                assertEquals(String.valueOf(latestMigrationVersion()), one(c, "PRAGMA user_version"));   // 随迁移文件自动变化，不再写死
                assertEquals("142", one(c, "select count(*) from sqlite_master where type='table' and name not like 'sqlite_%'"));
                assertEquals("63", one(c, "select count(*) from sqlite_master where type='trigger'"));
                assertEquals("wal", one(c, "PRAGMA journal_mode"));
                // 兼容函数在池里的连接上可用
                assertTrue(one(c, "select now()").matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"));
                // 写一行，再重启，数据仍在，且没有重复建表
                try (Statement s = c.createStatement()) { s.execute("insert into sys_config(config_name, config_key) values ('k','v')"); }
            }
        }
        try (ConfigurableApplicationContext ctx = start(db)) {
            try (Connection c = ctx.getBean(DataSource.class).getConnection()) {
                assertEquals("1", one(c, "select count(*) from sys_config where config_key='v'"));
                assertEquals("142", one(c, "select count(*) from sqlite_master where type='table' and name not like 'sqlite_%'"));
            }
        }
    }

    @Test
    void defaultTimestampIsLocalTimeAndOnUpdateTriggerWorks(@TempDir Path tmp) throws Exception {
        try (ConfigurableApplicationContext ctx = start(tmp.resolve("t.sqlite"));
             Connection c = ctx.getBean(DataSource.class).getConnection(); Statement s = c.createStatement()) {
            s.execute("insert into mobile_android_config_imei(snr) values ('1')");
            LocalDateTime created = LocalDateTime.parse(one(c, "select create_time from mobile_android_config_imei").replace(' ', 'T'));
            // 默认值应是本地时间（不是 UTC）：与 Java 本地时间相差不超过 5 秒
            assertTrue(Duration.between(created, LocalDateTime.now()).abs().getSeconds() < 5, "create_time=" + created);
            // 显式改 update_time 时，触发器不应覆盖
            s.execute("update mobile_android_config_imei set update_time='2000-01-01 00:00:00'");
            assertEquals("2000-01-01 00:00:00", one(c, "select update_time from mobile_android_config_imei"));
            // 只改别的列时，update_time 自动刷新（MySQL 的 ON UPDATE CURRENT_TIMESTAMP 语义）
            s.execute("update mobile_android_config_imei set status='disposal'");
            LocalDateTime updated = LocalDateTime.parse(one(c, "select update_time from mobile_android_config_imei").replace(' ', 'T'));
            assertTrue(Duration.between(updated, LocalDateTime.now()).abs().getSeconds() < 5, "update_time=" + updated);
        }
    }

    @Test
    void failedMigrationRollsBackAndRefusesToStart(@TempDir Path tmp) throws Exception {
        // 预先放一张与基线里某个索引同名的表 → 基线执行到该索引时必然失败，整个脚本应回滚
        Path db = tmp.resolve("bad.sqlite");
        try (java.sql.Connection c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + db); Statement s = c.createStatement()) {
            s.execute("create table sys_dict_type__dict_type(a integer)");
        }
        Exception e = assertThrows(Exception.class, () -> start(db));
        Throwable r = e; while (r.getCause() != null) r = r.getCause();
        assertTrue(String.valueOf(r.getMessage()).contains("执行失败") || String.valueOf(e.getMessage()).contains("迁移失败"), r.getMessage());
        try (java.sql.Connection c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + db)) {
            assertEquals("0", one(c, "PRAGMA user_version"));                                   // 版本未推进
            assertEquals("1", one(c, "select count(*) from sqlite_master where type='table'")); // 回滚后只剩手工建的那张（基线里已建的表全部撤销）
        }
    }

    /** classpath 里 db/sqlite/V<数字>__*.sql 的最大版本号 */
    private static int latestMigrationVersion() throws Exception {
        int max = 0;
        for (var r : new org.springframework.core.io.support.PathMatchingResourcePatternResolver().getResources("classpath*:db/sqlite/V*__*.sql")) {
            String n = r.getFilename();
            if (n != null) max = Math.max(max, Integer.parseInt(n.substring(1, n.indexOf("__"))));
        }
        return max;
    }
}
