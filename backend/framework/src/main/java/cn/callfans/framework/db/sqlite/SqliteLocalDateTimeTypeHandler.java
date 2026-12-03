package cn.callfans.framework.db.sqlite;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * LocalDateTime ⇄ SQLite 文本时间。
 * sqlite-jdbc 默认把 LocalDateTime 存成 {@code 2026-03-07T08:09:10}（带 T），而 MySQL 导入的数据和 CURRENT_TIMESTAMP 都是
 * {@code 2026-03-07 08:09:10}（空格）。两者做字符串比较时，同一天内会错乱（空格 &lt; 'T'），所以统一成空格形式。
 */
public class SqliteLocalDateTimeTypeHandler extends BaseTypeHandler<LocalDateTime> {
    private static final DateTimeFormatter F = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, LocalDateTime p, JdbcType jdbcType) throws SQLException {
        ps.setString(i, p.format(F));   // 秒以下与 MySQL DATETIME（无小数位）一致，丢弃
    }

    @Override
    public LocalDateTime getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return parse(rs.getString(columnName));
    }

    @Override
    public LocalDateTime getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return parse(rs.getString(columnIndex));
    }

    @Override
    public LocalDateTime getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return parse(cs.getString(columnIndex));
    }

    private static LocalDateTime parse(String s) {
        return MysqlDateFormat.parse(s, MysqlCompatFunctions.zone());
    }
}
