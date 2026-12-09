package cn.callfans.framework.migration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.sqlite.SQLiteConfig;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 数据库迁移命令行（SQLite → MySQL）。
 * <pre>
 * java -Dloader.main=cn.callfans.framework.migration.MigrationCli -cp callfans-lite.jar \
 *      org.springframework.boot.loader.launch.PropertiesLauncher \
 *      precheck|migrate|verify  --source ~/.callfans/db/app.sqlite \
 *      --mysql-host 127.0.0.1 --mysql-port 3306 --mysql-db callfans-standard --mysql-user root [--truncate] [--report out.json]
 * </pre>
 * 密码不走命令行参数（会进 shell 历史和进程列表）：从环境变量 {@code MIGRATION_MYSQL_PASSWORD} 读，没有就当空密码。
 * 源库以只读方式打开；报告里只有表名、行数、主键和原因类别，没有行内容；报告文件权限 0600。
 * 退出码：0 通过，1 有阻塞项/失败行/不一致，2 参数或连接错误。
 */
public final class MigrationCli {
    private MigrationCli() { }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) { usage(); System.exit(2); }
        String cmd = args[0];
        Map<String, String> a = new LinkedHashMap<>();
        boolean truncate = false;
        for (int i = 1; i < args.length; i++) {
            if (args[i].equals("--truncate")) truncate = true;
            else if (args[i].startsWith("--") && i + 1 < args.length) a.put(args[i].substring(2), args[++i]);
            else { usage(); System.exit(2); }
        }
        String source = a.get("source");
        if (source == null || a.get("mysql-host") == null || a.get("mysql-db") == null) { usage(); System.exit(2); }
        String url = "jdbc:mysql://" + a.get("mysql-host") + ":" + a.getOrDefault("mysql-port", "3306") + "/" + a.get("mysql-db")
                + "?useUnicode=true&characterEncoding=utf8&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true"
                + "&zeroDateTimeBehavior=convertToNull&serverTimezone=" + a.getOrDefault("time-zone", "Asia/Shanghai");
        String pwd = System.getenv().getOrDefault("MIGRATION_MYSQL_PASSWORD", "");
        SQLiteConfig cfg = new SQLiteConfig();
        cfg.setReadOnly(true);
        try (Connection s = DriverManager.getConnection("jdbc:sqlite:" + source, cfg.toProperties());
             Connection d = DriverManager.getConnection(url, a.getOrDefault("mysql-user", "root"), pwd)) {
            DbMigrationEngine e = new DbMigrationEngine(s, d, m -> System.out.println("  " + m));
            DbMigrationEngine.Report r = switch (cmd) {
                case "precheck" -> e.preCheck();
                case "migrate" -> e.migrate(truncate);
                case "verify" -> e.verify();
                default -> { usage(); System.exit(2); yield null; }
            };
            print(cmd, r);
            if (a.get("report") != null) writeReport(Path.of(a.get("report")), cmd, r);
            System.exit(r.ok() ? 0 : 1);
        } catch (java.sql.SQLException ex) {
            // 不打印 SQL 原文和取值，只给错误码与状态
            System.err.println("数据库错误：SQLState=" + ex.getSQLState() + " code=" + ex.getErrorCode());
            System.exit(2);
        }
    }

    private static void print(String cmd, DbMigrationEngine.Report r) {
        var base = r.sourceRows.isEmpty() ? r.migratedRows : r.sourceRows;
        long rows = base.values().stream().mapToLong(Long::longValue).sum();
        System.out.println("== " + cmd + "：" + base.size() + " 张表，共 " + rows + " 行，用时 " + r.millis + " ms");
        if (!r.migratedRows.isEmpty()) System.out.println("   已导入 " + r.migratedRows.values().stream().mapToLong(Long::longValue).sum() + " 行");
        r.errors.forEach(x -> System.out.println("  [阻塞] " + x));
        r.failedRows.stream().limit(30).forEach(x -> System.out.println("  [失败行] " + x));
        if (r.failedRows.size() > 30) System.out.println("  … 失败行共 " + r.failedRows.size() + " 条（完整见报告）");
        r.mismatches.forEach((k, v) -> System.out.println("  [不一致] " + k + "：" + v));
        r.warnings.stream().limit(25).forEach(x -> System.out.println("  [提示] " + x));
        System.out.println(r.ok() ? "结果：通过" : "结果：未通过");
    }

    private static void writeReport(Path p, String cmd, DbMigrationEngine.Report r) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("command", cmd); m.put("ok", r.ok()); m.put("millis", r.millis);
        m.put("errors", r.errors); m.put("warnings", r.warnings); m.put("failedRows", r.failedRows);
        m.put("mismatches", r.mismatches); m.put("sourceRows", r.sourceRows); m.put("targetRows", r.targetRows); m.put("migratedRows", r.migratedRows);
        if (!Files.exists(p)) {
            try { Files.createFile(p, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))); }
            catch (UnsupportedOperationException ignored) { Files.createFile(p); }
        }
        Files.write(p, new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValueAsBytes(m));
    }

    private static void usage() {
        System.err.println("用法：<precheck|migrate|verify> --source <app.sqlite> --mysql-host H [--mysql-port 3306] --mysql-db D [--mysql-user root] [--truncate] [--report out.json]\n密码用环境变量 MIGRATION_MYSQL_PASSWORD");
    }
}
