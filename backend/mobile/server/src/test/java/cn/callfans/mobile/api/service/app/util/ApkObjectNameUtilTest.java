package cn.callfans.mobile.api.service.app.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 安装包对象名工具的单元测试。
 *
 * @author everyBody
 */
class ApkObjectNameUtilTest {

    @Test
    @DisplayName("对象名唯一：同一文件名多次生成不会撞车，且后缀保持不变")
    void uniqueObjectNameKeepsSuffixAndAvoidsCollision() {
        String first = ApkObjectNameUtil.uniqueObjectName("wechat.apk");
        String second = ApkObjectNameUtil.uniqueObjectName("wechat.apk");

        assertNotEquals(first, second);
        assertTrue(first.endsWith("wechat.apk"), first);
        assertTrue(second.endsWith("wechat.apk"), second);
    }

    @Test
    @DisplayName("对象名没给文件名时兜底成 app.apk")
    void uniqueObjectNameFallsBackToDefaultFileName() {
        assertTrue(ApkObjectNameUtil.uniqueObjectName(" ").endsWith("app.apk"));
    }

    @Test
    @DisplayName("对象前缀为空时对象名就是文件名")
    void objectNameWithoutPrefix() {
        assertEquals("1712345678901_a1b2c_wechat.apk",
                ApkObjectNameUtil.objectName(null, "1712345678901_a1b2c_wechat.apk"));
        assertEquals("1712345678901_a1b2c_wechat.apk",
                ApkObjectNameUtil.objectName("  ", "1712345678901_a1b2c_wechat.apk"));
    }

    @Test
    @DisplayName("对象前缀首尾斜杠会被去掉，拼出来的对象名桶内可用")
    void objectNameNormalizesPrefix() {
        assertEquals("direct-app/app.apk", ApkObjectNameUtil.objectName("/direct-app/", "app.apk"));
        assertEquals("direct-app/app.apk", ApkObjectNameUtil.objectName("direct-app", "app.apk"));
        assertEquals("direct-app/app.apk", ApkObjectNameUtil.objectName("  /direct-app/  ", "app.apk"));
        assertEquals("app.apk", ApkObjectNameUtil.objectName("/", "app.apk"));
    }
}
