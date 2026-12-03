package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class AdbRuntimeInstallerTest {
    private static byte[] zip(String... namesAndContents) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            for (int i = 0; i < namesAndContents.length; i += 2) {
                z.putNextEntry(new ZipEntry(namesAndContents[i]));
                z.write(namesAndContents[i + 1].getBytes());
                z.closeEntry();
            }
        }
        return b.toByteArray();
    }

    @Test void extractsOnlyAdbAndMakesItExecutable(@TempDir Path dir) throws Exception {
        Path adb = AdbRuntimeInstaller.extract(zip("platform-tools/adb", "BIN", "platform-tools/fastboot", "X", "platform-tools/lib64/libc++.so", "Y", "other/adb", "Z"), dir, false);
        assertEquals(dir.resolve("adb").toAbsolutePath().normalize(), adb);
        assertTrue(Files.isExecutable(adb));
        assertEquals("BIN", Files.readString(adb));
        try (var s = Files.list(dir)) { assertEquals(1, s.count()); }      // 没有 fastboot、没有临时文件
    }

    @Test void windowsKeepsDlls(@TempDir Path dir) throws Exception {
        AdbRuntimeInstaller.extract(zip("platform-tools/adb.exe", "E", "platform-tools/AdbWinApi.dll", "D1", "platform-tools/AdbWinUsbApi.dll", "D2", "platform-tools/fastboot.exe", "F"), dir, true);
        try (var s = Files.list(dir)) { assertEquals(3, s.count()); }
    }

    @Test void zipSlipEntriesAreIgnored(@TempDir Path dir) throws Exception {
        Path sub = dir.resolve("a/b"); Files.createDirectories(sub);
        Path adb = AdbRuntimeInstaller.extract(zip("platform-tools/../../evil", "E", "platform-tools/../adb", "E2", "platform-tools/adb", "OK"), sub, false);
        assertEquals("OK", Files.readString(adb));
        assertFalse(Files.exists(dir.resolve("evil")));
        assertFalse(Files.exists(dir.resolve("a/adb")));
    }

    @Test void missingAdbFails(@TempDir Path dir) throws Exception {
        assertThrows(java.io.IOException.class, () -> AdbRuntimeInstaller.extract(zip("platform-tools/readme.txt", "x"), dir, false));
    }
}
