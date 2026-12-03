package cn.callfans.framework.db.sqlite;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.sql.*;

import static org.junit.jupiter.api.Assertions.*;

class MysqlCompatFunctionsTest {
    static Connection c;

    @BeforeAll
    static void open() throws Exception {
        System.setProperty("callfans.timezone", "Asia/Shanghai");
        c = new LiteSqliteDataSource("jdbc:sqlite::memory:").getConnection();
    }

    static String q(String sql) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet r = s.executeQuery("select " + sql)) { r.next(); return r.getString(1); }
    }

    @Test void dateFormatCommon() throws Exception {
        assertEquals("260307", q("date_format('2026-03-07 08:09:10','%y%m%d')"));
        assertEquals("2026-03-07 08:09:10", q("date_format('2026-03-07 08:09:10','%Y-%m-%d %H:%i:%s')"));
        assertEquals("2026-03-07 20:09:10", q("date_format('2026-03-07T20:09:10','%Y-%m-%d %H:%i:%s')"));
        assertEquals("2026-03-07 00:00:00", q("date_format('2026-03-07','%Y-%m-%d %H:%i:%s')"));
        assertEquals("08:09:10", q("date_format('2026-03-07 08:09:10.123','%T')"));
        assertEquals("03/07 08:09 AM", q("date_format('2026-03-07 08:09:10','%m/%d %h:%i %p')"));
        assertEquals("Sat Mar 066%", q("date_format('2026-03-07 08:09:10','%a %b %j%%')"));
    }

    @Test void dateFormatNullAndBadInput() throws Exception {
        assertNull(q("date_format(null,'%Y')"));
        assertNull(q("date_format('2026-03-07',null)"));
        assertNull(q("date_format('not a date','%Y')"));
        assertNull(q("date_format('','%Y')"));
    }

    @Test void nowAndSysdateUseBusinessTimeZoneAndMysqlTextFormat() throws Exception {
        String n = q("now()"), s = q("sysdate()");
        assertTrue(n.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"), n);
        assertTrue(s.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}"), s);
        assertEquals(n.substring(0, 10), q("curdate()"));
        // 与 SQLite 自带的 datetime('now') 差 8 小时（自带的是 UTC）：确认我们用的是业务时区
        assertNotEquals(q("datetime('now')").substring(11, 13), n.substring(11, 13));
    }

    @Test void findInSet() throws Exception {
        assertEquals("2", q("find_in_set('b','a,b,c')"));
        assertEquals("0", q("find_in_set('d','a,b,c')"));
        assertEquals("0", q("find_in_set('a','')"));
        assertEquals("1", q("find_in_set('0','0,100')"));
        assertNull(q("find_in_set(null,'a')"));
        assertNull(q("find_in_set('a',null)"));
        // sys_dept.ancestors 的真实用法：ancestors 形如 '0,100,101'
        assertEquals("2", q("find_in_set(100,'0,100,101')"));
    }

    @Test void greatestLeast() throws Exception {
        assertEquals("5", q("greatest(3,5,4)"));
        assertEquals("3", q("least(3,5,4)"));
        assertEquals("0", q("greatest(0 - 2, 0)"));
        assertEquals("2.5", q("greatest(1, 2.5)"));
        assertEquals("b", q("greatest('a','b')"));
        assertNull(q("greatest(1,null)"));
        assertNull(q("least(null,1)"));
    }

    @Test void concatFollowsMysqlNullSemantics() throws Exception {
        assertEquals("%abc%", q("concat('%','abc','%')"));
        assertNull(q("concat('%',null,'%')"));       // SQLite 自带 concat 会返回 '%%'，会让 LIKE 匹配全部
        assertEquals("a1", q("concat('a',1)"));
        assertEquals("%%", q("'%' || '' || '%'"));  // 对照：|| 不受影响
    }

    @Test void likeWithNullParamMatchesNothing() throws Exception {
        try (Statement s = c.createStatement()) {
            s.execute("create table t(name text)");
            s.execute("insert into t values ('x'),('y')");
        }
        try (PreparedStatement ps = c.prepareStatement("select count(*) from t where name like concat('%', ?, '%')")) {
            ps.setNull(1, Types.VARCHAR);
            try (ResultSet r = ps.executeQuery()) { r.next(); assertEquals(0, r.getInt(1)); }
        }
    }

    @Test void dateBindingIsTextNotEpoch() throws Exception {
        try (Statement s = c.createStatement()) { s.execute("create table d(ts datetime)"); }
        try (PreparedStatement ps = c.prepareStatement("insert into d values (?)")) {
            ps.setTimestamp(1, Timestamp.valueOf("2026-03-07 08:09:10"));
            ps.executeUpdate();
        }
        assertEquals("2026-03-07 08:09:10", q("(select ts from d)"));
        assertEquals("text", q("typeof((select ts from d))"));
    }

    @Test void localDateTimeDefaultBindingUsesTSeparator_soWeNeedOurHandler() throws Exception {
        // 记录 sqlite-jdbc 的默认行为：带 T，与 MySQL 风格的文本时间做字符串比较会在同一天内出错
        try (Statement s = c.createStatement()) { s.execute("create table l(ts datetime)"); }
        try (PreparedStatement ps = c.prepareStatement("insert into l values (?)")) {
            ps.setObject(1, java.time.LocalDateTime.of(2026, 3, 7, 8, 9, 10));
            ps.executeUpdate();
        }
        assertEquals("2026-03-07T08:09:10", q("(select ts from l)"));
    }

    @Test void localDateTimeHandlerStoresMysqlStyleAndComparesCorrectly() throws Exception {
        var h = new SqliteLocalDateTimeTypeHandler();
        try (Statement s = c.createStatement()) { s.execute("create table h(ts datetime)"); s.execute("insert into h values ('2026-03-07 09:00:00')"); }
        // 参数 08:00（带 T 会被判为「比库里的 09:00 更晚」；用空格形式才正确）
        try (PreparedStatement ps = c.prepareStatement("select count(*) from h where ts > ?")) {
            h.setParameter(ps, 1, java.time.LocalDateTime.of(2026, 3, 7, 8, 0, 0), null);
            try (ResultSet r = ps.executeQuery()) { r.next(); assertEquals(1, r.getInt(1)); }
        }
        try (PreparedStatement ps = c.prepareStatement("insert into h values (?)")) {
            h.setParameter(ps, 1, java.time.LocalDateTime.of(2026, 3, 8, 1, 2, 3), null);
            ps.executeUpdate();
        }
        try (Statement st = c.createStatement(); ResultSet r = st.executeQuery("select ts from h order by ts desc limit 1")) {
            r.next();
            assertEquals("2026-03-08 01:02:03", r.getString(1));
            assertEquals(java.time.LocalDateTime.of(2026, 3, 8, 1, 2, 3), h.getResult(r, 1));
        }
    }
}
