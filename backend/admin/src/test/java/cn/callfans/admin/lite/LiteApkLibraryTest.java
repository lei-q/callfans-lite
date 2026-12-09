package cn.callfans.admin.lite;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 安装包历史的元数据清洗、图标校验、sha256 去重键。 */
class LiteApkLibraryTest {

    @Test
    void metaStripsControlCharsAndTrims() {
        assertEquals("微信", LiteApkLibrary.meta("  微信 \n", 120));
        assertEquals("a b", LiteApkLibrary.meta("a\u0000b", 120));
        assertEquals("", LiteApkLibrary.meta(null, 120));
        assertEquals("abc", LiteApkLibrary.meta("abcdef", 3));
    }

    @Test
    void iconOnlyAcceptsSmallImages() {
        String png = "data:image/png;base64,iVBORw0KGgo=";
        assertEquals(png, LiteApkLibrary.icon(png));
        assertEquals("data:image/jpeg;base64,AAA", LiteApkLibrary.icon("data:image/jpeg;base64,AAA"));
        assertEquals("", LiteApkLibrary.icon("data:text/html;base64,AAA"));
        assertEquals("", LiteApkLibrary.icon("data:image/png,no-base64"));
        assertEquals("", LiteApkLibrary.icon("http://example.com/a.png"));
        assertEquals("", LiteApkLibrary.icon(null));
        String huge = "data:image/png;base64," + "A".repeat(LiteApkLibrary.ICON_MAX);
        assertEquals("", LiteApkLibrary.icon(huge));
    }

    @Test
    void sha256IsStablePerContent(@TempDir Path dir) throws Exception {
        Path a = Files.writeString(dir.resolve("a.apk"), "lite");
        Path b = Files.writeString(dir.resolve("b.apk"), "lite");
        Path c = Files.writeString(dir.resolve("c.apk"), "other");
        assertEquals(LiteApkLibrary.sha256(a), LiteApkLibrary.sha256(b));
        assertNotEquals(LiteApkLibrary.sha256(a), LiteApkLibrary.sha256(c));
        assertEquals(64, LiteApkLibrary.sha256(a).length());
    }

    @Test
    void saveDedupesTogglesOftenAndDeletes(@TempDir Path dir) throws Exception {
        LiteApkLibrary lib = new LiteApkLibrary(new ObjectMapper(), dir.toString());
        Path f = dir.resolve("src.apk");
        Files.writeString(f, "lite-apk-content");

        LiteApkLibrary.Apk a = lib.save(f, "微信.apk", "微信", "com.tencent.mm", "8.0.1", "");
        assertEquals("微信", a.appName);
        assertEquals("com.tencent.mm", a.packageName);
        assertEquals("8.0.1", a.versionName);
        assertTrue(Files.isRegularFile(lib.file(a.id)));
        assertEquals(1, lib.list().size());

        // 同一个包再传一次：按 sha256 去重，只更新元数据
        LiteApkLibrary.Apk b = lib.save(f, "微信-新.apk", "微信", "com.tencent.mm", "8.0.1", "");
        assertEquals(a.id, b.id);
        assertEquals(1, lib.list().size());

        lib.setOften(a.id, true);
        assertEquals(1, lib.often().size());
        lib.used(a.id);
        assertEquals(1, lib.list().get(0).installCount);

        lib.delete(a.id);
        assertTrue(lib.list().isEmpty());
        assertThrows(LiteDeviceToolsService.BadRequest.class, () -> lib.file(a.id));
    }
}