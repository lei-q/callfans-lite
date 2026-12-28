package cn.callfans.admin.lite;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 企业租户 ID / 平台管理员角色识别、权限快照后台刷新。 */
class LiteEnterpriseAccessTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private JdbcTemplate jdbc;
    private LiteCloudTokens tokens;
    private HttpServer server;

    @BeforeEach
    void setUp() throws Exception {
        org.sqlite.SQLiteConnection conn = (org.sqlite.SQLiteConnection) DriverManager.getConnection("jdbc:sqlite::memory:");
        cn.callfans.framework.db.sqlite.MysqlCompatFunctions.register(conn);
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
        jdbc.execute("CREATE TABLE cloud_identity (id INTEGER PRIMARY KEY AUTOINCREMENT, sub TEXT UNIQUE, realm TEXT, username TEXT, display_name TEXT, "
                + "local_user_id BIGINT, created_at TEXT, last_login_at TEXT, menu_ids TEXT, perm_version TEXT, perm_at TEXT, roles TEXT, member_role TEXT, "
                + "tenant_id TEXT, platform_admin INTEGER, platform_roles TEXT)");
        tokens = mock(LiteCloudTokens.class);
        when(tokens.accessToken()).thenReturn("access-token");
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    @Test
    void metaCombinesTokenProfileAndAccessMeSources() throws Exception {
        JsonNode claims = JSON.readTree("{\"realm_access\":{\"roles\":[\"tenant-admin\"]},\"tenant_id\":\"from-claim\"}");
        JsonNode profile = JSON.readTree("{\"tenantId\":\"acme\",\"username\":\"admin@acme.com\"}");
        JsonNode accessMe = JSON.readTree("{\"roles\":[\"member\"],\"permissions\":[\"lite.menu.3046\",\"lite.menu.2031\",\"crm:customer:read\"],\"version\":\"v2\"}");

        LiteEnterpriseAccess.Meta meta = LiteEnterpriseAccess.metaFrom(claims, profile, accessMe);
        assertEquals("from-claim", meta.tenantId());
        assertEquals(Boolean.TRUE, meta.platformAdmin(), "tenant-admin 角色归一化后识别为管理员");
        assertTrue(meta.platformRoles().contains("tenant-admin"));

        LiteEnterpriseAccess.AccessSnapshot snap = LiteEnterpriseAccess.parseAccessMe(accessMe);
        assertEquals("[3046,2031]", snap.menuIdsJson());
        assertEquals("v2", snap.permVersion());
        assertTrue(snap.permissionListPresent());
    }

    @Test
    void roleRecognitionFallsBackOnlyWhenPlatformGivesNoRoleInfo() throws Exception {
        assertNull(LiteEnterpriseAccess.metaFrom(JSON.readTree("{\"sub\":\"x\"}")).platformAdmin(),
                "平台没返回角色信息 → 未知，回退本机 member_role");
        assertEquals(Boolean.FALSE, LiteEnterpriseAccess.metaFrom(JSON.readTree("{\"roles\":[\"member\"]}")).platformAdmin());
        assertEquals(Boolean.TRUE, LiteEnterpriseAccess.metaFrom(JSON.readTree("{\"resource_access\":{\"callfans-lite\":{\"roles\":[\"platform_admin\"]}}}")).platformAdmin());
        assertEquals(Boolean.TRUE, LiteEnterpriseAccess.metaFrom(JSON.readTree("{\"isTenantAdmin\":true}")).platformAdmin());
        assertEquals("org-1", LiteEnterpriseAccess.metaFrom(JSON.readTree("{\"tenant\":{\"id\":\"org-1\"}}")).tenantId());
    }

    @Test
    void platformRoleTakesPriorityAndFallsBackToLocalMemberRole() {
        LiteEnterpriseAccess access = new LiteEnterpriseAccess(jdbc, tokens, "http://127.0.0.1:1/api/v1");
        insertRow("b1", "business", "u1", "member", null, 1);
        insertRow("b2", "business", "u2", "admin", 0, 2);
        insertRow("b3", "business", "u3", "owner", null, 3);
        insertRow("c1", "consumer", "c1", "owner", 1, 4);

        assertFalse(access.isEnterpriseAdmin(1), "平台没识别到角色时回退 member_role=member");
        jdbc.update("UPDATE cloud_identity SET member_role = 'admin' WHERE sub = 'b1'");
        assertTrue(access.isEnterpriseAdmin(1), "回退 member_role=admin");
        assertFalse(access.isEnterpriseAdmin(2), "平台明确返回非管理员时优先于本机 member_role=admin");
        jdbc.update("UPDATE cloud_identity SET platform_admin = 1 WHERE sub = 'b2'");
        assertTrue(access.isEnterpriseAdmin(2), "平台角色是管理员");
        assertTrue(access.isEnterpriseAdmin(3), "回退 member_role=owner");
        assertFalse(access.isEnterpriseAdmin(4), "个人账号不算企业管理员");
    }

    @Test
    void refreshUpdatesSnapshotAndMetaFromAccessMe() throws Exception {
        insertRow("b1", "business", "admin@acme.com", "member", null, 1);
        jdbc.update("UPDATE cloud_identity SET menu_ids = '[]', perm_version = 'v1' WHERE sub = 'b1'");
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/access/me", ex -> respond(ex, 200,
                "{\"tenantId\":\"acme\",\"roles\":[\"tenant_admin\"],\"permissions\":[\"lite.menu.3046\"],\"version\":\"v9\"}"));
        server.createContext("/api/v1/me", ex -> respond(ex, 200, "{\"username\":\"admin@acme.com\"}"));
        server.start();
        LiteEnterpriseAccess access = new LiteEnterpriseAccess(jdbc, tokens, baseUrl());

        access.refreshNow(1);

        Map<String, Object> row = jdbc.queryForMap("SELECT menu_ids, perm_version, tenant_id, platform_admin, platform_roles FROM cloud_identity WHERE sub='b1'");
        assertEquals("[3046]", row.get("menu_ids"));
        assertEquals("v9", row.get("perm_version"));
        assertEquals("acme", row.get("tenant_id"));
        assertEquals(1, ((Number) row.get("platform_admin")).intValue());
        assertTrue(String.valueOf(row.get("platform_roles")).contains("tenant_admin"));
    }

    @Test
    void refreshFallsBackToMeForTenantAndKeepsOldSnapshotOnFailure() throws Exception {
        insertRow("b1", "business", "admin@acme.com", "member", null, 1);
        jdbc.update("UPDATE cloud_identity SET menu_ids = '[7]', perm_version = 'v1' WHERE sub = 'b1'");
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/access/me", ex -> respond(ex, 200, "{\"permissions\":[\"lite.menu.3046\"],\"version\":\"v2\"}"));
        server.createContext("/api/v1/me", ex -> respond(ex, 200, "{\"tenantId\":\"acme\",\"roles\":[\"tenant_admin\"]}"));
        server.start();
        LiteEnterpriseAccess access = new LiteEnterpriseAccess(jdbc, tokens, baseUrl());

        access.refreshNow(1);
        Map<String, Object> row = jdbc.queryForMap("SELECT menu_ids, perm_version, tenant_id, platform_admin FROM cloud_identity WHERE sub='b1'");
        assertEquals("[3046]", row.get("menu_ids"));
        assertEquals("acme", row.get("tenant_id"));
        assertEquals(1, ((Number) row.get("platform_admin")).intValue());

        // 平台挂了：沿用旧快照，不把菜单清空
        server.removeContext("/api/v1/access/me");
        server.createContext("/api/v1/access/me", ex -> respond(ex, 500, "{\"message\":\"boom\"}"));
        access.refreshNow(1);
        assertEquals("[3046]", jdbc.queryForObject("SELECT menu_ids FROM cloud_identity WHERE sub='b1'", String.class));
        assertEquals("v2", jdbc.queryForObject("SELECT perm_version FROM cloud_identity WHERE sub='b1'", String.class));
    }

    @Test
    void tenantIdRefreshesSynchronouslyWhenMissing() throws Exception {
        insertRow("b1", "business", "admin@acme.com", "owner", null, 1);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/access/me", ex -> respond(ex, 200, "{\"roles\":[\"member\"],\"permissions\":[]}"));
        server.createContext("/api/v1/me", ex -> respond(ex, 200, "{\"tenantId\":\"acme\"}"));
        server.start();
        LiteEnterpriseAccess access = new LiteEnterpriseAccess(jdbc, tokens, baseUrl());

        assertEquals("acme", access.tenantId(1));
        assertEquals("acme", jdbc.queryForObject("SELECT tenant_id FROM cloud_identity WHERE sub='b1'", String.class));
    }

    @Test
    void consumerCannotUseEnterpriseFeature() {
        insertRow("c1", "consumer", "me@x.com", "owner", null, 1);
        LiteEnterpriseAccess access = new LiteEnterpriseAccess(jdbc, tokens, "http://127.0.0.1:1/api/v1");
        LiteEnterpriseException e = assertThrows(LiteEnterpriseException.class, () -> access.tenantId(1));
        assertEquals(403, e.getStatus());
    }

    @Test
    void workspaceMeProvidesTenantIdAndRole() throws Exception {
        JsonNode workspace = JSON.readTree("{\"member\":{\"id\":\"u-1\",\"tenantId\":\"humility\",\"tenantName\":\"呼咪科技\",\"role\":\"tenant_admin\"}}");
        LiteEnterpriseAccess.Meta meta = LiteEnterpriseAccess.metaFrom(workspace);
        assertEquals("humility", meta.tenantId());
        assertEquals(Boolean.TRUE, meta.platformAdmin());
        assertTrue(meta.platformRoles().contains("tenant_admin"));
    }

    @Test
    void refreshFallsBackToWorkspaceMeForTenant() throws Exception {
        insertRow("b1", "business", "humiadmin", "admin", 1, 1);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/access/me", ex -> respond(ex, 200, "{\"roles\":[\"lite_platform\"],\"permissions\":[\"lite.menu.3046\"],\"version\":\"v3\"}"));
        server.createContext("/api/v1/me", ex -> respond(ex, 200, "{\"username\":\"humiadmin\",\"role\":{\"id\":\"tenant_admin\",\"name\":\"租户管理员\"}}"));
        server.createContext("/api/v1/workspace/me", ex -> respond(ex, 200, "{\"member\":{\"id\":\"u-1\",\"tenantId\":\"humility\",\"tenantName\":\"呼咪科技\",\"role\":\"tenant_admin\"}}"));
        server.start();
        LiteEnterpriseAccess access = new LiteEnterpriseAccess(jdbc, tokens, baseUrl());

        assertEquals("humility", access.tenantId(1));
        assertEquals("humility", jdbc.queryForObject("SELECT tenant_id FROM cloud_identity WHERE sub='b1'", String.class));
        assertEquals("[3046]", jdbc.queryForObject("SELECT menu_ids FROM cloud_identity WHERE sub='b1'", String.class));
    }

    @Test
    void accessMeParsingCanIgnoreLegacyRoleMenus() throws Exception {
        JsonNode accessMe = JSON.readTree("{\"permissions\":[\"lite.menu.3046\",\"lite.menu.2031\",\"social.menu.2930\",\"platform.menu.3012\"],\"version\":\"v116\"}");
        assertEquals("[3046,2031,2930,3012]", LiteEnterpriseAccess.parseAccessMe(accessMe).menuIdsJson());
        assertEquals("[2930,3012]", LiteEnterpriseAccess.parseAccessMe(accessMe, false).menuIdsJson());
    }

    @Test
    void memberRefreshDropsLegacyRoleMenusAndKeepsDirectPermissions() throws Exception {
        insertRow("b1", "business", "lijingao", "member", 0, 1);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/access/me", ex -> respond(ex, 200,
                "{\"tenantId\":\"humility\",\"roles\":[\"lite_social_menus\",\"lite_platform\",\"tenant_member\"],"
                        + "\"permissions\":[\"lite.menu.3046\",\"lite.menu.2031\",\"social.menu.2930\"],\"version\":\"v116\"}"));
        server.start();
        LiteEnterpriseAccess access = new LiteEnterpriseAccess(jdbc, tokens, baseUrl());

        access.refreshNow(1);

        assertEquals("[2930]", jdbc.queryForObject("SELECT menu_ids FROM cloud_identity WHERE sub='b1'", String.class),
                "普通企业成员不能把角色全量菜单当自己的菜单，只保留管理员分配的直绑权限");
        assertEquals(0, ((Number) jdbc.queryForObject("SELECT platform_admin FROM cloud_identity WHERE sub='b1'", Object.class)).intValue());
    }

    @Test
    void adminRefreshKeepsAllMenus() throws Exception {
        insertRow("b1", "business", "humiadmin", "admin", 1, 1);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/access/me", ex -> respond(ex, 200,
                "{\"tenantId\":\"humility\",\"roles\":[\"lite_social_menus\",\"tenant_admin\"],"
                        + "\"permissions\":[\"lite.menu.3046\",\"lite.menu.2031\",\"social.menu.2930\"],\"version\":\"v116\"}"));
        server.start();
        LiteEnterpriseAccess access = new LiteEnterpriseAccess(jdbc, tokens, baseUrl());

        access.refreshNow(1);

        assertEquals("[3046,2031,2930]", jdbc.queryForObject("SELECT menu_ids FROM cloud_identity WHERE sub='b1'", String.class));
    }

    private void insertRow(String sub, String realm, String username, String memberRole, Integer platformAdmin, long localUserId) {
        jdbc.update("INSERT INTO cloud_identity (sub, realm, username, display_name, local_user_id, member_role, platform_admin, last_login_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, datetime('now'))", sub, realm, username, username, localUserId, memberRole, platformAdmin);
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/api/v1";
    }

    private static void respond(HttpExchange ex, int status, String body) throws java.io.IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        ex.getResponseBody().write(bytes);
        ex.close();
    }
}
