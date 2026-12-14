package cn.callfans.admin.lite.ai;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 数据中心只读问数：SQL 校验（白名单 / 只读 / 单条）与执行（敏感列过滤、行数上限）。
 */
class DataQueryServiceTest {
    private DataQueryService service;

    @BeforeEach
    void setUp(@TempDir Path dir) throws Exception {
        SQLiteDataSource ds = new SQLiteDataSource();
        ds.setUrl("jdbc:sqlite:" + dir.resolve("q.sqlite"));
        try (Connection c = ds.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE TABLE mobile_device (id INTEGER, device_ip TEXT, device_status TEXT, password TEXT)");
            s.execute("INSERT INTO mobile_device VALUES (1,'1.2.3.4','ON','SECRET-PW')");
        }
        service = new DataQueryService(ds);
    }

    @Test
    void onlyWhitelistedReadOnlySelect() {
        assertThrows(IllegalArgumentException.class, () -> service.query("DELETE FROM mobile_device"));
        assertThrows(IllegalArgumentException.class, () -> service.query("DROP TABLE mobile_device"));
        assertThrows(IllegalArgumentException.class, () -> service.query("select 1 from sqlite_master"));
        assertThrows(IllegalArgumentException.class, () -> service.query("select 1 from mobile_device; delete from mobile_device"));
        assertThrows(IllegalArgumentException.class, () -> service.query("select * from mobile_device -- 注释"));
        assertThrows(IllegalArgumentException.class, () -> service.query("pragma table_info(mobile_device)"));
        assertThrows(IllegalArgumentException.class, () -> service.query("select 1"));
        assertThrows(IllegalArgumentException.class, () -> service.query(" "));
    }

    @Test
    void queryFiltersSensitiveColumnsAndReturnsRows() {
        DataQueryService.Result r = service.query("SELECT id, device_ip, password FROM mobile_device");
        assertEquals(List.of("id", "device_ip"), r.columns(), "password 列必须被过滤");
        assertEquals(1, r.rows().size());
        assertEquals("1.2.3.4", r.rows().get(0).get(1));
        assertFalse(r.truncated());
    }

    @Test
    void trailingSemicolonIsStripped() {
        assertEquals("SELECT id FROM mobile_device", DataQueryService.validate("SELECT id FROM mobile_device;  "));
        DataQueryService.Result r = service.query("SELECT id FROM mobile_device;");
        assertEquals(1, r.rows().size());
    }

    @Test
    void schemaOnlyExposesWhitelistedTables() {
        var schema = service.schema();
        assertTrue(schema.containsKey("mobile_device"));
        assertTrue(schema.get("mobile_device").contains("device_ip"));
        assertFalse(schema.get("mobile_device").contains("password"), "schema 里不出现敏感列");
        assertFalse(schema.containsKey("sqlite_master"));
    }
}
