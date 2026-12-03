package cn.callfans.framework.db.sqlite;

import org.sqlite.Function;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * 在 SQLite 连接上注册 backend 里用到的 MySQL 函数，让原有 SQL 不改也能跑。
 * <p>函数是「每个连接」注册的，所以必须在每个新连接上调用 {@link #register(Connection)}（见 {@link LiteSqliteDataSource}）。
 * <p>语义以 MySQL 为准，包括：任一参数为 NULL 则结果为 NULL（{@code concat / greatest / least / find_in_set / date_format}）。
 * 注意 {@code concat} 会覆盖 SQLite 3.44+ 自带的同名函数（自带的把 NULL 当空串，与 MySQL 不同）。
 */
public final class MysqlCompatFunctions {
    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter D = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private MysqlCompatFunctions() { }

    /** 业务时区：默认取 JVM 时区，可用系统属性 callfans.timezone 指定（如 Asia/Shanghai）。 */
    static ZoneId zone() {
        String z = System.getProperty("callfans.timezone");
        return z == null || z.isBlank() ? ZoneId.systemDefault() : ZoneId.of(z);
    }

    public static void register(Connection c) throws SQLException {
        int det = Function.FLAG_DETERMINISTIC;

        // 当前时间（非确定性，不能加 DETERMINISTIC）
        Function now = new Function() {
            @Override protected void xFunc() throws SQLException { result(LocalDateTime.now(zone()).format(DT)); }
        };
        Function.create(c, "now", now, -1, 0);
        Function.create(c, "sysdate", now, -1, 0);
        Function.create(c, "curdate", new Function() {
            @Override protected void xFunc() throws SQLException { result(LocalDate.now(zone()).format(D)); }
        }, 0, 0);

        Function.create(c, "date_format", new Function() {
            @Override protected void xFunc() throws SQLException {
                if (args() != 2 || value_type(0) == 5 || value_type(1) == 5) { result(); return; }   // 5 = NULL
                LocalDateTime dt = MysqlDateFormat.parse(value_text(0), zone());
                if (dt == null) { result(); return; }
                result(MysqlDateFormat.format(dt, value_text(1)));
            }
        }, 2, det);

        Function.create(c, "find_in_set", new Function() {
            @Override protected void xFunc() throws SQLException {
                if (args() != 2 || value_type(0) == 5 || value_type(1) == 5) { result(); return; }
                String needle = value_text(0), list = value_text(1);
                if (list.isEmpty()) { result(0); return; }
                String[] items = list.split(",", -1);
                for (int i = 0; i < items.length; i++) if (items[i].equals(needle)) { result(i + 1); return; }
                result(0);
            }
        }, 2, det);

        Function.create(c, "greatest", extreme(true), -1, det);
        Function.create(c, "least", extreme(false), -1, det);

        Function.create(c, "concat", new Function() {
            @Override protected void xFunc() throws SQLException {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < args(); i++) {
                    if (value_type(i) == 5) { result(); return; }
                    sb.append(value_text(i));
                }
                result(sb.toString());
            }
        }, -1, det);
    }

    private static Function extreme(boolean max) {
        return new Function() {
            @Override protected void xFunc() throws SQLException {
                if (args() == 0) { result(); return; }
                boolean allNumeric = true;
                for (int i = 0; i < args(); i++) {
                    int t = value_type(i);
                    if (t == 5) { result(); return; }                       // 任一为 NULL → NULL（MySQL 语义）
                    if (t != 1 && t != 2) allNumeric = false;               // 1=INTEGER 2=FLOAT
                }
                if (allNumeric) {
                    double best = value_double(0); int bi = 0;
                    for (int i = 1; i < args(); i++) { double v = value_double(i); if (max ? v > best : v < best) { best = v; bi = i; } }
                    if (value_type(bi) == 1) result(value_long(bi)); else result(best);
                } else {
                    String best = value_text(0);
                    for (int i = 1; i < args(); i++) { String v = value_text(i); if (max ? v.compareTo(best) > 0 : v.compareTo(best) < 0) best = v; }
                    result(best);
                }
            }
        };
    }
}
