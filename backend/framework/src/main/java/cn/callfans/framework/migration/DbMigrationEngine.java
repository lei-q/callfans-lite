package cn.callfans.framework.migration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.*;
import java.util.*;
import java.util.function.Consumer;

/**
 * SQLite → MySQL 数据迁移引擎（纯 JDBC，无 Spring 依赖，便于命令行和设置页向导共用）。
 * <p>三个阶段，都可以单独重跑：
 * <ol>
 *   <li>{@link #preCheck}：只读。比对表/列、统计行数、目标库是否为空、会丢数据的列。</li>
 *   <li>{@link #migrate}：分批导入；每张表一个事务；批失败后逐行重试，只记录「表名 + 主键」不记录行内容；结束后修正自增起点。</li>
 *   <li>{@link #verify}：行数 + 每表全部行的内容摘要（与行顺序无关）；不一致再按主键定位。</li>
 * </ol>
 * 安全约束：任何报告、日志、异常里都不出现行内容和凭据。
 */
public class DbMigrationEngine {
    public static final int BATCH = 1000;

    private static final ObjectMapper CANON = new ObjectMapper().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

    private final Connection src;
    private final Connection dst;
    private final Consumer<String> progress;

    public DbMigrationEngine(Connection source, Connection target, Consumer<String> progress) {
        this.src = source;
        this.dst = target;
        this.progress = progress == null ? s -> { } : progress;
    }

    // ------------------------------------------------------------------ 元数据

    public record Col(String name, String type, boolean nullable, boolean autoIncrement, boolean hasDefault, String defaultValue) { }

    public static class Report {
        public final List<String> errors = new ArrayList<>();      // 阻塞项
        public final List<String> warnings = new ArrayList<>();
        public final Map<String, Long> sourceRows = new LinkedHashMap<>();
        public final Map<String, Long> targetRows = new LinkedHashMap<>();
        public final Map<String, Long> migratedRows = new LinkedHashMap<>();
        public final List<String> failedRows = new ArrayList<>();   // "表(主键=…): 原因类别"，不含行内容
        public final Map<String, String> mismatches = new LinkedHashMap<>();
        public long millis;

        public boolean ok() { return errors.isEmpty() && failedRows.isEmpty() && mismatches.isEmpty(); }
    }

    List<String> sourceTables() throws SQLException {
        List<String> t = new ArrayList<>();
        try (Statement st = src.createStatement();
             ResultSet r = st.executeQuery("select name from sqlite_master where type='table' and name not like 'sqlite_%' order by name")) {
            while (r.next()) t.add(r.getString(1));
        }
        return t;
    }

    List<String> sourceColumns(String table) throws SQLException {
        List<String> c = new ArrayList<>();
        try (Statement st = src.createStatement(); ResultSet r = st.executeQuery("pragma table_info(" + q(table) + ")")) {
            while (r.next()) c.add(r.getString("name"));
        }
        return c;
    }

    List<String> sourcePk(String table) throws SQLException {
        TreeMap<Integer, String> m = new TreeMap<>();
        try (Statement st = src.createStatement(); ResultSet r = st.executeQuery("pragma table_info(" + q(table) + ")")) {
            while (r.next()) if (r.getInt("pk") > 0) m.put(r.getInt("pk"), r.getString("name"));
        }
        return new ArrayList<>(m.values());
    }

    Map<String, Map<String, Col>> targetSchema() throws SQLException {
        Map<String, Map<String, Col>> out = new LinkedHashMap<>();
        String sql = "select table_name, column_name, data_type, is_nullable, extra, column_default from information_schema.columns "
                + "where table_schema = database() order by table_name, ordinal_position";
        try (Statement st = dst.createStatement(); ResultSet r = st.executeQuery(sql)) {
            while (r.next()) {
                out.computeIfAbsent(r.getString(1), k -> new LinkedHashMap<>()).put(r.getString(2),
                        new Col(r.getString(2), r.getString(3).toLowerCase(), "YES".equalsIgnoreCase(r.getString(4)),
                                r.getString(5) != null && r.getString(5).toLowerCase().contains("auto_increment"), r.getString(6) != null, r.getString(6)));
            }
        }
        return out;
    }

    long count(Connection c, String table) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet r = st.executeQuery("select count(*) from " + q(table))) {
            r.next();
            return r.getLong(1);
        }
    }

    // ------------------------------------------------------------------ 1. 预检

    public Report preCheck() throws SQLException {
        long t0 = System.currentTimeMillis();
        Report rep = new Report();
        Map<String, Map<String, Col>> target = targetSchema();
        for (String t : sourceTables()) {
            long n = count(src, t);
            rep.sourceRows.put(t, n);
            Map<String, Col> tc = target.get(t);
            if (tc == null) {
                if (n > 0) rep.errors.add("目标库缺表且源表有数据：" + t + "（" + n + " 行）");
                else rep.warnings.add("目标库缺表（源表为空）：" + t);
                continue;
            }
            rep.targetRows.put(t, count(dst, t));
            if (rep.targetRows.get(t) > 0) rep.errors.add("目标表不是空的：" + t + "（" + rep.targetRows.get(t) + " 行）；要覆盖请显式清空");
            for (String c : sourceColumns(t)) {
                if (tc.containsKey(c)) continue;
                long nonNull = 0;
                try (Statement st = src.createStatement();
                     ResultSet r = st.executeQuery("select count(*) from " + q(t) + " where " + q(c) + " is not null")) {
                    r.next();
                    nonNull = r.getLong(1);
                }
                if (nonNull > 0) rep.errors.add("会丢数据：源表 " + t + " 的列 " + c + " 在目标库不存在，且有 " + nonNull + " 行非空值");
                else rep.warnings.add("源表 " + t + " 的列 " + c + " 在目标库不存在（全部为空，可忽略）");
            }
            for (Col c : tc.values()) {
                if (!sourceColumns(t).contains(c.name()) && !c.nullable() && !c.autoIncrement() && !c.hasDefault())
                    rep.warnings.add("目标表 " + t + " 的列 " + c.name() + " 在源库没有且不允许为空，导入将使用列默认值");
            }
        }
        for (String t : target.keySet()) if (!rep.sourceRows.containsKey(t)) rep.warnings.add("目标库多出的表（源库没有）：" + t);
        rep.millis = System.currentTimeMillis() - t0;
        return rep;
    }

    // ------------------------------------------------------------------ 2. 导入

    /** @param truncate 导入前先清空目标表（只有显式要求才清空） */
    public Report migrate(boolean truncate) throws SQLException {
        long t0 = System.currentTimeMillis();
        Report rep = new Report();
        Map<String, Map<String, Col>> target = targetSchema();
        boolean oldAuto = dst.getAutoCommit();
        dst.setAutoCommit(false);
        try (Statement st = dst.createStatement()) {
            st.execute("SET FOREIGN_KEY_CHECKS=0");
            st.execute("SET SESSION group_concat_max_len=1048576");
        }
        try {
            for (String t : sourceTables()) {
                Map<String, Col> tc = target.get(t);
                if (tc == null) { rep.warnings.add("跳过（目标库没有该表）：" + t); continue; }
                List<String> cols = new ArrayList<>();
                for (String c : sourceColumns(t)) if (tc.containsKey(c)) cols.add(c);
                if (cols.isEmpty()) continue;
                long before = count(dst, t);
                if (before > 0 && !truncate) { rep.errors.add("目标表不是空的，未导入：" + t); continue; }
                if (before > 0) { try (Statement st = dst.createStatement()) { st.execute("DELETE FROM " + q(t)); } dst.commit(); }
                long n = copyTable(t, cols, tc, rep);
                rep.migratedRows.put(t, n);
                fixAutoIncrement(t, tc);
                dst.commit();
                progress.accept("已导入 " + t + "：" + n + " 行");
            }
        } catch (SQLException | RuntimeException e) {
            try { dst.rollback(); } catch (SQLException ignored) { /* 已出错 */ }
            throw e;
        } finally {
            try (Statement st = dst.createStatement()) { st.execute("SET FOREIGN_KEY_CHECKS=1"); } catch (SQLException ignored) { /* 连接可能已坏 */ }
            dst.setAutoCommit(oldAuto);
        }
        rep.millis = System.currentTimeMillis() - t0;
        return rep;
    }

    private long copyTable(String t, List<String> cols, Map<String, Col> tc, Report rep) throws SQLException {
        String insert = "INSERT INTO " + q(t) + " (" + join(cols) + ") VALUES (" + "?,".repeat(cols.size()).replaceAll(",$", "") + ")";
        List<String> pk = sourcePk(t);
        long total = 0;
        Map<String, Long> counters = new LinkedHashMap<>();
        List<Object[]> buf = new ArrayList<>(BATCH);
        try (Statement st = src.createStatement(); ResultSet r = st.executeQuery("select " + join(cols) + " from " + q(t));
             PreparedStatement ps = dst.prepareStatement(insert)) {
            while (r.next()) {
                Object[] row = new Object[cols.size()];
                for (int i = 0; i < row.length; i++) row[i] = convert(r.getObject(i + 1), tc.get(cols.get(i)), t + "." + cols.get(i), counters);
                buf.add(row);
                if (buf.size() >= BATCH) { total += flush(t, cols, pk, ps, buf, rep); buf.clear(); }
            }
            if (!buf.isEmpty()) total += flush(t, cols, pk, ps, buf, rep);
        }
        counters.forEach((k, n) -> rep.warnings.add("值被转换（" + n + " 个）：" + k));
        return total;
    }

    private long flush(String t, List<String> cols, List<String> pk, PreparedStatement ps, List<Object[]> buf, Report rep) throws SQLException {
        try {
            for (Object[] row : buf) { bind(ps, row); ps.addBatch(); }
            ps.executeBatch();
            return buf.size();
        } catch (SQLException batchFail) {
            // 整批失败：回到批开始前，逐行重试，找出具体哪几行有问题（记主键与原因类别，不记行内容）
            dst.rollback();
            long ok = 0;
            for (Object[] row : buf) {
                try { bind(ps, row); ps.executeUpdate(); ok++; }
                catch (SQLException e) { rep.failedRows.add(t + "(" + pkText(cols, pk, row) + "): " + category(e)); }
            }
            return ok;
        }
    }

    private static void bind(PreparedStatement ps, Object[] row) throws SQLException {
        for (int i = 0; i < row.length; i++) {
            if (row[i] == null) ps.setObject(i + 1, null); else ps.setObject(i + 1, row[i]);
        }
    }

    /**
     * SQLite 的弱类型值转成 MySQL 能接受的值。只做**不丢信息**的转换，并计数写进报告：
     * 空字符串/零日期 → NULL（可空时）；非法 JSON → 以 JSON 字符串存（内容原样保留）；
     * NOT NULL 列收到 NULL → 用列默认值，没有默认值时数值用 0、文本用空串。其余原样交给 MySQL 校验。
     */
    static Object convert(Object v, Col c, String where, Map<String, Long> counters) {
        String type = c.type();
        boolean temporal = type.equals("date") || type.equals("datetime") || type.equals("timestamp");
        if (v == null) {
            if (c.nullable() || c.autoIncrement()) return null;
            if (c.hasDefault() && !temporal && c.defaultValue() != null && !c.defaultValue().toUpperCase().startsWith("CURRENT_TIMESTAMP")) {
                count(counters, where + "：NULL → 列默认值");
                return c.defaultValue();
            }
            if (isNumeric(type)) { count(counters, where + "：NULL → 0"); return 0; }
            if (isText(type)) { count(counters, where + "：NULL → 空串"); return ""; }
            return null;
        }
        if (temporal && v instanceof String s) {
            String x = s.trim();
            if (x.isEmpty() || x.startsWith("0000-00-00")) return c.nullable() ? null : v;
            return x.replace('T', ' ');
        }
        if (type.equals("json") && v instanceof String s) {
            if (s.isBlank()) return c.nullable() ? null : "null";
            if (!validJson(s)) {
                count(counters, where + "：非 JSON 文本 → 存为 JSON 字符串");
                try { return CANON.writeValueAsString(s); } catch (Exception e) { throw new IllegalStateException(e); }
            }
        }
        return v;
    }

    private static void count(Map<String, Long> m, String k) { if (m != null) m.merge(k, 1L, Long::sum); }

    private static boolean validJson(String s) {
        try { CANON.readTree(s); return true; } catch (Exception e) { return false; }
    }

    private static boolean isNumeric(String t) {
        return switch (t) { case "tinyint", "smallint", "mediumint", "int", "bigint", "bit", "decimal", "double", "float" -> true; default -> false; };
    }

    private static boolean isText(String t) {
        return switch (t) { case "char", "varchar", "text", "tinytext", "mediumtext", "longtext" -> true; default -> false; };
    }

    private void fixAutoIncrement(String t, Map<String, Col> tc) throws SQLException {
        for (Col c : tc.values()) {
            if (!c.autoIncrement()) continue;
            long max;
            try (Statement st = dst.createStatement(); ResultSet r = st.executeQuery("select coalesce(max(" + q(c.name()) + "),0) from " + q(t))) {
                r.next();
                max = r.getLong(1);
            }
            try (Statement st = dst.createStatement()) { st.execute("ALTER TABLE " + q(t) + " AUTO_INCREMENT = " + (max + 1)); }
        }
    }

    // ------------------------------------------------------------------ 3. 校验

    public Report verify() throws SQLException {
        long t0 = System.currentTimeMillis();
        Report rep = new Report();
        Map<String, Map<String, Col>> target = targetSchema();
        for (String t : sourceTables()) {
            Map<String, Col> tc = target.get(t);
            long ns = count(src, t);
            rep.sourceRows.put(t, ns);
            if (tc == null) { if (ns > 0) rep.mismatches.put(t, "目标库没有该表"); continue; }
            long nd = count(dst, t);
            rep.targetRows.put(t, nd);
            if (ns != nd) { rep.mismatches.put(t, "行数不一致：源 " + ns + "，目标 " + nd); continue; }
            List<String> cols = new ArrayList<>();
            for (String c : sourceColumns(t)) if (tc.containsKey(c)) cols.add(c);
            List<String> pk = sourcePk(t);
            Digest a = digest(src, t, cols, tc, pk, false);
            Digest b = digest(dst, t, cols, tc, pk, true);
            if (a.sum != b.sum || a.rows != b.rows) {
                String where = "内容摘要不一致";
                if (!pk.isEmpty()) {
                    List<String> diff = new ArrayList<>();
                    for (Map.Entry<String, Long> e : a.byPk.entrySet()) {
                        Long o = b.byPk.get(e.getKey());
                        if (o == null || !o.equals(e.getValue())) { if (diff.size() < 10) diff.add(e.getKey()); }
                    }
                    where += "，不一致的主键（最多 10 个）：" + diff;
                }
                rep.mismatches.put(t, where);
            }
        }
        rep.millis = System.currentTimeMillis() - t0;
        return rep;
    }

    private static class Digest {
        long sum, rows;
        final Map<String, Long> byPk = new LinkedHashMap<>();
    }

    private Digest digest(Connection c, String t, List<String> cols, Map<String, Col> tc, List<String> pk, boolean isTarget) throws SQLException {
        Digest d = new Digest();
        boolean keepPk = !pk.isEmpty();
        try (Statement st = c.createStatement()) {
            if (isTarget) st.setFetchSize(Integer.MIN_VALUE);
            try (ResultSet r = st.executeQuery("select " + join(cols) + " from " + q(t))) {
                while (r.next()) {
                    StringBuilder sb = new StringBuilder();
                    StringBuilder key = keepPk ? new StringBuilder() : null;
                    for (int i = 0; i < cols.size(); i++) {
                        Col col = tc.get(cols.get(i));
                        String raw = r.getString(i + 1);
                        if (!isTarget && raw == null) {            // 源端的 NULL 要按导入时同样的规则换算再比
                            Object cv = convert(null, col, "", null);
                            raw = cv == null ? null : cv.toString();
                        }
                        String v = canonical(raw, col);
                        sb.append(v.length()).append(':').append(v).append('|');
                        if (keepPk && pk.contains(cols.get(i))) key.append(v).append(',');
                    }
                    long h = hash(sb.toString());
                    d.sum += h;
                    d.rows++;
                    if (keepPk && d.byPk.size() < 200_000) d.byPk.put(key.toString(), h);
                }
            }
        }
        return d;
    }

    /** 两边读出来的文本先规范化再比：时间去掉小数和 T、数字去掉多余 0、布尔统一、JSON 按键排序后压缩。 */
    static String canonical(String v, Col c) {
        if (v == null) return "\u0000NULL";
        String type = c.type();
        switch (type) {
            case "date": {
                if (v.isBlank() || v.startsWith("0000-00-00")) return c.nullable() ? "\u0000NULL" : v;
                return v.length() >= 10 ? v.substring(0, 10) : v;
            }
            case "datetime", "timestamp": {
                String x = v.replace('T', ' ').trim();
                if (x.isEmpty() || x.startsWith("0000-00-00")) return c.nullable() ? "\u0000NULL" : x;
                int dot = x.indexOf('.');
                if (dot > 0) x = x.substring(0, dot);
                return x;
            }
            case "json": {
                if (v.isBlank()) return c.nullable() ? "\u0000NULL" : "null";
                try { return CANON.writeValueAsString(CANON.readValue(v, Object.class)); }
                catch (Exception e) { try { return CANON.writeValueAsString(v); } catch (Exception ex) { return v; } }   // 非法 JSON：导入时存成了 JSON 字符串
            }
            case "tinyint", "smallint", "mediumint", "int", "bigint", "bit", "decimal", "double", "float": {
                String x = v.trim();
                if (x.equalsIgnoreCase("true")) return "1";
                if (x.equalsIgnoreCase("false")) return "0";
                try { return new BigDecimal(x).stripTrailingZeros().toPlainString(); } catch (NumberFormatException e) { return x; }
            }
            default: return v;
        }
    }

    private static long hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            long h = 0;
            for (int i = 0; i < 8; i++) h = (h << 8) | (d[i] & 0xff);
            return h;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ 工具

    private static String pkText(List<String> cols, List<String> pk, Object[] row) {
        if (pk.isEmpty()) return "无主键";
        StringBuilder sb = new StringBuilder();
        for (String k : pk) { int i = cols.indexOf(k); if (i >= 0) sb.append(k).append('=').append(row[i]).append(' '); }
        return sb.toString().trim();
    }

    /** 失败原因只给类别，不带 MySQL 报错原文（原文可能含出错的取值）。 */
    private static String category(SQLException e) {
        int code = e.getErrorCode();
        return switch (code) {
            case 1062 -> "主键或唯一键重复";
            case 1264, 1292, 1366, 1411 -> "值与列类型不匹配（超范围/非法日期/非法字符）";
            case 1406 -> "值超过列长度";
            case 1048, 1364 -> "非空列没有值";
            case 3140, 3141 -> "JSON 不合法";
            default -> "写入失败（错误码 " + code + "）";
        };
    }

    static String q(String name) { return "`" + name.replace("`", "``") + "`"; }

    private static String join(List<String> cols) {
        StringBuilder sb = new StringBuilder();
        for (String c : cols) { if (sb.length() > 0) sb.append(','); sb.append(q(c)); }
        return sb.toString();
    }
}
