package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 平台权限码 → 菜单号：企业账号登录后菜单为空，最常见的原因是权限码格式和预期不一样，
 * 这里把常见写法都覆盖上（认不出来的会记 WARN 带示例）。
 */
class LiteCloudPermissionCodeTest {
    @Test
    void standardForms() {
        assertEquals(2930L, LiteCloudAuthController.menuIdFromPermission("lite.menu.2930"));
        assertEquals(2930L, LiteCloudAuthController.menuIdFromPermission("callfans-lite.menu.2930"));
        assertEquals(2930L, LiteCloudAuthController.menuIdFromPermission("social.menu.2930"));
        assertEquals(2930L, LiteCloudAuthController.menuIdFromPermission("platform.menu.2930"));
        assertEquals(2930L, LiteCloudAuthController.menuIdFromPermission("2930"));
    }

    @Test
    void withActionSuffixAndSpaces() {
        assertEquals(2930L, LiteCloudAuthController.menuIdFromPermission("callfans-lite.menu.2930.read"));
        assertEquals(2930L, LiteCloudAuthController.menuIdFromPermission("  lite.menu.2930  "));
        assertEquals(2930L, LiteCloudAuthController.menuIdFromPermission("lite.menu.2930.view"));
    }

    @Test
    void unknownCodesAreIgnored() {
        assertNull(LiteCloudAuthController.menuIdFromPermission(""));
        assertNull(LiteCloudAuthController.menuIdFromPermission(null));
        assertNull(LiteCloudAuthController.menuIdFromPermission("lite.menu.social-task"));
        assertNull(LiteCloudAuthController.menuIdFromPermission("lite.app.read"));
        assertNull(LiteCloudAuthController.menuIdFromPermission("callfans-lite"));
    }
}
