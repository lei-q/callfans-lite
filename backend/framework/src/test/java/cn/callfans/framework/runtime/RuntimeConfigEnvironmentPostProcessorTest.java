package cn.callfans.framework.runtime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.mock.env.MockEnvironment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.*;

class RuntimeConfigEnvironmentPostProcessorTest {
    @TempDir Path home;
    final DeferredLogFactory logs = s -> s.get();

    private MockEnvironment env(boolean lite) {
        MockEnvironment e = new MockEnvironment().withProperty("callfans.home", home.toString()).withProperty("callfans.cache.mode", "local").withProperty("callfans.job.mode", "local");
        if (lite) e.setActiveProfiles("lite");
        return e;
    }

    private void run(MockEnvironment e) { new RuntimeConfigEnvironmentPostProcessor(logs).postProcessEnvironment(e, null); }

    private void write(RuntimeConfig c) throws Exception { new RuntimeConfigStore(home).save(c); }

    @Test void noFileKeepsStandardMode() {
        MockEnvironment e = env(true);
        run(e);
        assertEquals("local", e.getProperty("callfans.cache.mode"));
        assertEquals("local", e.getProperty("callfans.job.mode"));
        assertNull(e.getProperty("spring.data.redis.host"));
        assertEquals("MISSING", e.getProperty(RuntimeConfigEnvironmentPostProcessor.CONFIG_STATE));
        assertEquals(RuntimeConfigService.fingerprint(new RuntimeConfig()), e.getProperty(RuntimeConfigEnvironmentPostProcessor.APPLIED_FINGERPRINT));
    }

    @Test void redisModeMapsSpringDataRedis() throws Exception {
        RuntimeConfig c = new RuntimeConfig();
        c.cache.mode = "redis"; c.cache.host = "r.example.test"; c.cache.port = 6390; c.cache.database = 5; c.cache.password = "pw-test"; c.cache.ssl = true;
        write(c);
        MockEnvironment e = env(true);
        run(e);
        assertEquals("redis", e.getProperty("callfans.cache.mode"));
        assertEquals("r.example.test", e.getProperty("spring.data.redis.host"));
        assertEquals("6390", e.getProperty("spring.data.redis.port"));
        assertEquals("5", e.getProperty("spring.data.redis.database"));
        assertEquals("pw-test", e.getProperty("spring.data.redis.password"));
        assertEquals("true", e.getProperty("spring.data.redis.ssl.enabled"));
        assertEquals("local", e.getProperty("callfans.job.mode"));     // job 不受影响
        assertEquals(RuntimeConfigService.fingerprint(c), e.getProperty(RuntimeConfigEnvironmentPostProcessor.APPLIED_FINGERPRINT));
    }

    @Test void redisWithoutPasswordDoesNotSetPassword() throws Exception {
        RuntimeConfig c = new RuntimeConfig(); c.cache.mode = "redis"; c.cache.host = "r.example.test";
        write(c);
        MockEnvironment e = env(true); run(e);
        assertNull(e.getProperty("spring.data.redis.password"));
    }

    @Test void xxlModeMapsJobProperties() throws Exception {
        RuntimeConfig c = new RuntimeConfig();
        c.job.mode = "xxl"; c.job.adminAddresses = "http://x.example.test:8080/job-admin"; c.job.adminUser = "admin"; c.job.adminPassword = "pw-test";
        c.job.accessToken = "tok-test"; c.job.executorIp = "10.1.2.3"; c.job.executorPort = 9998; c.job.groupId = 7; c.job.appname = "cf-lite";
        write(c);
        MockEnvironment e = env(true); run(e);
        assertEquals("xxl", e.getProperty("callfans.job.mode"));
        assertEquals("http://x.example.test:8080/job-admin", e.getProperty("callfans.job.admin.addresses"));
        assertEquals("10.1.2.3", e.getProperty("callfans.job.executor.ip"));
        assertEquals("9998", e.getProperty("callfans.job.executor.port"));
        assertEquals("cf-lite", e.getProperty("callfans.job.executor.appname"));
        assertEquals("tok-test", e.getProperty("callfans.job.accessToken"));
        assertEquals("7", e.getProperty("callfans.job.groupId"));
        assertEquals("admin", e.getProperty("callfans.job.admin.user"));
        assertEquals("pw-test", e.getProperty("callfans.job.admin.password"));
        assertTrue(e.getProperty("callfans.job.executor.logpath").startsWith(home.toString()));
        assertEquals("local", e.getProperty("callfans.cache.mode"));
    }

    @Test void bothModes() throws Exception {
        RuntimeConfig c = new RuntimeConfig();
        c.cache.mode = "redis"; c.cache.host = "r.example.test";
        c.job.mode = "xxl"; c.job.adminAddresses = "http://x.example.test/job";
        write(c);
        MockEnvironment e = env(true); run(e);
        assertEquals("redis", e.getProperty("callfans.cache.mode"));
        assertEquals("xxl", e.getProperty("callfans.job.mode"));
        assertNull(e.getProperty("callfans.job.admin.user"));          // 没填账号就不注入
    }

    @Test void localModesKeepStandardEvenIfConnectionInfoPresent() throws Exception {
        RuntimeConfig c = new RuntimeConfig(); c.cache.host = "r.example.test"; c.job.adminAddresses = "http://x.example.test/job";
        write(c);
        MockEnvironment e = env(true); run(e);
        assertEquals("local", e.getProperty("callfans.cache.mode"));
        assertNull(e.getProperty("spring.data.redis.host"));
    }

    @Test void insecureFileIsIgnored() throws Exception {
        RuntimeConfig c = new RuntimeConfig(); c.cache.mode = "redis"; c.cache.host = "r.example.test";
        write(c);
        Files.setPosixFilePermissions(home.resolve("config/runtime.json"), PosixFilePermissions.fromString("rw-r--r--"));
        MockEnvironment e = env(true); run(e);
        assertEquals("local", e.getProperty("callfans.cache.mode"));
        assertNull(e.getProperty("spring.data.redis.host"));
        assertEquals("INSECURE", e.getProperty(RuntimeConfigEnvironmentPostProcessor.CONFIG_STATE));
    }

    @Test void corruptFileFallsBackAndNeverThrows() throws Exception {
        write(new RuntimeConfig());
        Path f = home.resolve("config/runtime.json");
        Files.writeString(f, "\u0000garbage{");
        Files.setPosixFilePermissions(f, PosixFilePermissions.fromString("rw-------"));
        MockEnvironment e = env(true);
        assertDoesNotThrow(() -> run(e));
        assertEquals("local", e.getProperty("callfans.cache.mode"));
        assertEquals("CORRUPT", e.getProperty(RuntimeConfigEnvironmentPostProcessor.CONFIG_STATE));
    }

    @Test void invalidValuesInsideValidJsonFallBack() throws Exception {
        write(new RuntimeConfig());
        Path f = home.resolve("config/runtime.json");
        Files.writeString(f, "{\"cache\":{\"mode\":\"redis\",\"host\":\"a\\nb\"}}");
        Files.setPosixFilePermissions(f, PosixFilePermissions.fromString("rw-------"));
        MockEnvironment e = env(true); run(e);
        assertEquals("local", e.getProperty("callfans.cache.mode"));
        assertNull(e.getProperty("spring.data.redis.host"));
    }

    @Test void notAppliedOutsideLiteProfile() throws Exception {
        RuntimeConfig c = new RuntimeConfig(); c.cache.mode = "redis"; c.cache.host = "r.example.test";
        write(c);
        MockEnvironment e = env(false); run(e);
        assertEquals("local", e.getProperty("callfans.cache.mode"));
        assertEquals("DISABLED", e.getProperty(RuntimeConfigEnvironmentPostProcessor.CONFIG_STATE));
        MockEnvironment forced = env(false).withProperty("callfans.runtime.config.enabled", "true");
        run(forced);
        assertEquals("redis", forced.getProperty("callfans.cache.mode"));
    }
}
