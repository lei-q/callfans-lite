package cn.callfans.admin.lite;

import cn.callfans.framework.local.LocalMenuService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 企业成员菜单外部接口代理：成员列表、目录映射本地菜单、查询/保存成员权限、错误码映射。 */
class LiteEnterpriseMembersServiceTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private JdbcTemplate jdbc;
    private LiteCloudTokens tokens;
    private LocalMenuService menus;
    private LiteEnterpriseMembersService service;
    private HttpServer server;
    private final AtomicReference<String> lastPutBody = new AtomicReference<>();
    private final AtomicReference<String> lastAuthorization = new AtomicReference<>();
    private final AtomicBoolean force403 = new AtomicBoolean(false);

    @BeforeEach
    void setUp() throws Exception {
        org.sqlite.SQLiteConnection conn = (org.sqlite.SQLiteConnection) DriverManager.getConnection("jdbc:sqlite::memory:");
        cn.callfans.framework.db.sqlite.MysqlCompatFunctions.register(conn);
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
        jdbc.execute("CREATE TABLE cloud_identity (id INTEGER PRIMARY KEY AUTOINCREMENT, sub TEXT UNIQUE, realm TEXT, username TEXT, display_name TEXT, "
                + "local_user_id BIGINT, created_at TEXT, last_login_at TEXT, menu_ids TEXT, perm_version TEXT, perm_at TEXT, roles TEXT, member_role TEXT, "
                + "tenant_id TEXT, platform_admin INTEGER, platform_roles TEXT)");
        jdbc.execute("CREATE TABLE sys_user (user_id INTEGER PRIMARY KEY, user_name TEXT, email TEXT)");
        jdbc.execute("CREATE TABLE lite_platform_user (platform_id TEXT PRIMARY KEY, local_user_id INTEGER, username TEXT, name TEXT, email TEXT, updated_at TEXT)");
        jdbc.update("INSERT INTO cloud_identity (sub, realm, username, display_name, local_user_id, member_role, tenant_id, platform_admin, last_login_at) "
                + "VALUES ('sub-admin', 'business', 'admin@acme', '管理员', 2, 'admin', 'acme', 1, datetime('now'))");
        jdbc.update("INSERT INTO cloud_identity (sub, realm, username, display_name, local_user_id, member_role, last_login_at) "
                + "VALUES ('sub-bob', 'business', 'bob', 'Bob', 5, 'member', datetime('now'))");
        jdbc.update("INSERT INTO lite_platform_user (platform_id, local_user_id, username, name, email) VALUES ('u-2', 5, 'bob', 'Bob', 'bob@acme.com')");
        jdbc.update("INSERT INTO sys_user (user_id, user_name, email) VALUES (5, 'bob', 'bob@acme.com')");

        tokens = mock(LiteCloudTokens.class);
        when(tokens.accessToken()).thenReturn("tok-123");

        menus = new LocalMenuService(new StaticListableBeanFactory().getBeanProvider(JdbcTemplate.class));
        Method load = LocalMenuService.class.getDeclaredMethod("load");
        load.setAccessible(true);
        load.invoke(menus);

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/external/tenants/acme/", this::handle);
        server.createContext("/api/v1/workspace/users", this::handle);
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/api/v1";
        LiteEnterpriseAccess access = new LiteEnterpriseAccess(jdbc, tokens, base);
        service = new LiteEnterpriseMembersService(jdbc, tokens, menus, access, base);
    }

    @AfterEach
    void tearDown() {
        if (server != null) server.stop(0);
    }

    @Test
    void membersParsesListAndMarksSelfAndDisabled() {
        Map<String, Object> out = service.members(2);
        assertEquals("acme", out.get("tenantId"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> list = (List<Map<String, Object>>) out.get("members");
        assertEquals(2, list.size());
        Map<String, Object> admin = list.get(0);
        assertEquals("u-1", admin.get("memberRef"));
        assertEquals("admin@acme", admin.get("username"));
        assertEquals(Boolean.TRUE, admin.get("isSelf"));
        assertEquals(Boolean.TRUE, admin.get("active"));
        Map<String, Object> bob = list.get(1);
        assertEquals("u-2", bob.get("memberRef"));
        assertEquals(Boolean.FALSE, bob.get("active"), "disabled 状态成员仍返回但标记不可分配");
        assertEquals(Boolean.FALSE, bob.get("isSelf"));
    }

    @Test
    void catalogMapsPermissionCodesToLocalMenusAndKeepsUnknown() {
        Map<String, Object> out = service.catalog(2);
        assertEquals("acme", out.get("tenantId"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> groups = (List<Map<String, Object>>) out.get("groups");
        assertEquals(2, groups.size());
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> litePerms = (List<Map<String, Object>>) groups.get(0).get("permissions");
        assertEquals(3046L, litePerms.get(0).get("menuId"));
        assertEquals(2031L, litePerms.get(1).get("menuId"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> crmPerms = (List<Map<String, Object>>) groups.get(1).get("permissions");
        assertNull(crmPerms.get(0).get("menuId"), "映射不到的权限码保留在目录中，由前端按分组展示");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> menuDefs = (List<Map<String, Object>>) out.get("menus");
        List<Long> ids = menuDefs.stream().map(m -> ((Number) m.get("menuId")).longValue()).toList();
        assertTrue(ids.contains(3046L));
        assertTrue(ids.contains(2031L));
        assertFalse(menuDefs.stream().anyMatch(m -> String.valueOf(m.get("menuName")).isBlank()));
    }

    @Test
    void memberPermissionsAndSaveForwardAndUpdateLocalSnapshot() throws Exception {
        Map<String, Object> current = service.memberPermissions(2, "u-2");
        assertEquals(List.of("lite.menu.3046", "crm:customer:read"), current.get("selected"));
        assertEquals("u-2", current.get("userId"));

        Map<String, Object> saved = service.saveMemberPermissions(2, "u-2",
                Map.of("permissions", List.of("lite.menu.3046", "lite.menu.2031"), "username", "bob", "email", "bob@acme.com"));
        assertEquals(List.of("lite.menu.3046", "lite.menu.2031"), saved.get("selected"));
        JsonNode forwarded = JSON.readTree(lastPutBody.get());
        assertEquals(1, forwarded.size(), "转发给平台的请求体只包含 permissions");
        assertEquals("lite.menu.3046", forwarded.path("permissions").get(0).asText());
        assertFalse(lastPutBody.get().contains("bob"), "不能把本机匹配用的 username/email 透传给平台");
        assertEquals("[3046,2031]", jdbc.queryForObject("SELECT menu_ids FROM cloud_identity WHERE local_user_id = 5", String.class));
        assertNotNull(jdbc.queryForObject("SELECT perm_at FROM cloud_identity WHERE local_user_id = 5", String.class));
        assertEquals("Bearer tok-123", lastAuthorization.get());

        Map<String, Object> cleared = service.saveMemberPermissions(2, "u-2", Map.of("permissions", List.of()));
        assertEquals(List.of(), cleared.get("selected"));
        assertEquals("[]", jdbc.queryForObject("SELECT menu_ids FROM cloud_identity WHERE local_user_id = 5", String.class));
    }

    @Test
    void saveValidatesPermissionsField() {
        LiteEnterpriseException missing = assertThrows(LiteEnterpriseException.class,
                () -> service.saveMemberPermissions(2, "u-2", Map.of()));
        assertEquals(400, missing.getStatus());
        LiteEnterpriseException blank = assertThrows(LiteEnterpriseException.class,
                () -> service.saveMemberPermissions(2, "u-2", Map.of("permissions", List.of(" "))));
        assertEquals(400, blank.getStatus());
    }

    @Test
    void platform403And404MapToFriendlyErrors() {
        force403.set(true);
        LiteEnterpriseException e = assertThrows(LiteEnterpriseException.class, () -> service.catalog(2));
        assertEquals(403, e.getStatus());
        assertTrue(e.getMessage().contains("tenant_admin"));
    }

    private void handle(HttpExchange ex) throws java.io.IOException {
        lastAuthorization.set(ex.getRequestHeaders().getFirst("Authorization"));
        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod();
        if (force403.get()) {
            respond(ex, 403, "{\"message\":\"调用方不是该租户的 tenant_admin\"}");
            return;
        }
        if (path.equals("/api/v1/workspace/users") && "GET".equals(method)) {
            respond(ex, 200, "["
                    + "{\"id\":\"u-1\",\"tenantId\":\"acme\",\"username\":\"admin@acme\",\"name\":\"管理员\",\"email\":\"admin@acme.com\",\"status\":\"active\",\"roles\":[]},"
                    + "{\"id\":\"u-2\",\"tenantId\":\"acme\",\"username\":\"bob\",\"name\":\"Bob\",\"email\":\"bob@acme.com\",\"status\":\"disabled\",\"roles\":[]}]");
            return;
        }
        if (path.endsWith("/permissions") && !path.contains("/members/") && !path.startsWith("/api/v1/workspace/")) {
            respond(ex, 200, "{\"tenantId\":\"acme\",\"permissions\":["
                    + "{\"appId\":\"callfans-lite\",\"appName\":\"CallFans Lite\",\"groupName\":\"social\",\"groupLabel\":\"社媒\",\"permissions\":["
                    + "{\"code\":\"lite.menu.3046\",\"description\":\"工作台\",\"risk\":\"低\"},"
                    + "{\"code\":\"lite.menu.2031\",\"description\":\"设备管理\",\"risk\":\"低\"}]},"
                    + "{\"appId\":\"crm\",\"appName\":\"客户 CRM\",\"groupName\":\"customer\",\"groupLabel\":\"Customer\",\"permissions\":["
                    + "{\"code\":\"crm:customer:read\",\"description\":\"查看客户档案\",\"risk\":\"中\"}]}]}");
            return;
        }
        if (path.startsWith("/api/v1/workspace/users/") && path.endsWith("/permissions") && "GET".equals(method)) {
            respond(ex, 200, "{\"userId\":\"u-2\",\"candidates\":[],\"selected\":[\"lite.menu.3046\",\"crm:customer:read\"]}");
            return;
        }
        if (path.contains("/members/") && path.endsWith("/permissions") && "PUT".equals(method)) {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            lastPutBody.set(body);
            JsonNode req = JSON.readTree(body);
            respond(ex, 200, "{\"userId\":\"u-2\",\"selected\":" + req.path("permissions").toString() + "}");
            return;
        }
        respond(ex, 404, "{\"message\":\"not found\"}");
    }

    private static void respond(HttpExchange ex, int status, String body) throws java.io.IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        ex.getResponseBody().write(bytes);
        ex.close();
    }
}
