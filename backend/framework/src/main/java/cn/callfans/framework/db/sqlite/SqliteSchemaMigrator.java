package cn.callfans.framework.db.sqlite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 极简的 SQLite 结构迁移：执行 {@code classpath*:db/sqlite/V<数字>__*.sql}，用 {@code PRAGMA user_version} 记录已执行到的版本。
 * <ul>
 *   <li>空库会从 V1 开始全部执行；已有库只执行比当前 user_version 大的脚本；</li>
 *   <li>每个脚本在一个事务里执行（SQLite 的 DDL 是事务性的），失败则整个脚本回滚并抛异常，应用不启动；</li>
 *   <li>脚本内用单独一行 {@code -- @@} 分隔语句（触发器体里有分号）。</li>
 * </ul>
 */
public final class SqliteSchemaMigrator {
    private static final Log log = LogFactory.getLog(SqliteSchemaMigrator.class);
    private static final Pattern NAME = Pattern.compile("V(\\d+)__.*\\.sql");
    private static final Pattern SEPARATOR = Pattern.compile("(?m)^-- @@\\s*$");

    private SqliteSchemaMigrator() { }

    /** @return 迁移后的 user_version */
    public static int migrate(DataSource ds, ResourcePatternResolver resolver) {
        try (Connection c = ds.getConnection()) {
            int current = userVersion(c);
            List<Script> scripts = scripts(resolver);
            if (scripts.isEmpty()) throw new IllegalStateException("没有找到 classpath*:db/sqlite/V*__*.sql 迁移脚本");
            for (Script s : scripts) {
                if (s.version <= current) continue;
                log.info("SQLite 结构迁移：执行 " + s.name + "（当前版本 " + current + "）");
                apply(c, s);
                current = s.version;
            }
            return current;
        } catch (SQLException | IOException e) {
            throw new IllegalStateException("SQLite 结构迁移失败：" + e.getMessage(), e);
        }
    }

    private static void apply(Connection c, Script s) throws SQLException {
        boolean auto = c.getAutoCommit();
        c.setAutoCommit(false);
        try (Statement st = c.createStatement()) {
            int n = 0;
            for (String chunk : SEPARATOR.split(s.sql)) {
                n++;
                if (isBlankOrComment(chunk)) continue;
                try {
                    st.execute(chunk);
                } catch (SQLException e) {
                    throw new SQLException(s.name + " 第 " + n + " 段执行失败：" + e.getMessage() + "；语句开头：" + head(chunk), e);
                }
            }
            st.execute("PRAGMA user_version = " + s.version);
            c.commit();
        } catch (SQLException | RuntimeException e) {
            try { c.rollback(); } catch (SQLException ignored) { }
            throw e;
        } finally {
            c.setAutoCommit(auto);
        }
    }

    private static int userVersion(Connection c) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet r = st.executeQuery("PRAGMA user_version")) {
            return r.next() ? r.getInt(1) : 0;
        }
    }

    private static List<Script> scripts(ResourcePatternResolver resolver) throws IOException {
        List<Script> out = new ArrayList<>();
        for (Resource r : resolver.getResources("classpath*:db/sqlite/V*__*.sql")) {
            String name = r.getFilename();
            Matcher m = name == null ? null : NAME.matcher(name);
            if (m == null || !m.matches()) continue;
            out.add(new Script(Integer.parseInt(m.group(1)), name, new String(r.getContentAsByteArray(), StandardCharsets.UTF_8)));
        }
        out.sort(Comparator.comparingInt(s -> s.version));
        for (int i = 1; i < out.size(); i++) {
            if (out.get(i).version == out.get(i - 1).version) throw new IllegalStateException("迁移脚本版本号重复：" + out.get(i).name);
        }
        return out;
    }

    private static boolean isBlankOrComment(String chunk) {
        for (String line : chunk.split("\n")) {
            String t = line.trim();
            if (!t.isEmpty() && !t.startsWith("--")) return false;
        }
        return true;
    }

    private static String head(String chunk) {
        String t = chunk.replaceAll("(?m)^\\s*--.*$", "").trim().replaceAll("\\s+", " ");
        return t.length() > 80 ? t.substring(0, 80) + "…" : t;
    }

    private record Script(int version, String name, String sql) { }
}
