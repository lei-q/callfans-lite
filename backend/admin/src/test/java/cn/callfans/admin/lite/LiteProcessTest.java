package cn.callfans.admin.lite;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LiteProcessTest {
    @Test
    void capturesOutput() {
        LiteProcess.Result r = LiteProcess.run(5, Map.of(), "/bin/sh", "-c", "echo hello; echo err >&2; exit 3");
        assertNotNull(r);
        assertEquals(3, r.exitCode());
        assertTrue(r.output().contains("hello"));
        assertTrue(r.output().contains("err"));
    }

    @Test
    void hangingProcessIsKilledAtTimeout() {
        long t0 = System.currentTimeMillis();
        LiteProcess.Result r = LiteProcess.run(1, Map.of(), "/bin/sh", "-c", "sleep 20");
        long elapsed = System.currentTimeMillis() - t0;
        assertNull(r, "超时应返回 null");
        assertTrue(elapsed < 5000, "必须在超时附近返回，实际 " + elapsed + "ms");
    }
}
