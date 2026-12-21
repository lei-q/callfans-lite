package cn.callfans.social.api.config.server.forest;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 临时路由管理器跨平台命令与安全降级测试。
 */
class RouteManagerTest {

    private static final String IP = "36.137.6.147";
    private static final String NEXT_HOP = "172.25.0.55";

    @Test
    void detectsPlatforms() {
        assertEquals(RouteManager.OsType.LINUX, RouteManager.detectOs("Linux"));
        assertEquals(RouteManager.OsType.LINUX, RouteManager.detectOs("linux 6.8 arm64"));
        assertEquals(RouteManager.OsType.WINDOWS, RouteManager.detectOs("Windows 11"));
        assertEquals(RouteManager.OsType.WINDOWS, RouteManager.detectOs("Windows 10"));
        assertEquals(RouteManager.OsType.MAC, RouteManager.detectOs("Mac OS X"));
        assertEquals(RouteManager.OsType.MAC, RouteManager.detectOs("Darwin 24.0.0"));
        assertEquals(RouteManager.OsType.OTHER, RouteManager.detectOs("FreeBSD"));
        assertEquals(RouteManager.OsType.OTHER, RouteManager.detectOs(null));
    }

    @Test
    void buildsLinuxCommands() {
        assertEquals(List.of("/sbin/ip", "route", "replace", IP, "via", NEXT_HOP),
                RouteManager.linuxRouteCommand("/sbin/ip", "replace", IP, NEXT_HOP));
        assertEquals(List.of("/sbin/ip", "route", "del", IP, "via", NEXT_HOP),
                RouteManager.linuxRouteCommand("/sbin/ip", "del", IP, NEXT_HOP));
    }

    @Test
    void buildsWindowsCommands() {
        assertEquals(List.of("C:\\Windows\\System32\\route.exe", "add", IP, "mask", "255.255.255.255",
                        NEXT_HOP, "metric", "1"),
                RouteManager.windowsAddCommand("C:\\Windows\\System32\\route.exe", IP, NEXT_HOP));
        assertEquals(List.of("C:\\Windows\\System32\\route.exe", "delete", IP),
                RouteManager.windowsDeleteCommand("C:\\Windows\\System32\\route.exe", IP));
    }

    @Test
    void buildsMacCommands() {
        assertEquals(List.of("/sbin/route", "-n", "change", "-host", IP, NEXT_HOP),
                RouteManager.macChangeCommand("/sbin/route", IP, NEXT_HOP));
        assertEquals(List.of("/sbin/route", "-n", "add", "-host", IP, NEXT_HOP),
                RouteManager.macAddCommand("/sbin/route", IP, NEXT_HOP));
        assertEquals(List.of("/sbin/route", "-n", "delete", "-host", IP),
                RouteManager.macDeleteCommand("/sbin/route", IP));
    }

    @Test
    void unsupportedPlatformIsSilentlyDisabled() {
        RouteManager manager = new RouteManager();
        ReflectionTestUtils.setField(manager, "routeEnabled", true);
        ReflectionTestUtils.setField(manager, "nextHop", NEXT_HOP);
        String original = System.getProperty("os.name");
        try {
            System.setProperty("os.name", "FreeBSD");
            assertFalse(manager.isEnabled());
            assertTrue(manager.addRoute(IP).isEmpty());
            manager.removeRoute(List.of(IP));
            manager.cleanup();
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
