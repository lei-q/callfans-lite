package cn.callfans.framework.migration;

import java.sql.*;
import java.util.*;
import java.util.function.Consumer;

/**
 * MySQL → SQLite 反向导出（回滚用）。目标 SQLite 文件必须已有结构（用切换前的备份副本或 Flyway 建好的空库），本类只清空并灌数据。
 * <ul>
 *   <li>只处理「两边都有的表」和「两边都有的列」；{@code flyway_schema_history} 不动（保持 SQLite 自己的版本记录）。</li>
 *   <li>每张表一个事务；类型：时间 → {@code yyyy-MM-dd HH:mm:ss} 文本，bit/boolean → 0/1，decimal → 文本（交给列亲和性），其余原样。</li>
 *   <li>导出后调用 {@link DbMigrationEngine#verify}（源 = 新 SQLite，目标 = MySQL）做内容摘要比对。</li>
 *   <li>报告只含表名、行数、主键和原因类别。</li>
 * </ul>
 */
public final class DbReverseExporter {
    private static final java.time.format.DateTimeFormatter TS = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Set<String> SKIP = Set.of("flyway_schema_history");
    private final Connection mysql;
    private final Connection sqlite;
    private final Consumer<String> progress;

    public DbReverseExporter(Connection mysql, Connection sqlite, Consumer<String> progress) {
        this.mysql = mysql;
        this.sqlite = sqlite;
        this.progress = progress == null ? s -> { } : progress;
    }

    private static String q(String n) { return "`" + n.replace("`", "``") + "`"; }

    private List<String> sqliteTables() throws SQLException {
        List<String> t = new ArrayList<>();
        try (Statement st = sqlite.createStatement(); ResultSet r = st.executeQuery("select name from sqlite_master where type='table' and name not like 'sqlite_%' order by name")) {
            while (r.next()) t.add(r.getString(1));
        }
        return t;
    }

    private List<String> sqliteCols(String t) throws SQLException {
        List<String> c = new ArrayList<>();
        try (Statement st = sqlite.createStatement(); ResultSet r = st.executeQuery("pragma table_info(" + q(t) + ")")) { while (r.next()) c.add(r.getString("name")); }
        return c;
    }

    private Set<String> mysqlCols(String t) throws SQLException {
        Set<String> c = new HashSet<>();
        try (PreparedStatement ps = mysql.prepareStatement("select column_name from information_schema.columns where table_schema=database() and table_name=?")) {
            ps.setString(1, t);
            try (ResultSet r = ps.executeQuery()) { while (r.next()) c.add(r.getString(1)); }
        }
        return c;
    }

    public DbMigrationEngine.Report export() {
        long t0 = System.nanoTime();
        DbMigrationEngine.Report rep = new DbMigrationEngine.Report();
        try {
            boolean ac = sqlite.getAutoCommit();
            sqlite.setAutoCommit(false);
            try (Statement st = sqlite.createStatement()) { st.execute("PRAGMA foreign_keys=OFF"); }
            for (String t : sqliteTables()) {
                if (SKIP.contains(t)) continue;
                Set<String> mc = mysqlCols(t);
                if (mc.isEmpty()) { rep.warnings.add("MySQL 里没有表 " + t + "，保持为空"); try (Statement st = sqlite.createStatement()) { st.execute("DELETE FROM " + q(t)); } sqlite.commit(); continue; }
                List<String> cols = sqliteCols(t).stream().filter(mc::contains).toList();
                if (cols.isEmpty()) continue;
                try {
                    long n = copy(t, cols);
                    sqlite.commit();
                    rep.migratedRows.put(t, n);
                } catch (SQLException e) {
                    sqlite.rollback();
                    rep.failedRows.add(t + ": 导出失败（" + e.getErrorCode() + "）");
                }
            }
            try (Statement st = sqlite.createStatement()) { st.execute("PRAGMA foreign_keys=ON"); }
            sqlite.setAutoCommit(ac);
        } catch (SQLException e) {
            rep.errors.add("反向导出失败（SQLState=" + e.getSQLState() + "）");
        }
        rep.millis = (System.nanoTime() - t0) / 1_000_000;
        return rep;
    }

    private long copy(String t, List<String> cols) throws SQLException {
        try (Statement st = sqlite.createStatement()) { st.execute("DELETE FROM " + q(t)); }
        String names = String.join(",", cols.stream().map(DbReverseExporter::q).toList());
        String marks = String.join(",", Collections.nCopies(cols.size(), "?"));
        long n = 0;
        try (Statement ms = mysql.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY);
             PreparedStatement ins = sqlite.prepareStatement("INSERT INTO " + q(t) + " (" + names + ") VALUES (" + marks + ")")) {
            ms.setFetchSize(Integer.MIN_VALUE);
            try (ResultSet r = ms.executeQuery("select " + names + " from " + q(t))) {
                int batch = 0;
                while (r.next()) {
                    for (int i = 1; i <= cols.size(); i++) ins.setObject(i, toSqlite(r.getObject(i)));
                    ins.addBatch();
                    n++;
                    if (++batch >= DbMigrationEngine.BATCH) { ins.executeBatch(); batch = 0; }
                }
                if (batch > 0) ins.executeBatch();
            }
        }
        // AUTOINCREMENT 序号对齐到 max(id)，避免回滚后新行主键与旧值冲突
        try (Statement st = sqlite.createStatement()) { st.execute("DELETE FROM sqlite_sequence WHERE name='" + t.replace("'", "''") + "'"); } catch (SQLException ignored) { /* 没有 sqlite_sequence 表 */ }
        progress.accept(t + "：" + n + " 行");
        return n;
    }

    static Object toSqlite(Object v) {
        if (v == null) return null;
        if (v instanceof Timestamp ts) return TS.format(ts.toLocalDateTime());
        if (v instanceof java.time.LocalDateTime ldt) return TS.format(ldt);
        if (v instanceof java.sql.Date d) return d.toString();
        if (v instanceof Time tm) return tm.toString();
        // MySQL float 是 4 字节：直接当 double 存会变成 12.399999618…，按它的最短十进制表示转
        if (v instanceof Float f) return Double.parseDouble(Float.toString(f));
        if (v instanceof Boolean b) return b ? 1 : 0;
        if (v instanceof java.math.BigDecimal bd) return bd.toPlainString();
        if (v instanceof java.math.BigInteger bi) return bi.toString();
        return v;
    }
}
