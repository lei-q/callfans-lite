package cn.callfans.framework.runtime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RuntimeConfigServiceTest {
    @TempDir Path home;
    RuntimeConfigService svc;
    String defaultFp = RuntimeConfigService.fingerprint(new RuntimeConfig());

    @BeforeEach void setUp() { svc = new RuntimeConfigService(new RuntimeConfigStore(home)); }

    private static Map<String, Object> m(Object... kv) {
        Map<String, Object> r = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) r.put((String) kv[i], kv[i + 1]);
        return r;
    }

    @Test void maskingNeverLeaksSecrets() {
        svc.save("cache", m("mode", "redis", "host", "r.test", "password", "s3cret-cache"), 0);
        svc.save("job", m("mode", "xxl", "adminAddresses", "http://x.test/job", "adminPassword", "s3cret-admin", "accessToken", "s3cret-token"), 0);
        svc.save("storage", m("secretKey", "s3cret-sk", "accessKey", "ak-public"), 0);
        svc.save("db", m("host", "db.test", "password", "s3cret-db"), 0);
        String json;
        try { json = RuntimeConfigStore.MAPPER.writeValueAsString(svc.masked(svc.current())); } catch (Exception e) { throw new RuntimeException(e); }
        assertFalse(json.contains("s3cret"), json);
        assertTrue(json.contains("******"));
        @SuppressWarnings("unchecked") Map<String, Object> cache = (Map<String, Object>) svc.masked(svc.current()).get("cache");
        assertEquals("******", cache.get("password"));
        assertEquals(Boolean.TRUE, ((Map<?, ?>) cache.get("configured")).get("password"));
    }

    @Test void maskPlaceholderAndMissingFieldMeanUnchanged_emptyClears() {
        svc.save("cache", m("mode", "redis", "host", "r.test", "password", "pw1"), 0);
        svc.save("cache", m("password", "******", "port", "6380"), 0);   // 占位符 + 数字字符串
        assertEquals("pw1", svc.current().cache.password);
        assertEquals(6380, svc.current().cache.port);
        assertEquals("r.test", svc.current().cache.host);                 // 缺省字段不变
        svc.save("cache", m("password", "pw2"), 0);
        assertEquals("pw2", svc.current().cache.password);
        svc.save("cache", m("password", ""), 0);
        assertNull(svc.current().cache.password);
    }

    @Test void dbAndStorageModesCannotBeSwitched() {
        var e1 = assertThrows(RuntimeConfigException.class, () -> svc.save("db", m("mode", "mysql", "host", "db.test"), 0));
        assertTrue(e1.getMessage().contains("迁移向导"));
        var e2 = assertThrows(RuntimeConfigException.class, () -> svc.save("storage", m("mode", "minio", "endpoint", "http://m.test"), 0));
        assertTrue(e2.getMessage().contains("迁移向导"));
        // 仍可只保存连接信息
        svc.save("db", m("host", "db.test", "port", 3307, "username", "app"), 0);
        svc.save("storage", m("endpoint", "http://m.test:9000", "bucketPrefix", "cf"), 0);
        assertEquals("sqlite", svc.current().db.mode);
        assertEquals("local", svc.current().storage.mode);
        assertEquals("db.test", svc.current().db.host);
        assertEquals(3307, svc.current().db.port);
        assertEquals("cf", svc.current().storage.bucketPrefix);
    }

    @Test void cutoverAndRevertChangeDataModesOnlyThroughWizardApi() {
        svc.save("db", m("host", "db.test", "port", 3307, "username", "app", "password", "pw1"), 0);
        svc.save("storage", m("endpoint", "http://m.test:9000", "accessKey", "ak", "secretKey", "sk1", "bucketPrefix", "cf"), 0);
        String before = RuntimeConfigService.fingerprint(svc.current());
        RuntimeConfig c = svc.cutover(true, true);
        assertEquals("mysql", c.db.mode);
        assertEquals("minio", c.storage.mode);
        assertNotNull(c.previous);
        assertEquals("sqlite", c.previous.db.mode, "previous 是切换前的配置");
        assertNotEquals(before, RuntimeConfigService.fingerprint(c), "切换后指纹变化 → 设置页显示待重启");
        // 模式已是 mysql 时，保存连接信息（模式不变）允许
        svc.save("db", m("host", "db2.test"), 0);
        assertEquals("mysql", svc.current().db.mode);
        // 「还原上一份快照」不能把数据模式悄悄改回去
        svc.save("cache", m("mode", "redis", "host", "r.test"), 0);
        svc.apply("x");
        RuntimeConfig r = svc.rollback("previous", "y");
        assertEquals("mysql", r.db.mode);
        assertEquals("minio", r.storage.mode);
        RuntimeConfig back = svc.revertData(true, true);
        assertEquals("sqlite", back.db.mode);
        assertEquals("local", back.storage.mode);
        assertEquals("db2.test", back.db.host, "回滚保留连接信息");
    }

    @Test void mysqlAndMinioModesMapToSpringProperties() {
        svc.save("db", m("host", "db.test", "port", 3307, "username", "app", "password", "pw1"), 0);
        svc.save("storage", m("endpoint", "http://m.test:9000", "accessKey", "ak", "secretKey", "sk1", "bucketPrefix", "cf"), 0);
        assertTrue(RuntimeConfigProperties.toProperties(svc.current(), java.nio.file.Path.of("/tmp")).isEmpty(), "标准模式不覆盖任何属性");
        var p = RuntimeConfigProperties.toProperties(svc.cutover(true, true), java.nio.file.Path.of("/tmp"));
        assertEquals("mysql", p.get("callfans.db.mode"));
        assertEquals("db.test", p.get("callfans.db.mysql.host"));
        assertEquals("callfans-standard", p.get("callfans.db.mysql.database"));
        assertEquals("minio", p.get("callfans.storage.mode"));
        assertEquals("cf", p.get("callfans.storage.bucket-prefix"));
    }

    @Test void validationRejectsBadInput() {
        assertThrows(RuntimeConfigException.class, () -> svc.save("cache", m("mode", "redis", "host", ""), 0));
        assertThrows(RuntimeConfigException.class, () -> svc.save("job", m("mode", "xxl"), 0));
        assertThrows(RuntimeConfigException.class, () -> svc.save("cache", m("port", "abc"), 0));
        assertThrows(RuntimeConfigException.class, () -> svc.save("nope", m(), 0));
        // 校验失败不应落盘
        assertFalse(Files.exists(svc.store().file()));
    }

    @Test void jobWarningWhenLocalDynamicJobsExist() {
        var r = svc.save("job", m("mode", "xxl", "adminAddresses", "http://x.test/job"), 3);
        assertNotNull(r.warning());
        assertTrue(r.warning().contains("3"));
        assertEquals(r.warning(), svc.current().job.warning);
        var r2 = svc.save("job", m("mode", "local"), 3);
        assertNull(r2.warning());
        assertNull(svc.current().job.warning);
        assertNull(svc.save("job", m("mode", "xxl", "adminAddresses", "http://x.test/job"), 0).warning());
    }

    @Test void applyRequiresPendingChange() {
        assertThrows(RuntimeConfigException.class, () -> svc.apply(defaultFp));
        svc.save("cache", m("mode", "redis", "host", "r.test"), 0);
        assertDoesNotThrow(() -> svc.apply(defaultFp));
    }

    @Test void applyRecordsPreviousAndRollbackRestoresIt() {
        svc.save("cache", m("mode", "redis", "host", "r1.test", "password", "pw1"), 0);
        RuntimeConfig a = svc.apply(defaultFp);
        assertEquals("local", a.previous.cache.mode, "第一次切换前是标准模式");
        assertEquals("redis", a.lastApplied.cache.mode);
        assertNotNull(a.switchedAt);
        String fp1 = RuntimeConfigService.fingerprint(a);

        // 再改一个 redis 地址并应用：previous 应该是 r1 这份
        svc.save("cache", m("host", "r2.test"), 0);
        RuntimeConfig b = svc.apply(fp1);
        assertEquals("redis", b.previous.cache.mode);
        assertEquals("r1.test", b.previous.cache.host);
        assertEquals("pw1", b.previous.cache.password);
        assertEquals("r2.test", b.cache.host);
        String fp2 = RuntimeConfigService.fingerprint(b);

        RuntimeConfig r = svc.rollback("previous", fp2);
        assertEquals("r1.test", r.cache.host);
        assertNull(r.previous);
        assertEquals(RuntimeConfigService.fingerprint(r), RuntimeConfigService.fingerprint(r.lastApplied));
        // previous 没有时等同回到标准；已经是标准（指纹相同）时拒绝
        RuntimeConfig std = svc.rollback("previous", RuntimeConfigService.fingerprint(svc.current()));
        assertEquals("local", std.cache.mode);
        assertThrows(RuntimeConfigException.class, () -> svc.rollback("standard", RuntimeConfigService.fingerprint(svc.current())));
    }

    @Test void rollbackToStandardKeepsConnectionInfo() {
        svc.save("cache", m("mode", "redis", "host", "r1.test"), 0);
        svc.save("job", m("mode", "xxl", "adminAddresses", "http://x.test/job"), 0);
        svc.save("db", m("host", "db.test"), 0);
        RuntimeConfig a = svc.apply(defaultFp);
        RuntimeConfig r = svc.rollback("standard", RuntimeConfigService.fingerprint(a));
        assertEquals("local", r.cache.mode);
        assertEquals("local", r.job.mode);
        assertEquals("r1.test", r.cache.host);
        assertEquals("db.test", r.db.host);
        assertNotNull(r.previous);
        assertEquals(defaultFp, RuntimeConfigService.fingerprint(r));
    }

    @Test void fingerprintIgnoresConnectionInfoInLocalMode() {
        RuntimeConfig a = new RuntimeConfig(); a.cache.host = "ignored.test";
        assertEquals(defaultFp, RuntimeConfigService.fingerprint(a));
        a.cache.mode = "redis";
        assertNotEquals(defaultFp, RuntimeConfigService.fingerprint(a));
    }
}
