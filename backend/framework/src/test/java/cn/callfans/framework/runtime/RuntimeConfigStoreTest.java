package cn.callfans.framework.runtime;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class RuntimeConfigStoreTest {
    @TempDir Path home;

    private static boolean posix() { return FileSystems.getDefault().supportedFileAttributeViews().contains("posix"); }

    @Test void missingFileGivesDefaults() {
        var l = new RuntimeConfigStore(home).load();
        assertEquals(RuntimeConfigStore.State.MISSING, l.state());
        assertEquals("local", l.config().cache.mode);
        assertEquals("sqlite", l.config().db.mode);
    }

    @Test void saveThenLoadRoundTrip_andPermissions() throws Exception {
        RuntimeConfigStore s = new RuntimeConfigStore(home);
        RuntimeConfig c = new RuntimeConfig();
        c.cache.mode = "redis"; c.cache.host = "redis.example.test"; c.cache.password = "pw-for-test";
        s.save(c);
        var l = s.load();
        assertEquals(RuntimeConfigStore.State.OK, l.state());
        assertEquals("redis.example.test", l.config().cache.host);
        assertEquals("pw-for-test", l.config().cache.password);
        if (posix()) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(s.file())));
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(s.file().getParent())));
        }
    }

    @Test void atomicWriteLeavesNoTempFilesAndReplaces() throws Exception {
        RuntimeConfigStore s = new RuntimeConfigStore(home);
        RuntimeConfig c = new RuntimeConfig();
        s.save(c);
        c.cache.host = "second.example.test";
        s.save(c);
        try (Stream<Path> st = Files.list(s.file().getParent())) {
            List<String> names = st.map(p -> p.getFileName().toString()).toList();
            assertEquals(List.of("runtime.json"), names);
        }
        assertEquals("second.example.test", s.load().config().cache.host);
    }

    @Test void wideOpenPermissionsAreRejected() throws Exception {
        Assumptions.assumeTrue(posix());
        RuntimeConfigStore s = new RuntimeConfigStore(home);
        RuntimeConfig c = new RuntimeConfig();
        c.cache.mode = "redis"; c.cache.host = "h.example.test";
        s.save(c);
        Files.setPosixFilePermissions(s.file(), PosixFilePermissions.fromString("rw-r--r--"));
        var l = s.load();
        assertEquals(RuntimeConfigStore.State.INSECURE, l.state());
        assertEquals("local", l.config().cache.mode, "权限过宽时必须按标准模式，不使用文件内容");
        Files.setPosixFilePermissions(s.file(), PosixFilePermissions.fromString("rw-rw----"));
        assertEquals(RuntimeConfigStore.State.INSECURE, s.load().state());
    }

    @Test void corruptJsonDegradesToDefaults() throws Exception {
        RuntimeConfigStore s = new RuntimeConfigStore(home);
        s.save(new RuntimeConfig());
        Files.writeString(s.file(), "{ not json");
        Files.setPosixFilePermissions(s.file(), PosixFilePermissions.fromString("rw-------"));
        var l = s.load();
        assertEquals(RuntimeConfigStore.State.CORRUPT, l.state());
        assertEquals("local", l.config().job.mode);
    }

    @Test void missingSectionsGetDefaults() throws Exception {
        RuntimeConfigStore s = new RuntimeConfigStore(home);
        s.save(new RuntimeConfig());
        Files.writeString(s.file(), "{\"schemaVersion\":1,\"cache\":{\"mode\":\"redis\",\"host\":\"x.test\"}}");
        var l = s.load();
        assertEquals(RuntimeConfigStore.State.OK, l.state());
        assertEquals("local", l.config().job.mode);
        assertEquals("callfans_rx", l.config().db.dbNames.get("rx"));
    }
}
