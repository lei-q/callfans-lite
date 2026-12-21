package cn.callfans.social.api.config.server.forest;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 临时路由管理器跨平台兼容测试：Windows/macOS 不应调用 ip 命令，代理测试只走直连。
 */
class RouteManagerTest {

    @Test
    void detectsLinuxPlatformOnly() {
        assertTrue(RouteManager.isLinuxOsName("Linux"));
        assertTrue(RouteManager.isLinuxOsName("linux 6.8 arm64"));
        assertFalse(RouteManager.isLinuxOsName("Windows 11"));
        assertFalse(RouteManager.isLinuxOsName("Mac OS X"));
        assertFalse(RouteManager.isLinuxOsName(null));
    }

    @Test
    void disabledOnWindowsAndMacEvenWhenConfiguredEnabled() {
        RouteManager manager = new RouteManager();
        ReflectionTestUtils.setField(manager, "routeEnabled", true);
        ReflectionTestUtils.setField(manager, "nextHop", "172.25.0.55");
        String original = System.getProperty("os.name");
        try {
            for (String os : new String[]{"Windows 11", "Mac OS X"}) {
                System.setProperty("os.name", os);
                assertFalse(manager.isEnabled(), os + " 不应启用 Linux ip route");
                assertTrue(manager.addRoute("127.0.0.1").isEmpty(), os + " 不应执行 ip route");
                manager.removeRoute(java.util.List.of("127.0.0.1"));
                manager.cleanup();
            }
        } finally {
            if (original == null) System.clearProperty("os.name");
            else System.setProperty("os.name", original);
        }
    }

    @Test
    void disabledWhenRouteSwitchedOff() {
        RouteManager manager = new RouteManager();
        ReflectionTestUtils.setField(manager, "routeEnabled", false);
        assertFalse(manager.isEnabled());
        assertTrue(manager.addRoute("127.0.0.1").isEmpty());
    }
}
