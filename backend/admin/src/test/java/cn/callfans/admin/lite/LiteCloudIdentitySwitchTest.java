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
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 平台账号 → 本机用户（企业版 P0：一台机器多个用户）。
 * <ul>
 *   <li>第一个绑定本机的账号接管 user_id=1（主机用户，看全量）；</li>
 *   <li>其他企业账号按用户名/邮箱匹配本机已有用户，匹配不到就新建成员；</li>
 *   <li>同一个平台账号重复登录始终回到同一个本机用户；</li>
 *   <li>个人账号一台机器只有一个，换账号改绑 user_id=1。</li>
 * </ul>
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
                + "created_at TEXT, last_login_at TEXT, menu_ids TEXT, perm_version TEXT, perm_at TEXT, roles TEXT, member_role TEXT, "
                + "tenant_id TEXT, platform_admin INTEGER, platform_roles TEXT)");
        jdbc.execute("CREATE TABLE sys_user (user_id INTEGER PRIMARY KEY, dept_id INTEGER, user_name TEXT NOT NULL, nick_name TEXT NOT NULL, "
                + "user_type TEXT, email TEXT DEFAULT '', phonenumber TEXT DEFAULT '', password TEXT, status TEXT, del_flag TEXT, "
                + "create_by TEXT, create_time TEXT, update_time TEXT)");
        jdbc.execute("CREATE TABLE sys_user_role (user_id INTEGER, role_id INTEGER)");
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenReturn("x");
        controller = new LiteCloudAuthController(jdbc, encoder, mock(ISysUserService.class),
                mock(UserDetailsServiceImpl.class), mock(TokenService.class), mock(LocalMenuService.class), mock(LiteMenuAccess.class), mock(LiteRoleRegistry.class), mock(LiteCloudTokens.class));
    }

    private static JsonNode claims(String sub, String username) throws Exception {
        return JSON.readTree("{\"sub\":\"" + sub + "\",\"preferred_username\":\"" + username + "\"}");
    }

    private static LiteCloudAuthController.Perms perms(String ids) {
        return new LiteCloudAuthController.Perms(ids, "v1", null);
    }

    @Test
    void firstAccountBecomesHostUser() throws Exception {
        long userId = controller.writeIdentity("consumer", claims("sub-a", "a@x.com"), null, perms("[1]"));
        assertEquals(1L, userId);
        Map<String, Object> row = jdbc.queryForMap("SELECT local_user_id, member_role FROM cloud_identity");
        assertEquals(1L, ((Number) row.get("local_user_id")).longValue());
        assertEquals("owner", row.get("member_role"));
        assertEquals("a@x.com", jdbc.queryForObject("SELECT user_name FROM sys_user WHERE user_id=1", String.class));
    }

    @Test
    void firstEnterpriseAccountBecomesEnterpriseAdmin() throws Exception {
        controller.writeIdentity("consumer", claims("sub-a", "a@x.com"), null, perms("[1]"));

        long biz = controller.writeIdentity("business", claims("sub-b", "humiadmin"), null, perms("[7]"));

        assertNotEquals(1L, biz, "主机用户仍是 user_id=1，企业管理员是另一个本机用户");
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM cloud_identity", Integer.class));
        Map<String, Object> bizRow = jdbc.queryForMap("SELECT local_user_id, member_role, realm FROM cloud_identity WHERE sub='sub-b'");
        assertEquals(biz, ((Number) bizRow.get("local_user_id")).longValue());
        assertEquals("admin", bizRow.get("member_role"), "本机还没有企业管理员时，第一个企业账号接管管理员");
        assertEquals(1L, jdbc.queryForObject("SELECT local_user_id FROM cloud_identity WHERE sub='sub-a'", Long.class), "主机用户那行不受影响");
    }

    @Test
    void laterEnterpriseAccountsAreMembers() throws Exception {
        controller.writeIdentity("consumer", claims("sub-a", "a@x.com"), null, perms("[1]"));
        controller.writeIdentity("business", claims("sub-admin", "humiadmin"), null, perms("[7]"));

        long member = controller.writeIdentity("business", claims("sub-b", "newcomer"), null, perms("[8]"));

        assertNotEquals(1L, member);
        assertEquals("member", jdbc.queryForObject("SELECT member_role FROM cloud_identity WHERE sub='sub-b'", String.class),
                "已经有企业管理员后，新登录的企业账号默认是成员，只能看分配给自己的数据");
    }

    @Test
    void enterpriseAccountMatchesExistingLocalUserByName() throws Exception {
        controller.writeIdentity("consumer", claims("sub-a", "a@x.com"), null, perms("[1]"));
        jdbc.update("INSERT INTO sys_user (user_id, dept_id, user_name, nick_name, status, del_flag) VALUES (124, 100, 'zhanghong', '张红', '0', '0')");

        long userId = controller.writeIdentity("business", claims("sub-hong", "ZhangHong"), null, perms("[7]"));

        assertEquals(124L, userId, "按用户名（忽略大小写）匹配到导入的本机用户，直接复用它的分配关系");
        assertEquals("member", jdbc.queryForObject("SELECT member_role FROM cloud_identity WHERE sub='sub-hong'", String.class),
                "匹配到的既有用户是普通成员，不会因为先登录就变成管理员");
    }

    @Test
    void sameAccountKeepsItsUserOnRelogin() throws Exception {
        controller.writeIdentity("consumer", claims("sub-a", "a@x.com"), null, perms("[1]"));
        long first = controller.writeIdentity("business", claims("sub-b", "zhanghong"), null, perms("[7]"));
        long again = controller.writeIdentity("business", claims("sub-b", "zhanghong"), null, perms("[8,9]"));

        assertEquals(first, again);
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM cloud_identity", Integer.class));
        assertEquals("[8,9]", jdbc.queryForObject("SELECT menu_ids FROM cloud_identity WHERE sub='sub-b'", String.class));
    }

    @Test
    void consumerSwitchRebindsHostUserOnly() throws Exception {
        controller.writeIdentity("consumer", claims("sub-a", "a@x.com"), null, perms("[1]"));
        controller.writeIdentity("business", claims("sub-b", "zhanghong"), null, perms("[7]"));

        long userId = controller.writeIdentity("consumer", claims("sub-a2", "b@x.com"), null, perms("[2]"));

        assertEquals(1L, userId);
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM cloud_identity WHERE realm='consumer'", Integer.class));
        assertEquals("sub-a2", jdbc.queryForObject("SELECT sub FROM cloud_identity WHERE realm='consumer'", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM cloud_identity WHERE sub='sub-b'", Integer.class), "企业成员那行不应被个人账号换绑影响");
    }

    @Test
    void memberUserIsNotAdminAndAdminRoleIsHonored() throws Exception {
        controller.writeIdentity("consumer", claims("sub-a", "a@x.com"), null, perms("[1]"));
        jdbc.update("INSERT INTO sys_user (user_id, dept_id, user_name, nick_name, status, del_flag) VALUES (124, 100, 'zhanghong', '张红', '0', '0')");
        long member = controller.writeIdentity("business", claims("sub-b", "zhanghong"), null, perms("[7]"));
        long admin = controller.writeIdentity("business", claims("sub-admin", "humiadmin"), null, perms("[8]"));

        assertFalse(cn.callfans.commons.utils.SecurityUtils.isAdmin(member), "成员不是管理员，按 social_user_account 收窄");
        // 名单由 LiteRoleRegistry 刷新：这里直接验证注册表生效后 isAdmin 认企业管理员
        cn.callfans.commons.utils.LiteAdminRegistry.replace(List.of(1L, admin));
        try {
            assertTrue(cn.callfans.commons.utils.SecurityUtils.isAdmin(admin), "企业管理员看全量");
            assertTrue(cn.callfans.commons.utils.SecurityUtils.isAdmin(1L));
        } finally {
            cn.callfans.commons.utils.LiteAdminRegistry.replace(List.of());
        }
    }

    @Test
    void enterpriseMetaIsStoredOnLogin() throws Exception {
        controller.writeIdentity("consumer", claims("sub-a", "a@x.com"), null, perms("[1]"));
        LiteCloudAuthController.Perms bizPerms = new LiteCloudAuthController.Perms(
                "[7]", "v1", null, "acme", true, "[\"tenant_admin\"]");
        controller.writeIdentity("business", claims("sub-b", "humiadmin"), null, bizPerms);

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT tenant_id, platform_admin, platform_roles FROM cloud_identity WHERE sub='sub-b'");
        assertEquals("acme", row.get("tenant_id"));
        assertEquals(1, ((Number) row.get("platform_admin")).intValue());
        assertTrue(String.valueOf(row.get("platform_roles")).contains("tenant_admin"));

        // 再次登录这次平台没返回角色：保留已有租户与管理员结果
        controller.writeIdentity("business", claims("sub-b", "humiadmin"), null, perms("[8]"));
        Map<String, Object> again = jdbc.queryForMap(
                "SELECT tenant_id, platform_admin FROM cloud_identity WHERE sub='sub-b'");
        assertEquals("acme", again.get("tenant_id"));
        assertEquals(1, ((Number) again.get("platform_admin")).intValue());
    }
}
