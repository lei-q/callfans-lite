package cn.callfans.framework.runtime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;

import static org.junit.jupiter.api.Assertions.*;

class LegacyHomeTest {
    @Test
    void migratesLegacyDirAndLeavesSymlink(@TempDir Path h) throws Exception {
        Files.createDirectories(h.resolve("CallFans/db"));
        Files.writeString(h.resolve("CallFans/db/app.sqlite"), "DATA");
        assertEquals(h.resolve(".callfans"), LegacyHome.resolve(h));
        assertEquals("DATA", Files.readString(h.resolve(".callfans/db/app.sqlite")));
        if (!System.getProperty("os.name").toLowerCase().contains("win")) {
            assertTrue(Files.isSymbolicLink(h.resolve("CallFans")));
            assertEquals("DATA", Files.readString(h.resolve("CallFans/db/app.sqlite")));
        }
        assertEquals(h.resolve(".callfans"), LegacyHome.resolve(h), "再次调用不重复迁移");
    }

    @Test
    void existingNewDirWinsAndFreshInstallUsesNew(@TempDir Path h) throws Exception {
        assertEquals(h.resolve(".callfans"), LegacyHome.resolve(h));
        Files.createDirectories(h.resolve(".callfans"));
        Files.createDirectories(h.resolve("CallFans"));
        assertEquals(h.resolve(".callfans"), LegacyHome.resolve(h));
        assertFalse(Files.isSymbolicLink(h.resolve("CallFans")), "两个都在时不动旧目录");
    }
}
