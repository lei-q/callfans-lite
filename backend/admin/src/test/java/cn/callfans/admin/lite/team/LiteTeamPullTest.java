package cn.callfans.admin.lite.team;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.sql.DriverManager;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 成员「把主机资源拉到本机」：主机侧可拉取列表 / 导出，成员侧复制行 + 绑定本机用户 + 去重。
 */
class LiteTeamPullTest {
    private JdbcTemplate jdbc;
    private LiteTeamService service;
    private LiteTeamPullService pull;

    @BeforeEach
    void setUp() throws Exception {
        org.sqlite.SQLiteConnection conn = (org.sqlite.SQLiteConnection) DriverManager.getConnection("jdbc:sqlite::memory:");
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
        // 团队 / 主机导出用表
        jdbc.execute("CREATE TABLE lite_team (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, owner_user_id BIGINT, permission TEXT, status TEXT, created_at BIGINT)");
        jdbc.execute("CREATE TABLE lite_team_invite (id INTEGER PRIMARY KEY AUTOINCREMENT, team_id BIGINT, code_hash TEXT, permission TEXT, expires_at BIGINT, used_at BIGINT, used_by BIGINT, created_by BIGINT, created_at BIGINT)");
        jdbc.execute("CREATE TABLE lite_team_member (id INTEGER PRIMARY KEY AUTOINCREMENT, team_id BIGINT, name TEXT, username TEXT, realm TEXT, permission TEXT, token_hash TEXT UNIQUE, status TEXT, client_ip TEXT, joined_at BIGINT, last_seen_at BIGINT)");
        jdbc.execute("CREATE TABLE social_account (id INTEGER PRIMARY KEY AUTOINCREMENT, nick_name TEXT, app_account TEXT, app_id BIGINT, app_name TEXT, login_status TEXT, login_time TEXT, device_id TEXT, device_ip TEXT, device_idx TEXT, device_aliases TEXT, device_port TEXT, arm_id TEXT, node_id TEXT, proxy_ip TEXT, job_id TEXT, failed_reason TEXT, remark TEXT, creator_id TEXT, updator_id TEXT, deleted INTEGER DEFAULT 0, update_time TEXT NOT NULL)");
        jdbc.execute("CREATE TABLE social_mobile_network (id INTEGER PRIMARY KEY AUTOINCREMENT, ip TEXT, area TEXT, network_status TEXT, proxy_ip TEXT, proxy_port TEXT, remark TEXT, creator_id TEXT, updator_id TEXT, deleted INTEGER DEFAULT 0)");
        jdbc.execute("CREATE TABLE mobile_device (id INTEGER PRIMARY KEY AUTOINCREMENT, device_name TEXT, device_ip TEXT, device_port TEXT, device_category TEXT, brand TEXT, model TEXT, remark TEXT, arm_id BIGINT, node_id BIGINT, deleted INTEGER DEFAULT 0)");
        jdbc.execute("CREATE TABLE mobile_arm_server (id INTEGER PRIMARY KEY AUTOINCREMENT, arm_name TEXT, address TEXT, deleted INTEGER DEFAULT 0)");
        jdbc.execute("CREATE TABLE mobile_arm_node (id INTEGER PRIMARY KEY AUTOINCREMENT, node_address TEXT, arm_id BIGINT, deleted INTEGER DEFAULT 0)");
        // 成员本机用表
        jdbc.execute("CREATE TABLE sys_user (user_id INTEGER PRIMARY KEY, user_name TEXT, nick_name TEXT)");
        jdbc.execute("INSERT INTO sys_user (user_id, user_name, nick_name) VALUES (7, 'li', '李四'), (1, 'admin', '管理员')");
        jdbc.execute("CREATE TABLE social_user_account (id INTEGER PRIMARY KEY AUTOINCREMENT, user_id BIGINT, user_name TEXT, nick_name TEXT, account_id BIGINT, account_name TEXT, app_id TEXT, version INTEGER DEFAULT 0, create_time TEXT, update_time TEXT, creator_id TEXT, updator_id TEXT, deleted INTEGER DEFAULT 0, dept_id BIGINT)");
        jdbc.execute("CREATE TABLE social_user_network (id INTEGER PRIMARY KEY AUTOINCREMENT, user_id BIGINT, user_name TEXT, nick_name TEXT, network_id BIGINT, version INTEGER DEFAULT 0, create_time TEXT, update_time TEXT, creator_id TEXT, updator_id TEXT, deleted INTEGER DEFAULT 0, dept_id BIGINT)");
        jdbc.execute("CREATE TABLE mobile_device_org (id INTEGER PRIMARY KEY AUTOINCREMENT, user_id TEXT, device_id BIGINT, create_time TEXT, is_has_all INTEGER DEFAULT 0, creator_id TEXT, updator_id TEXT, update_time TEXT, version INTEGER DEFAULT 0, dept_id BIGINT DEFAULT 0)");
        jdbc.execute("CREATE TABLE lite_team_pulled (id INTEGER PRIMARY KEY AUTOINCREMENT, host_url TEXT NOT NULL, type TEXT NOT NULL, host_id BIGINT NOT NULL, local_id BIGINT NOT NULL, pulled_at BIGINT NOT NULL)");
        jdbc.execute("CREATE UNIQUE INDEX lite_team_pulled__uniq ON lite_team_pulled (host_url, type, host_id)");

        LiteTeamServer server = mock(LiteTeamServer.class);
        when(server.urls()).thenReturn(List.of("https://127.0.0.1:13202"));
        when(server.fingerprint()).thenReturn("a".repeat(64));
        service = new LiteTeamService(jdbc, server);
        pull = new LiteTeamPullService(jdbc, mock(LiteTeamHostService.class));
    }

    // ───────────────────────── 主机侧：列表 / 导出 ─────────────────────────

    @Test
    void hostListAndExportRows() {
        jdbc.update("INSERT INTO social_account (id, nick_name, app_account, app_id, app_name, login_status, device_ip, remark, deleted, update_time) VALUES (11, '运营号A', 'user_a', 100, 'TikTok', 'LOGGED_IN', '172.25.14.1', '重点', 0, '2026-12-17 10:00:00')");
        jdbc.update("INSERT INTO social_account (id, nick_name, app_account, app_id, app_name, login_status, device_ip, remark, deleted, update_time) VALUES (12, '已删号', 'gone', 100, 'TikTok', 'NOT_LOGIN', '-', '', 1, '2026-12-17 10:00:00')");
        jdbc.update("INSERT INTO social_mobile_network (id, ip, area, network_status, proxy_ip, proxy_port, remark, deleted) VALUES (21, '1.2.3.4', 'US', 'LEISURE', '5.6.7.8', '8080', '美国代理', 0)");
        jdbc.update("INSERT INTO mobile_arm_server (id, arm_name, address, deleted) VALUES (100, '主机服务器', '10.0.0.5', 0)");
        jdbc.update("INSERT INTO mobile_arm_node (id, node_address, arm_id, deleted) VALUES (200, '172.25.10.5', 100, 0)");
        jdbc.update("INSERT INTO mobile_device (id, device_name, device_ip, device_port, device_category, brand, model, remark, arm_id, node_id, deleted) VALUES (31, 'con_1', '172.25.14.1', '5555', 'samsung', 'Samsung', 'S21', '测试机', 100, 200, 0)");

        Map<String, Object> acc = service.listExportable("account", "", 1, 20);
        assertEquals(1L, ((Number) acc.get("total")).longValue(), "已删除账号不出现在列表");
        @SuppressWarnings("unchecked") List<Map<String, Object>> accRows = (List<Map<String, Object>>) acc.get("rows");
        assertEquals("运营号A", accRows.get(0).get("name"));
        assertTrue(String.valueOf(accRows.get(0).get("detail")).contains("TikTok"));
        assertTrue(String.valueOf(accRows.get(0).get("detail")).contains("172.25.14.1"));
        assertEquals(1, ((Number) service.listExportable("account", "运营", 1, 20).get("total")).longValue());
        assertEquals(0, ((Number) service.listExportable("account", "不存在", 1, 20).get("total")).longValue());

        Map<String, Object> proxy = service.listExportable("proxy", "", 1, 20);
        @SuppressWarnings("unchecked") List<Map<String, Object>> proxyRows = (List<Map<String, Object>>) proxy.get("rows");
        assertEquals("1.2.3.4", proxyRows.get(0).get("name"));
        assertTrue(String.valueOf(proxyRows.get(0).get("detail")).contains("5.6.7.8:8080"));

        Map<String, Object> dev = service.listExportable("device", "con_1", 1, 20);
        @SuppressWarnings("unchecked") List<Map<String, Object>> devRows = (List<Map<String, Object>>) dev.get("rows");
        assertEquals(1, devRows.size());
        assertEquals("con_1", devRows.get(0).get("name"));

        // 导出：账号只导出存在且未删除的
        Map<String, Object> exp = service.exportRows("account", List.of(11L, 12L, 999L));
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) exp.get("rows");
        assertEquals(1, rows.size());
        assertEquals(11L, ((Number) LiteTeamService.firstValue(rows.get(0), "id")).longValue());

        // 导出设备：带出引用的 ARM 服务器与节点
        Map<String, Object> expDev = service.exportRows("device", List.of(31L));
        assertEquals(1, ((List<?>) expDev.get("rows")).size());
        assertEquals(1, ((List<?>) expDev.get("armServers")).size());
        assertEquals(1, ((List<?>) expDev.get("armNodes")).size());

        assertThrows(IllegalArgumentException.class, () -> service.listExportable("user", "", 1, 20));
        assertThrows(IllegalArgumentException.class, () -> service.exportRows("account", List.of()));
        assertThrows(IllegalArgumentException.class, () -> service.exportRows("bogus", List.of(1L)));
    }

    // ───────────────────────── 成员侧：复制到本机 ─────────────────────────

    @Test
    void pullAccountCopiesRowBindsLocalUserAndIsIdempotent() {
        Map<String, Object> hostRow = new LinkedHashMap<>();
        hostRow.put("id", 11); hostRow.put("nick_name", "运营号A"); hostRow.put("app_account", "user_a");
        hostRow.put("app_id", 1866687481668411393L); hostRow.put("app_name", "TikTok");
        hostRow.put("login_status", "LOGGED_IN"); hostRow.put("login_time", "2026-12-17 10:00:00");
        hostRow.put("device_id", "31"); hostRow.put("device_ip", "172.25.14.1"); hostRow.put("device_idx", "3");
        hostRow.put("device_aliases", "con_1"); hostRow.put("device_port", "5555"); hostRow.put("arm_id", "100");
        hostRow.put("node_id", "200"); hostRow.put("proxy_ip", "5.6.7.8"); hostRow.put("job_id", "job-1");
        hostRow.put("failed_reason", "x"); hostRow.put("remark", "重点"); hostRow.put("creator_id", "1");
        hostRow.put("updator_id", "1"); hostRow.put("deleted", 0); hostRow.put("update_time", "2026-12-17 10:00:00");

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("rows", List.of(hostRow));
        Map<String, Object> r1 = pull.copy(7L, "account", "https://192.168.1.5:13202", payload);
        assertEquals(1, r1.get("pulled"));
        assertEquals(0, r1.get("skipped"));

        Map<String, Object> copied = jdbc.queryForMap("SELECT * FROM social_account WHERE id <> 11");
        long localId = ((Number) copied.get("id")).longValue();
        assertNotEquals(11L, localId, "本机新生成 id，不冲突主机 id");
        assertEquals("运营号A", copied.get("nick_name"));
        assertEquals("7", String.valueOf(copied.get("creator_id")), "归属当前本机用户");
        assertEquals("-", copied.get("device_id"), "清掉主机的设备绑定");
        assertEquals("-", copied.get("device_ip"));
        assertEquals("NOT_LOGIN", copied.get("login_status"));
        assertNull(copied.get("login_time"));
        assertNull(copied.get("node_id"));
        assertEquals("重点", copied.get("remark"));

        Map<String, Object> bind = jdbc.queryForMap("SELECT * FROM social_user_account WHERE account_id = ?", localId);
        assertEquals(7L, ((Number) bind.get("user_id")).longValue());
        assertEquals("li", bind.get("user_name"));
        assertEquals("运营号A", bind.get("account_name"));
        assertEquals("1866687481668411393", bind.get("app_id"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM lite_team_pulled WHERE host_url = ? AND type = 'account' AND host_id = 11", Integer.class, "https://192.168.1.5:13202"));

        // 再拉一次：已在本机，跳过不重复插入
        Map<String, Object> r2 = pull.copy(7L, "account", "https://192.168.1.5:13202", payload);
        assertEquals(0, r2.get("pulled"));
        assertEquals(1, r2.get("skipped"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM social_account", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM social_user_account", Integer.class));
    }

    @Test
    void pullProxyCopiesRowAndBindsLocalUser() {
        Map<String, Object> hostRow = new LinkedHashMap<>();
        hostRow.put("id", 21); hostRow.put("ip", "1.2.3.4"); hostRow.put("area", "US");
        hostRow.put("network_status", "LEISURE"); hostRow.put("proxy_ip", "5.6.7.8"); hostRow.put("proxy_port", "8080");
        hostRow.put("remark", "美国代理"); hostRow.put("creator_id", "1"); hostRow.put("updator_id", "1"); hostRow.put("deleted", 0);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("rows", List.of(hostRow));
        Map<String, Object> r = pull.copy(7L, "proxy", "https://192.168.1.5:13202", payload);
        assertEquals(1, r.get("pulled"));
        long localId = jdbc.queryForObject("SELECT id FROM social_mobile_network", Long.class);
        Map<String, Object> copied = jdbc.queryForMap("SELECT * FROM social_mobile_network WHERE id = ?", localId);
        assertEquals("1.2.3.4", copied.get("ip"));
        assertEquals("7", String.valueOf(copied.get("creator_id")));
        Map<String, Object> bind = jdbc.queryForMap("SELECT * FROM social_user_network WHERE network_id = ?", localId);
        assertEquals(7L, ((Number) bind.get("user_id")).longValue());
        assertEquals("li", bind.get("user_name"));
    }

    @Test
    void pullDeviceRemapsArmReferencesAndBindsLocalUser() {
        // 本机已有一个同地址但 id 不同的服务器 → 复用它；同 id 的服务器地址不同（冲突，不误用）
        jdbc.update("INSERT INTO mobile_arm_server (id, arm_name, address, deleted) VALUES (100, '别的服务器', '10.9.9.9', 0)");
        jdbc.update("INSERT INTO mobile_arm_server (id, arm_name, address, deleted) VALUES (50, '同地址服务器', '10.0.0.5', 0)");

        Map<String, Object> server = new LinkedHashMap<>();
        server.put("id", 100); server.put("arm_name", "主机服务器"); server.put("address", "10.0.0.5"); server.put("deleted", 0);
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("id", 200); node.put("node_address", "172.25.10.5"); node.put("arm_id", 100); node.put("deleted", 0);
        Map<String, Object> device = new LinkedHashMap<>();
        device.put("id", 31); device.put("device_name", "con_1"); device.put("device_ip", "172.25.14.1");
        device.put("device_port", "5555"); device.put("device_category", "samsung"); device.put("brand", "Samsung");
        device.put("model", "S21"); device.put("remark", "测试机"); device.put("arm_id", 100); device.put("node_id", 200);
        device.put("creator_id", "1"); device.put("updator_id", "1"); device.put("deleted", 0);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("rows", List.of(device));
        payload.put("armServers", List.of(server));
        payload.put("armNodes", List.of(node));

        Map<String, Object> r = pull.copy(7L, "device", "https://192.168.1.5:13202", payload);
        assertEquals(1, r.get("pulled"));
        long localId = jdbc.queryForObject("SELECT id FROM mobile_device WHERE id <> 31", Long.class);
        Map<String, Object> copied = jdbc.queryForMap("SELECT * FROM mobile_device WHERE id = ?", localId);
        assertEquals("con_1", copied.get("device_name"));
        assertEquals("172.25.14.1", copied.get("device_ip"));
        assertEquals(50L, ((Number) copied.get("arm_id")).longValue(), "arm_id 换成同地址的本机服务器");
        long localNodeId = ((Number) copied.get("node_id")).longValue();
        assertNotEquals(200L, localNodeId, "本机没有该节点 → 复制一份新节点");
        Map<String, Object> copiedNode = jdbc.queryForMap("SELECT * FROM mobile_arm_node WHERE id = ?", localNodeId);
        assertEquals("172.25.10.5", copiedNode.get("node_address"));
        assertEquals(50L, ((Number) copiedNode.get("arm_id")).longValue(), "复制节点的 arm_id 也指向映射后的服务器");

        Map<String, Object> bind = jdbc.queryForMap("SELECT * FROM mobile_device_org WHERE device_id = ?", localId);
        assertEquals("7", bind.get("user_id"));
        assertEquals(0, ((Number) bind.get("is_has_all")).intValue());
    }

    @Test
    void invalidTypeRejected() {
        assertThrows(IllegalArgumentException.class, () -> pull.copy(7L, "user", "https://h", Map.of("rows", List.of())));
        assertThrows(IllegalArgumentException.class, () -> LiteTeamPullService.normalizeType(null));
    }
}
