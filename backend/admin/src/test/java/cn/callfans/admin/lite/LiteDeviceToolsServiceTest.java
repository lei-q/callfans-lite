package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 设备工具里几个纯解析/判定方法：包名列表、逻辑尺寸、截图 PNG 头、旋转方向判定。 */
class LiteDeviceToolsServiceTest {

    @Test
    void packagesParsesPmOutput() {
        Set<String> p = LiteDeviceToolsService.packages("package:com.xingin.xhs\npackage:com.larus.nova\n\nSomeoneException: x\npackage:io.appium.uiautomator2.server\n");
        assertEquals(Set.of("com.xingin.xhs", "com.larus.nova", "io.appium.uiautomator2.server"), p);
        assertTrue(LiteDeviceToolsService.packages(null).isEmpty());
        assertTrue(LiteDeviceToolsService.packages("").isEmpty());
    }

    @Test
    void baseSizePrefersOverride() {
        assertArrayEquals(new int[]{1080, 1920}, LiteDeviceToolsService.baseSize("Physical size: 1080x1920\n"));
        assertArrayEquals(new int[]{720, 1280},
                LiteDeviceToolsService.baseSize("Physical size: 1080x1920\nOverride size: 720x1280\n"));
        assertNull(LiteDeviceToolsService.baseSize("garbage"));
        assertNull(LiteDeviceToolsService.baseSize(null));
    }

    @Test
    void pngSizeReadsEightHeaderBytes() {
        assertArrayEquals(new int[]{1920, 1080},
                LiteDeviceToolsService.pngSize("  0   0   7 128   0   0   4  56\n"));
        assertNull(LiteDeviceToolsService.pngSize("0 0 7 128"));
        assertNull(LiteDeviceToolsService.pngSize(""));
        assertNull(LiteDeviceToolsService.pngSize("a b c d e f g h"));
    }

    @Test
    void uploadGoesToMoviesAndBroadcastsMediaScan() {
        assertEquals("/sdcard/Movies/demo.mp4", LiteDeviceToolsService.uploadTarget("demo.mp4"));
        assertEquals("/sdcard/Movies/刷新的adb", LiteDeviceToolsService.uploadTarget("刷新的adb"));
        assertEquals(
                "am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d 'file:///sdcard/Movies/刷新的adb'",
                LiteDeviceToolsService.mediaScanCommand("/sdcard/Movies/刷新的adb"));
        assertEquals(
                "am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d 'file:///sdcard/Movies/a b.mp4'",
                LiteDeviceToolsService.mediaScanCommand("/sdcard/Movies/a b.mp4"));
        // 路径穿越按普通文件名只取最后一段，最终仍落在固定目录
        assertEquals("/sdcard/Movies/x.mp4", LiteDeviceToolsService.uploadTarget("../x.mp4"));
        assertThrows(LiteDeviceToolsService.BadRequest.class,
                () -> LiteDeviceToolsService.uploadTarget(""));
        assertThrows(LiteDeviceToolsService.BadRequest.class,
                () -> LiteDeviceToolsService.uploadTarget("a\nb.mp4"));
    }

    @Test
    void matchesKnowsLandscapeAndPortrait() {
        int[] base = {1080, 1920};
        assertTrue(LiteDeviceToolsService.matches(base, new int[]{1080, 1920}, 0));
        assertTrue(LiteDeviceToolsService.matches(base, new int[]{1920, 1080}, 1));
        assertTrue(LiteDeviceToolsService.matches(base, new int[]{1080, 1920}, 2));
        assertTrue(LiteDeviceToolsService.matches(base, new int[]{1920, 1080}, 3));
        assertFalse(LiteDeviceToolsService.matches(base, new int[]{1080, 1920}, 1));
        // 读不到尺寸时不判定，避免误报旋转失败
        assertTrue(LiteDeviceToolsService.matches(base, null, 1));
        assertTrue(LiteDeviceToolsService.matches(null, new int[]{1080, 1920}, 1));
    }
}