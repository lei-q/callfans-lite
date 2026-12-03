package com.gy.oss;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OssUtilLocalTest {
    @TempDir Path home;
    OssUtil oss;

    @BeforeEach void init() throws Exception { oss = new OssUtil(home.toString()); }

    @Test void roundTripAndRemove() throws Exception {
        var r = oss.uploadFile("b", "dir/a.txt", new ByteArrayInputStream("hi".getBytes(StandardCharsets.UTF_8)));
        assertEquals("dir/a.txt", r.object());
        assertTrue(oss.isObjectExist("b", "dir/a.txt"));
        assertEquals("hi", new String(oss.getObject("b", "dir/a.txt").readAllBytes(), StandardCharsets.UTF_8));
        assertEquals("i", new String(oss.getObject("b", "dir/a.txt", 1, 1).readAllBytes(), StandardCharsets.UTF_8));
        oss.removeFiles("b", List.of("dir/a.txt", "never-existed"));
        assertFalse(oss.isObjectExist("b", "dir/a.txt"));
        assertThrows(RuntimeException.class, () -> oss.getObject("b", "dir/a.txt"));
    }

    @Test void overwriteLeavesNoTempFiles() throws Exception {
        oss.uploadFile("b", "x", new ByteArrayInputStream("1".getBytes()));
        oss.uploadFile("b", "x", new ByteArrayInputStream("22".getBytes()));
        assertEquals("22", new String(oss.getObject("b", "x").readAllBytes()));
        try (var s = java.nio.file.Files.list(home.resolve("storage/b"))) { assertEquals(1, s.count()); }
    }

    @Test void pathTraversalRejected() {
        for (String bad : new String[]{"../x", "a/../../x", "/etc/passwd", ".."}) {
            assertFalse(oss.isObjectExist("b", bad), bad);
            assertThrows(IllegalArgumentException.class, () -> oss.resolve("b", bad), bad);
        }
        assertThrows(IllegalArgumentException.class, () -> oss.resolve("..", "x"));
        assertThrows(IllegalArgumentException.class, () -> oss.resolve("b", ""));
    }

    @Test void base64WithDataPrefix() throws Exception {
        String b64 = "data:image/png;base64," + Base64.getEncoder().encodeToString("png".getBytes());
        oss.uploadImage("b", "p.png", b64);
        assertEquals("png", new String(oss.getObject("b", "p.png").readAllBytes()));
    }

    @Test void signatureChecks() {
        long future = System.currentTimeMillis() / 1000 + 100;
        String url = oss.getPresignedObjectUrl("b", "a b/中.apk", 100);
        String sig = url.substring(url.indexOf("sig=") + 4);
        assertTrue(url.contains("/lite/storage/b/a%20b/%E4%B8%AD.apk"), url);
        long exp = Long.parseLong(url.substring(url.indexOf("exp=") + 4, url.indexOf("&sig=")));
        assertTrue(oss.verify("b", "a b/中.apk", exp, sig));
        assertFalse(oss.verify("b", "other", exp, sig));
        assertFalse(oss.verify("b", "a b/中.apk", exp + 1, sig));
        assertFalse(oss.verify("b", "a b/中.apk", 1, sig));
        assertFalse(oss.verify("b", "a b/中.apk", future, null));
    }
}
