package cn.callfans.admin.lite;

import cn.callfans.framework.local.LocalMenuService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Platform 新增的应用：菜单号稳定且在 JS 安全整数内；个人账号要开关打开才可见，随包应用不受影响。 */
class DynamicAppMenuTest {
    @Test
    void dynamicIdIsStableAndJsSafe() {
        long id = LocalMenuService.dynamicMenuId(2054084623566364684L);
        assertEquals(id, LocalMenuService.dynamicMenuId(2054084623566364684L));
        assertTrue(id >= 7_000_000_000_000_000L && id < 8_000_000_000_000_000L && id < 9_007_199_254_740_991L);
        assertEquals("lite.menu." + id, LocalMenuService.permissionCode(2054084623566364684L));
    }

    @Test
    void personalAccountsSeeNewAppOnlyAfterSwitch() throws Exception {
        var ds = new SingleConnectionDataSource("jdbc:sqlite::memory:", true);   // 单连接：内存库才不会在语句之间消失
        var jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE social_application_management (id integer, application_name text, application_status integer, logo_path text, order_num integer, onecloud_enabled integer default 0, deleted integer default 0)");
        jdbc.update("INSERT INTO social_application_management(id,application_name,application_status,logo_path,order_num) VALUES (1866687481668411393,'TikTok',0,'',0)"); // 随包
        jdbc.update("INSERT INTO social_application_management(id,application_name,application_status,logo_path,order_num) VALUES (2100000000000000001,'新应用',0,'',5)");
        var bf = new StaticListableBeanFactory(); bf.addBean("jdbc", jdbc);
        var menus = new LocalMenuService(bf.getBeanProvider(JdbcTemplate.class));
        Method load = LocalMenuService.class.getDeclaredMethod("load"); load.setAccessible(true); load.invoke(menus);
        var access = new LiteMenuAccess(jdbc, menus);

        long dyn = LocalMenuService.dynamicMenuId(2100000000000000001L);
        assertEquals(1, menus.dynamicApps().size(), "随包应用不算动态应用");
        assertFalse(access.personalMenuIds(List.of("lite_social_menus")).contains(dyn), "没在 OneCloud 启用前不显示");
        jdbc.update("UPDATE social_application_management SET onecloud_enabled = 1 WHERE id = 2100000000000000001");
        Set<Long> ids = access.personalMenuIds(List.of("lite_social_menus"));
        assertTrue(ids.contains(dyn), "开关打开后显示");
        assertFalse(access.personalMenuIds(List.of("lite_platform")).contains(dyn), "只有 Platform 角色的账号看不到社媒应用");
        assertTrue(menus.permsOf(Set.of(dyn)).contains("account:2100000000000000001"));
    }
}
