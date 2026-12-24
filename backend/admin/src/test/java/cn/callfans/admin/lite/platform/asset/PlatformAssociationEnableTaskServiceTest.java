package cn.callfans.admin.lite.platform.asset;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlatformAssociationEnableTaskServiceTest {
    private Connection conn;
    private JdbcTemplate jdbc;
    private PlatformAssetService asset;
    private PlatformAutoAssociateLogService auditLog;
    private final List<Runnable> queued = new ArrayList<>();
    private PlatformAssociationEnableTaskService service;

    @BeforeEach
    void setUp() throws Exception {
        conn = DriverManager.getConnection("jdbc:sqlite::memory:");
        String sql = new ClassPathResource("db/sqlite/V45__association_enable_task.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        try (Statement st = conn.createStatement()) {
            for (String chunk : sql.split("(?m)^-- @@\\s*$")) {
                String stmt = chunk.replaceAll("(?m)^\\s*--.*$", "").trim();
                if (!stmt.isEmpty()) st.execute(stmt);
            }
        }
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
        asset = mock(PlatformAssetService.class);
        auditLog = mock(PlatformAutoAssociateLogService.class);
        Executor executor = queued::add;
        service = new PlatformAssociationEnableTaskService(jdbc, new ObjectMapper(), asset, auditLog, executor);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (conn != null) conn.close();
    }

    private static Map<String, Object> body(String batchId, String deviceId, String proxyId) {
        Map<String, Object> device = new LinkedHashMap<>();
        device.put("deviceId", deviceId);
        device.put("deviceIp", "10.0.0.1");
        device.put("accountIds", List.of("a1"));
        device.put("accountNames", List.of("acc-name"));
        device.put("proxyId", proxyId);
        device.put("proxyText", "US 1.2.3.4");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("batchId", batchId);
        body.put("deviceEnables", List.of(device));
        return body;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> item(Map<String, Object> detail) {
        return ((List<Map<String, Object>>) detail.get("items")).get(0);
    }

    @Test
    void submitRunsAsyncTaskAndReportsSuccess() {
        when(asset.boundAccountIds("d1")).thenReturn(List.of());
        when(asset.proxyBinding("d1")).thenReturn(Map.of("proxyId", "old"));
        when(auditLog.save(any(), any())).thenReturn(1L);

        Map<String, Object> submit = service.submit(body("b1", "d1", "p1"));
        String taskId = String.valueOf(submit.get("taskId"));
        assertEquals("PENDING", submit.get("status"));
        assertEquals(1, queued.size(), "提交后应立即排队执行");

        queued.remove(0).run();

        Map<String, Object> detail = service.detail(taskId);
        assertEquals("SUCCESS", detail.get("status"));
        assertEquals("done", detail.get("stage"));
        assertEquals(100, detail.get("progressPercent"));
        assertEquals(3, detail.get("totalSteps"));
        assertEquals("SUCCESS", item(detail).get("status"));
        assertEquals("SUCCESS", item(detail).get("accountStatus"));
        assertEquals("SUCCESS", item(detail).get("proxyBindStatus"));
        verify(asset).bindAccounts("d1", List.of("a1"));
        verify(asset).bindProxy("p1", "d1", "10.0.0.1");
        verify(asset).setProxyEnabled("p1", true);
        verify(auditLog).save(any(), any());

        // 同一批次号幂等：返回已有任务，不再排队
        Map<String, Object> again = service.submit(body("b1", "d1", "p1"));
        assertEquals(taskId, String.valueOf(again.get("taskId")));
        assertEquals(0, queued.size());
    }

    @Test
    void rejectsConflictWhileAnotherTaskUsesSameDeviceOrProxy() {
        Map<String, Object> submit = service.submit(body("b1", "d1", "p1"));
        assertEquals("PENDING", submit.get("status"));

        PlatformAssetException e = assertThrows(PlatformAssetException.class,
                () -> service.submit(body("b2", "d1", "p2")));
        assertEquals(400410, e.getCode());
        assertTrue(e.getMessage().contains("d1"));
        assertTrue(service.list(null, 10).stream().anyMatch(t -> "b1".equals(t.get("batchId"))));
    }

    @Test
    void failureRollsBackAndWritesFailedAuditLog() {
        when(asset.boundAccountIds("d1")).thenReturn(List.of());
        when(asset.proxyBinding("d1")).thenReturn(Map.of());
        doThrow(new PlatformAssetException("代理绑定失败"))
                .when(asset).bindProxy(eq("p1"), eq("d1"), anyString());

        String taskId = String.valueOf(service.submit(body("b3", "d1", "p1")).get("taskId"));
        queued.remove(0).run();

        Map<String, Object> detail = service.detail(taskId);
        assertEquals("FAILED", detail.get("status"));
        assertEquals("proxyBind", detail.get("failStage"));
        assertEquals("SUCCESS", detail.get("rollbackStatus"));
        assertTrue(String.valueOf(detail.get("failReason")).contains("启用失败，已回滚操作"));
        assertTrue(String.valueOf(detail.get("failReason")).contains("代理绑定失败"));
        assertEquals("FAILED", item(detail).get("status"));
        verify(asset).unbindAccounts("d1", List.of("a1"));
        verify(auditLog).save(any(), any());
    }

    @Test
    void detailOfUnknownTaskReturns404Code() {
        PlatformAssetException e = assertThrows(PlatformAssetException.class, () -> service.detail("999"));
        assertEquals(400404, e.getCode());
    }

    @Test
    void recoverMarksInterruptedTaskUnknown() {
        when(asset.boundAccountIds("d1")).thenReturn(List.of());
        String taskId = String.valueOf(service.submit(body("b4", "d1", null)).get("taskId"));
        queued.clear();
        service.recoverInterruptedTasks();

        Map<String, Object> detail = service.detail(taskId);
        assertEquals("UNKNOWN", detail.get("status"));
        assertTrue(String.valueOf(detail.get("failReason")).contains("服务重启"));
    }
}
