package cn.callfans.framework.migration;

import cn.callfans.framework.migration.DbMigrationEngine.Col;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 迁移引擎里不依赖数据库的转换与规范化规则（真库联调见 docs/MIGRATION-PLAN.md §12）。 */
class DbMigrationEngineTest {
    private static Col col(String type, boolean nullable, boolean hasDefault, String def) {
        return new Col("c", type, nullable, false, hasDefault, def);
    }

    @Test
    void nullIntoNotNullUsesDefaultThenZeroThenEmptyAndCounts() {
        Map<String, Long> n = new LinkedHashMap<>();
        assertEquals("100", DbMigrationEngine.convert(null, col("bigint", false, true, "100"), "t.a", n));
        assertEquals(0, DbMigrationEngine.convert(null, col("int", false, false, null), "t.b", n));
        assertEquals("", DbMigrationEngine.convert(null, col("varchar", false, false, null), "t.c", n));
        assertNull(DbMigrationEngine.convert(null, col("varchar", true, false, null), "t.d", n), "可空列保持 NULL");
        assertNull(DbMigrationEngine.convert(null, col("datetime", false, false, null), "t.e", n), "时间列不编造值，留给 MySQL 报错");
        assertEquals(3, n.size());
    }

    @Test
    void currentTimestampDefaultIsNotUsedAsLiteral() {
        Map<String, Long> n = new LinkedHashMap<>();
        assertNull(DbMigrationEngine.convert(null, col("datetime", false, true, "CURRENT_TIMESTAMP"), "t.x", n));
        assertTrue(n.isEmpty());
    }

    @Test
    void invalidJsonIsKeptAsJsonStringWithoutLosingContent() throws Exception {
        Map<String, Long> n = new LinkedHashMap<>();
        Object v = DbMigrationEngine.convert("[10:32:01] 失败 \"x\"", col("json", true, false, null), "t.j", n);
        assertEquals("\"[10:32:01] 失败 \\\"x\\\"\"", v);
        assertEquals(1, n.size());
        assertEquals("{\"a\":1}", DbMigrationEngine.convert("{\"a\":1}", col("json", true, false, null), "t.j", n), "合法 JSON 原样");
        assertNull(DbMigrationEngine.convert("  ", col("json", true, false, null), "t.j", n), "空白按 NULL");
    }

    @Test
    void temporalBlankAndZeroDatesBecomeNullWhenNullable() {
        assertNull(DbMigrationEngine.convert("", col("datetime", true, false, null), "t", null));
        assertNull(DbMigrationEngine.convert("0000-00-00 00:00:00", col("datetime", true, false, null), "t", null));
        assertEquals("2026-12-08 10:00:00", DbMigrationEngine.convert("2026-12-08T10:00:00", col("datetime", true, false, null), "t", null));
    }

    @Test
    void canonicalMakesEquivalentRepresentationsEqual() {
        assertEquals(DbMigrationEngine.canonical("2026-12-08 10:00:00", col("datetime", true, false, null)),
                DbMigrationEngine.canonical("2026-12-08 10:00:00.000", col("datetime", true, false, null)));
        assertEquals(DbMigrationEngine.canonical("1.50", col("decimal", true, false, null)),
                DbMigrationEngine.canonical("1.5", col("decimal", true, false, null)));
        assertEquals(DbMigrationEngine.canonical("true", col("bit", true, false, null)),
                DbMigrationEngine.canonical("1", col("bit", true, false, null)));
        assertEquals(DbMigrationEngine.canonical("{\"b\":1,\"a\":2}", col("json", true, false, null)),
                DbMigrationEngine.canonical("{\"a\": 2, \"b\": 1}", col("json", true, false, null)), "JSON 按键排序后比较");
        // 源端非法 JSON 在导入时存成了 JSON 字符串，校验口径要一致
        assertEquals(DbMigrationEngine.canonical("not json", col("json", true, false, null)),
                DbMigrationEngine.canonical("\"not json\"", col("json", true, false, null)));
    }

    @Test
    void canonicalStillDistinguishesRealDifferences() {
        assertNotEquals(DbMigrationEngine.canonical("a", col("varchar", true, false, null)), DbMigrationEngine.canonical("a ", col("varchar", true, false, null)));
        assertNotEquals(DbMigrationEngine.canonical("2026-12-08 10:00:00", col("datetime", true, false, null)),
                DbMigrationEngine.canonical("2026-12-08 10:00:01", col("datetime", true, false, null)));
        assertNotEquals(DbMigrationEngine.canonical(null, col("varchar", true, false, null)), DbMigrationEngine.canonical("", col("varchar", true, false, null)), "NULL 与空串不同");
    }
}
