package cn.callfans.framework.migration;

import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * 在空的 MySQL 库里建出 Lite 的完整表结构（与 scripts/dev/build-mysql-schema.sh 同顺序、同规则）。
 * <ul>
 *   <li>只对<b>没有任何表的库</b>执行：01 脚本是 mysqldump，会先 DROP 同名表，绝不能碰有数据的库。</li>
 *   <li>脚本里写死的库名 {@code callfans-standard} 改写成目标库名。</li>
 *   <li>最后把全库统一成 utf8mb4_unicode_ci（上游表里混着 3 种排序规则，合库后会报 Illegal mix of collations）。</li>
 * </ul>
 */
public final class MysqlSchemaInstaller {
    private static final List<String> SCRIPTS = List.of("01_schema", "06_ai_log", "07_app_form", "08_arm_max_concurrency", "09_rx_schema", "10_lite_schema");
    private final Consumer<String> progress;

    public MysqlSchemaInstaller(Consumer<String> progress) { this.progress = progress == null ? s -> { } : progress; }

    public static int tableCount(Connection c, String db) throws SQLException {
        try (var ps = c.prepareStatement("select count(*) from information_schema.tables where table_schema=? and table_type='BASE TABLE'")) {
            ps.setString(1, db);
            try (ResultSet r = ps.executeQuery()) { r.next(); return r.getInt(1); }
        }
    }

    /** @return 建出的表数 */
    public int install(Connection c, String db) throws Exception {
        if (!db.matches("[A-Za-z0-9_-]{1,64}")) throw new IllegalArgumentException("库名不合法");
        try (Statement st = c.createStatement()) {
            st.execute("CREATE DATABASE IF NOT EXISTS `" + db + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        }
        c.setCatalog(db);
        int existing = tableCount(c, db);
        if (existing > 0) throw new IllegalStateException("目标库不是空库（已有 " + existing + " 张表），不会执行建表脚本");
        // mysqldump 把这些会话设置放在 /*!40014 … */ 注释里，Spring 的脚本执行器会把块注释当注释丢掉，所以这里显式设置，结束后还原
        String oldMode;
        try (Statement st = c.createStatement(); ResultSet r = st.executeQuery("select @@SESSION.sql_mode")) { r.next(); oldMode = r.getString(1); }
        try (Statement st = c.createStatement()) {
            st.execute("SET SESSION FOREIGN_KEY_CHECKS=0");
            st.execute("SET SESSION sql_mode='NO_AUTO_VALUE_ON_ZERO'");
            st.execute("SET NAMES utf8mb4");
        }
        try {
            runScripts(c, db);
        } finally {
            try (Statement st = c.createStatement()) {
                st.execute("SET SESSION FOREIGN_KEY_CHECKS=1");
                st.execute("SET SESSION sql_mode='" + oldMode.replace("'", "''") + "'");
            }
        }
        List<String> tables = new ArrayList<>();
        try (var ps = c.prepareStatement("select table_name from information_schema.tables where table_schema=? and table_type='BASE TABLE'")) {
            ps.setString(1, db);
            try (ResultSet r = ps.executeQuery()) { while (r.next()) tables.add(r.getString(1)); }
        }
        try (Statement st = c.createStatement()) {
            for (String t : tables) st.execute("ALTER TABLE `" + t.replace("`", "``") + "` CONVERT TO CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        }
        progress.accept("建表完成：" + tables.size() + " 张");
        return tables.size();
    }

    private void runScripts(Connection c, String db) throws Exception {
        for (String name : SCRIPTS) {
            String sql = new String(new ClassPathResource("migration/mysql-schema/" + name + ".sql").getInputStream().readAllBytes(), StandardCharsets.UTF_8)
                    .replace("\uFEFF", "").replace("callfans-standard", db);
            ScriptUtils.executeSqlScript(c, new EncodedResource(new org.springframework.core.io.ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8)), "UTF-8"));
            progress.accept("已执行 " + name);
        }
    }
}
