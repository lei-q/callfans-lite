package cn.callfans.admin.lite;

import cn.callfans.commons.local.ISysUserService;
import cn.callfans.framework.db.sqlite.MysqlCompatFunctions;
import cn.callfans.framework.local.LocalMenuService;
import cn.callfans.framework.web.service.TokenService;
import cn.callfans.framework.web.service.UserDetailsServiceImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.sql.DriverManager;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/**
 * 平台账号可以自由切换：本机数据挂在 user_id=1 名下，换账号只改 cloud_identity 那一行，
 * 菜单权限整行换成新账号的——不能把上一个账号的菜单带过去。
 */
class LiteCloudIdentitySwitchTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private JdbcTemplate jdbc;
    private LiteCloudAuthController controller;

    @BeforeEach
    void setUp() throws Exception {
        org.sqlite.SQLiteConnection conn = (org.sqlite.SQLiteConnection) DriverManager.getConnection("jdbc:sqlite::memory:");
        MysqlCompatFunctions.register(conn);
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
        jdbc.execute("CREATE TABLE cloud_identity (id INTEGER PRIMARY KEY AUTOINCREMENT, sub TEXT NOT NULL UNIQUE, "
                + "realm TEXT NOT NULL DEFAULT 'consumer', username TEXT NOT NULL, display_name TEXT, local_user_id BIGINT NOT NULL, "
                + "created_at TEXT, last_login_at TEXT, menu_ids TEXT, perm_version TEXT, perm_at TEXT, roles TEXT)");
        jdbc.execute("CREATE TABLE sys_user (user_id INTEGER PRIMARY KEY, dept_id INTEGER, user_name TEXT, nick_name TEXT, "
                + "user_type TEXT, password TEXT, status TEXT, del_flag TEXT, create_by TEXT, create_time TEXT)");
        jdbc.execute("CREATE TABLE sys_user_role (user_id INTEGER, role_id INTEGER)");
        controller = new LiteCloudAuthController(jdbc, mock(PasswordEncoder.class), mock(ISysUserService.class),
                mock(UserDetailsServiceImpl.class), mock(TokenService.class), mock(LocalMenuService.class), mock(LiteMenuAccess.class));
    }

    private static JsonNode claims(String sub, String username) throws Exception {
        return JSON.readTree("{\"sub\":\"" + sub + "\",\"preferred_username\":\"" + username + "\"}");
    }

    @Test
    void switchReplacesBindingAndMenuSnapshot() throws Exception {
        controller.writeIdentity("consumer", claims("sub-a", "a@x.com"), null,
                new LiteCloudAuthController.Perms("[1,2]", null, "[\"callfans-lite\"]"));
        long userId = controller.writeIdentity("business", claims("sub-b", "b@corp.com"), null,
                new LiteCloudAuthController.Perms("[7]", "v9", null));

        assertEquals(1L, userId);   // 还是同一个本机用户，设备/任务数据不跟着账号走
        Map<String, Object> row = jdbc.queryForMap("SELECT sub, realm, username, menu_ids, perm_version, roles, local_user_id FROM cloud_identity");
        assertEquals("sub-b", row.get("sub"));
        assertEquals("business", row.get("realm"));
        assertEquals("b@corp.com", row.get("username"));
        assertEquals("[7]", row.get("menu_ids"));      // 换成新账号的菜单，旧的不残留
        assertEquals("v9", row.get("perm_version"));
        assertNull(row.get("roles"));
        assertEquals(1, row.get("local_user_id"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM cloud_identity", Integer.class));
    }

    @Test
    void sameAccountWithoutFreshPermissionsKeepsSnapshot() throws Exception {
        controller.writeIdentity("business", claims("sub-b", "b@corp.com"), null,
                new LiteCloudAuthController.Perms("[7]", "v9", null));
        controller.writeIdentity("business", claims("sub-b", "b@corp.com"), null, null);   // 这次没读到权限 → 沿用

        Map<String, Object> row = jdbc.queryForMap("SELECT menu_ids, perm_version, perm_at FROM cloud_identity");
        assertEquals("[7]", row.get("menu_ids"));
        assertEquals("v9", row.get("perm_version"));
        assertNotNull(row.get("perm_at"));
    }

    @Test
    void switchingBackToConsumerRecomputesFromRoles() throws Exception {
        controller.writeIdentity("business", claims("sub-b", "b@corp.com"), null,
                new LiteCloudAuthController.Perms("[7]", "v9", null));
        controller.writeIdentity("consumer", claims("sub-a", "a@x.com"), null,
                new LiteCloudAuthController.Perms("[]", null, "[\"callfans-lite\"]"));

        Map<String, Object> row = jdbc.queryForMap("SELECT realm, menu_ids, perm_version, roles FROM cloud_identity");
        assertEquals("consumer", row.get("realm"));
        assertEquals("[]", row.get("menu_ids"));
        assertNull(row.get("perm_version"));
        assertEquals("[\"callfans-lite\"]", row.get("roles"));
    }
}
