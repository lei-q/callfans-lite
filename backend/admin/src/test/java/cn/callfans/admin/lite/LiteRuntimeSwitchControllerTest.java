package cn.callfans.admin.lite;

import cn.callfans.framework.runtime.*;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LiteRuntimeSwitchControllerTest {
    @TempDir Path home;
    MockEnvironment env;
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    LiteRuntimeSwitchController ctl;
    HttpServletRequest local = mock(HttpServletRequest.class);
    final String defaultFp = RuntimeConfigService.fingerprint(new RuntimeConfig());

    @BeforeEach void setUp() {
        env = new MockEnvironment().withProperty("callfans.home", home.toString())
                .withProperty("callfans.cache.mode", "local").withProperty("callfans.job.mode", "local").withProperty("callfans.db.mode", "sqlite")
                .withProperty(RuntimeConfigEnvironmentPostProcessor.APPLIED_FINGERPRINT, defaultFp);
        when(local.getRemoteAddr()).thenReturn("127.0.0.1");
        when(jdbc.queryForObject(any(String.class), eq(Integer.class))).thenReturn(0);
        ctl = new LiteRuntimeSwitchController(env, jdbc, new RuntimeConfigService(new RuntimeConfigStore(home)), new LiteConnectionTester());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> data(ResponseEntity<?> r) { return (Map<String, Object>) ((Map<String, Object>) r.getBody()).get("data"); }
    private static int status(ResponseEntity<?> r) { return r.getStatusCode().value(); }
    private static String msg(ResponseEntity<?> r) { return String.valueOf(((Map<?, ?>) r.getBody()).get("msg")); }
    private static Map<String, Object> m(Object... kv) { Map<String, Object> r = new HashMap<>(); for (int i = 0; i < kv.length; i += 2) r.put((String) kv[i], kv[i + 1]); return r; }

    @Test void statusDefaultsAreStandardAndDbStorageLocked() {
        var r = ctl.status(local);
        assertEquals(200, status(r));
        var d = data(r);
        assertEquals(false, d.get("pendingRestart"));
        assertEquals("local", ((Map<?, ?>) d.get("effective")).get("cache"));
        assertEquals("local", ((Map<?, ?>) d.get("effective")).get("storage"));
        var caps = (Map<?, ?>) d.get("capabilities");
        assertEquals(false, ((Map<?, ?>) caps.get("db")).get("switchable"));
        assertEquals(false, ((Map<?, ?>) caps.get("storage")).get("switchable"));
        assertTrue(String.valueOf(((Map<?, ?>) caps.get("db")).get("reason")).contains("待实施"));
        assertEquals(true, ((Map<?, ?>) caps.get("cache")).get("switchable"));
    }

    @Test void nonLoopbackIsForbidden() {
        HttpServletRequest remote = mock(HttpServletRequest.class);
        when(remote.getRemoteAddr()).thenReturn("192.168.1.20");
        assertEquals(403, status(ctl.status(remote)));
        assertEquals(403, status(ctl.apply(remote)));
        assertEquals(403, status(ctl.save("cache", m("mode", "redis", "host", "h"), remote)));
    }

    @Test void dbAndStorageModeSwitchRejectedWith400() {
        var r1 = ctl.save("db", m("mode", "mysql", "host", "db.test"), local);
        assertEquals(400, status(r1));
        assertTrue(msg(r1).contains("待实施"));
        var r2 = ctl.save("storage", m("mode", "minio", "endpoint", "http://m.test"), local);
        assertEquals(400, status(r2));
        assertTrue(msg(r2).contains("待实施"));
        // 保存连接信息本身允许，且 mode 仍是标准
        assertEquals(200, status(ctl.save("db", m("host", "db.test", "password", "pw-xyz"), local)));
        var s = data(ctl.status(local));
        var db = (Map<?, ?>) ((Map<?, ?>) s.get("saved")).get("db");
        assertEquals("sqlite", db.get("mode"));
        assertEquals("******", db.get("password"));
        assertFalse(String.valueOf(s).contains("pw-xyz"));
    }

    @Test void saveThenPendingThenApplyThenRollback() {
        assertEquals(400, status(ctl.apply(local)), "没有变化时不允许应用");
        var saved = ctl.save("cache", m("mode", "redis", "host", "r.test", "password", "pw-xyz"), local);
        assertEquals(200, status(saved));
        assertEquals(true, data(saved).get("pendingRestart"));
        assertFalse(String.valueOf(data(saved)).contains("pw-xyz"));
        var ap = ctl.apply(local);
        assertEquals(200, status(ap));
        assertEquals(true, data(ap).get("restartRequired"));
        assertEquals(false, data(ap).get("desktopShell"));
        assertTrue(String.valueOf(data(ap).get("message")).contains("手动重启"));
        RuntimeConfig cfg = new RuntimeConfigService(new RuntimeConfigStore(home)).current();
        assertEquals("local", cfg.previous.cache.mode);
        assertNotNull(cfg.switchedAt);

        // 模拟重启后：生效值 = 已保存值
        env.setProperty(RuntimeConfigEnvironmentPostProcessor.APPLIED_FINGERPRINT, RuntimeConfigService.fingerprint(cfg));
        env.setProperty("callfans.cache.mode", "redis");
        assertEquals(false, data(ctl.status(local)).get("pendingRestart"));
        assertEquals("redis", ((Map<?, ?>) data(ctl.status(local)).get("effective")).get("cache"));

        var rb = ctl.rollback("previous", local);
        assertEquals(200, status(rb));
        assertEquals("local", new RuntimeConfigService(new RuntimeConfigStore(home)).current().cache.mode);
    }

    @Test void jobToXxlWarnsAboutLocalDynamicJobs() {
        when(jdbc.queryForObject(any(String.class), eq(Integer.class))).thenReturn(4);
        var r = ctl.save("job", m("mode", "xxl", "adminAddresses", "http://x.test/job-admin"), local);
        assertEquals(200, status(r));
        String w = String.valueOf(data(r).get("warning"));
        assertTrue(w.contains("4"));
        assertEquals(4, data(ctl.status(local)).get("localDynamicJobs"));
        var ap = ctl.apply(local);
        assertEquals(w, data(ap).get("warning"));
    }

    @Test void validationErrorsAre400WithoutEchoingSecrets() {
        var r = ctl.save("cache", m("mode", "redis", "host", "redis://u:topsecret@h:6379"), local);
        assertEquals(400, status(r));
        assertFalse(msg(r).contains("topsecret"));
        assertEquals(400, status(ctl.save("job", m("mode", "xxl", "adminAddresses", "ftp://x"), local)));
        assertEquals(400, status(ctl.save("bogus", m(), local)));
        assertEquals(400, status(ctl.test("redis", m("host", ""), local)));
        assertEquals(400, status(ctl.test("nope", m(), local)));
    }

    @Test void testEndpointUsesSavedSecretWhenMasked() {
        var spy = new LiteConnectionTester() {
            RuntimeConfig.Cache seen;
            @Override public Result redis(RuntimeConfig.Cache c) { seen = c; return new Result(true, "连接成功", "d", 1); }
        };
        var c2 = new LiteRuntimeSwitchController(env, jdbc, new RuntimeConfigService(new RuntimeConfigStore(home)), spy);
        c2.save("cache", m("host", "r.test", "password", "saved-pw"), local);
        var r = c2.test("redis", m("host", "r2.test", "password", "******"), local);
        assertEquals(200, status(r));
        assertEquals(true, data(r).get("ok"));
        assertEquals("saved-pw", spy.seen.password);
        assertEquals("r2.test", spy.seen.host);
        // test 不落盘
        assertEquals("r.test", new RuntimeConfigService(new RuntimeConfigStore(home)).current().cache.host);
    }
}
