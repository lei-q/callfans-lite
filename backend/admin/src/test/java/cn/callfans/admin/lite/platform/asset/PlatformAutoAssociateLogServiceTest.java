package cn.callfans.admin.lite.platform.asset;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PlatformAutoAssociateLogServiceTest {
    private Connection conn;
    private PlatformAutoAssociateLogService service;

    @BeforeEach
    void setUp() throws Exception {
        conn = DriverManager.getConnection("jdbc:sqlite::memory:");
        try (Statement st = conn.createStatement()) {
            st.execute("""
                    CREATE TABLE auto_associate_log (
                      id INTEGER PRIMARY KEY AUTOINCREMENT,
                      action VARCHAR(32) NOT NULL DEFAULT 'AUTO_ASSOCIATE',
                      batch_id VARCHAR(64) NOT NULL UNIQUE,
                      status VARCHAR(16) NOT NULL,
                      fail_stage VARCHAR(32),
                      fail_reason VARCHAR(1024),
                      device_count INTEGER NOT NULL DEFAULT 0,
                      bind_count INTEGER NOT NULL DEFAULT 0,
                      account_count INTEGER NOT NULL DEFAULT 0,
                      proxy_count INTEGER NOT NULL DEFAULT 0,
                      cost_ms INTEGER,
                      device_ips VARCHAR(2048) NOT NULL DEFAULT '',
                      detail_json TEXT,
                      log_json TEXT,
                      operator_name VARCHAR(64),
                      creator_id VARCHAR(64),
                      create_time TEXT NOT NULL DEFAULT (datetime('now','localtime')),
                      updator_id VARCHAR(64),
                      update_time TEXT NOT NULL DEFAULT (datetime('now','localtime')),
                      deleted INTEGER NOT NULL DEFAULT 0,
                      version INTEGER NOT NULL DEFAULT 0
                    )
                    """);
        }
        JdbcTemplate jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
        service = new PlatformAutoAssociateLogService(jdbc, new ObjectMapper());
    }

    @AfterEach
    void tearDown() throws Exception {
        if (conn != null) conn.close();
    }

    @Test
    void saveIsIdempotentAndComputesPartialStatus() {
        Map<String, Object> body = Map.of(
                "batchId", "AA-1",
                "action", "AUTO_ASSOCIATE",
                "deviceCount", 2,
                "accountCount", 1,
                "proxyCount", 1,
                "costMs", 35,
                "failReason", "第二台失败",
                "failStage", "apply",
                "details", List.of(
                        Map.of("deviceId", "1", "deviceIp", "10.0.0.1", "status", "SUCCESS"),
                        Map.of("deviceId", "2", "deviceIp", "10.0.0.2", "status", "FAILED")
                ),
                "logs", List.of(Map.of("time", "10:00:00.000", "level", "info", "text", "开始"))
        );
        Long id = service.save(body);
        assertNotNull(id);
        assertEquals(id, service.save(body), "同一 batchId 重复提交应返回原记录");

        Map<String, Object> page = service.page(Map.of("current", 1, "size", 20));
        assertEquals(1L, ((Number) page.get("total")).longValue());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> records = (List<Map<String, Object>>) page.get("records");
        Map<String, Object> row = records.get(0);
        assertEquals("PARTIAL", row.get("status"));
        assertEquals("AUTO_ASSOCIATE", row.get("action"));
        assertEquals("10.0.0.1,10.0.0.2", row.get("deviceIps"));
        assertEquals(2, row.get("deviceCount"));
        assertFalse(row.containsKey("details"));

        Map<String, Object> detail = service.detail(id);
        assertEquals(2, ((List<?>) detail.get("details")).size());
        assertEquals(1, ((List<?>) detail.get("logs")).size());
    }

    @Test
    void failedWithoutDetailsAndOfficialEnable() {
        Long failed = service.save(Map.of(
                "batchId", "AA-2",
                "failStage", "check",
                "failReason", "校验未通过",
                "details", List.of()
        ));
        assertEquals("FAILED", service.detail(failed).get("status"));

        Long enabled = service.save(Map.of(
                "batchId", "OE-1",
                "action", "OFFICIAL_ENABLE",
                "deviceCount", 1,
                "details", List.of(Map.of("deviceId", "1", "deviceIp", "10.0.0.9", "status", "SUCCESS"))
        ));
        Map<String, Object> vo = service.detail(enabled);
        assertEquals("OFFICIAL_ENABLE", vo.get("action"));
        assertEquals("SUCCESS", vo.get("status"));
        assertEquals(1L, ((Number) service.page(Map.of("action", "OFFICIAL_ENABLE")).get("total")).longValue());
        assertEquals(1L, ((Number) service.page(Map.of("keyword", "10.0.0.9")).get("total")).longValue());
        assertEquals(0L, ((Number) service.page(Map.of("status", "FAILED", "action", "OFFICIAL_ENABLE")).get("total")).longValue());
    }

    @Test
    void detailMissingThrowsBusinessError() {
        PlatformAssetException ex = assertThrows(PlatformAssetException.class, () -> service.detail(999));
        assertEquals("执行记录不存在", ex.getMessage());
    }
}
