package cn.callfans.framework.db.sqlite;

import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Lite 的 SQLite 数据源：每个新连接都应用统一的 PRAGMA 并注册 MySQL 兼容函数。
 * <ul>
 *   <li>WAL + synchronous=NORMAL：读写并发更好，崩溃后最多丢最后一次事务（可接受）；</li>
 *   <li>busy_timeout + IMMEDIATE 事务：SQLite 同一时刻只有一个写者，写事务在 BEGIN 时按 busy_timeout 排队，
 *       避免 DEFERRED 事务先读后写时升级锁失败直接抛 SQLITE_BUSY_SNAPSHOT；</li>
 *   <li>日期按文本存成 {@code yyyy-MM-dd HH:mm:ss}（与 MySQL 的 DATETIME 文本形式一致，字符串比较即时间比较）；
 *       sqlite-jdbc 默认把 Date 存成整数毫秒，会和 MySQL 导入的文本时间混在一起，必须改。</li>
 * </ul>
 */
public class LiteSqliteDataSource extends SQLiteDataSource {

    public LiteSqliteDataSource(String jdbcUrl) {
        super(defaultConfig());
        setUrl(jdbcUrl);
    }

    public static SQLiteConfig defaultConfig() {
        SQLiteConfig cfg = new SQLiteConfig();
        cfg.setJournalMode(SQLiteConfig.JournalMode.WAL);
        cfg.setSynchronous(SQLiteConfig.SynchronousMode.NORMAL);
        cfg.setBusyTimeout(30_000);
        // SQLite 默认 DEFERRED 事务：先读后写时若其它连接已提交，会立刻抛 SQLITE_BUSY_SNAPSHOT
        // （busy_timeout 不生效）。统一改为 BEGIN IMMEDIATE，让写事务在开始时按 busy_timeout 排队。
        cfg.setTransactionMode(SQLiteConfig.TransactionMode.IMMEDIATE);
        cfg.enforceForeignKeys(false);   // 现网表基本没有外键约束，保持一致
        cfg.setDateClass("TEXT");
        cfg.setDateStringFormat("yyyy-MM-dd HH:mm:ss");
        return cfg;
    }

    /** SQLiteDataSource 的无参 getConnection() 会转调本方法，所以只需覆盖这一个。 */
    @Override
    public org.sqlite.SQLiteConnection getConnection(String username, String password) throws SQLException {
        org.sqlite.SQLiteConnection c = super.getConnection(username, password);
        try {
            MysqlCompatFunctions.register(c);
        } catch (SQLException | RuntimeException e) {
            try { c.close(); } catch (SQLException ignored) { }
            throw e;
        }
        return c;
    }
}
