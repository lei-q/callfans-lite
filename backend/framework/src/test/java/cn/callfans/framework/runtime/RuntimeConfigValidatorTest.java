package cn.callfans.framework.runtime;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RuntimeConfigValidatorTest {
    private static RuntimeConfig.Cache redis(String host, Integer port) {
        var c = new RuntimeConfig.Cache(); c.mode = "redis"; c.host = host; c.port = port; return c;
    }
    private static RuntimeConfig.Job xxl(String addr) {
        var j = new RuntimeConfig.Job(); j.mode = "xxl"; j.adminAddresses = addr; return j;
    }
    private static void bad(Runnable r) { assertThrows(RuntimeConfigException.class, r::run); }

    @Test void redisHostPort() {
        assertDoesNotThrow(() -> RuntimeConfigValidator.cache(redis("10.0.0.5", 6379)));
        assertDoesNotThrow(() -> RuntimeConfigValidator.cache(redis("cache.internal.test", 6380)));
        assertDoesNotThrow(() -> RuntimeConfigValidator.cache(redis("[::1]", 6379)));
        bad(() -> RuntimeConfigValidator.cache(redis("", 6379)));               // redis 模式必须有 host
        bad(() -> RuntimeConfigValidator.cache(redis("redis://h:6379", 6379)));  // 不接受协议
        bad(() -> RuntimeConfigValidator.cache(redis("user@host", 6379)));
        bad(() -> RuntimeConfigValidator.cache(redis("host:6379", 6379)));
        bad(() -> RuntimeConfigValidator.cache(redis("h", 0)));
        bad(() -> RuntimeConfigValidator.cache(redis("h", 65536)));
        bad(() -> RuntimeConfigValidator.cache(redis("h\nport 1", 6379)));      // 换行注入
        var c = redis("h", 6379); c.password = "a\r\nCONFIG SET x"; bad(() -> RuntimeConfigValidator.cache(c));
        var d = redis("h", 6379); d.database = 256; bad(() -> RuntimeConfigValidator.cache(d));
        var e = new RuntimeConfig.Cache(); e.mode = "memcached"; bad(() -> RuntimeConfigValidator.cache(e));
    }

    @Test void localCacheNeedsNoHost() {
        assertDoesNotThrow(() -> RuntimeConfigValidator.cache(new RuntimeConfig.Cache()));
    }

    @Test void xxlAddresses() {
        assertDoesNotThrow(() -> RuntimeConfigValidator.job(xxl("http://10.0.0.1:8080/xxl-job-admin")));
        assertDoesNotThrow(() -> RuntimeConfigValidator.job(xxl("https://a.test/job-admin/,http://b.test:8181/job-admin/")));
        bad(() -> RuntimeConfigValidator.job(xxl("")));                          // xxl 模式必须有地址
        bad(() -> RuntimeConfigValidator.job(xxl("ftp://a.test/")));
        bad(() -> RuntimeConfigValidator.job(xxl("file:///etc/passwd")));
        bad(() -> RuntimeConfigValidator.job(xxl("javascript:alert(1)")));
        bad(() -> RuntimeConfigValidator.job(xxl("http://user:pw@a.test/")));    // 地址里不能带账号密码
        bad(() -> RuntimeConfigValidator.job(xxl("http://a.test:99999/")));
        bad(() -> RuntimeConfigValidator.job(xxl("http://a.test/\nX: y")));
        bad(() -> RuntimeConfigValidator.job(xxl("a.test:8080")));
        var j = xxl("http://a.test/"); j.appname = "bad name!"; bad(() -> RuntimeConfigValidator.job(j));
        var k = xxl("http://a.test/"); k.executorPort = 70000; bad(() -> RuntimeConfigValidator.job(k));
    }

    @Test void storageAndDb() {
        var s = new RuntimeConfig.Storage(); s.endpoint = "http://minio.test:9000"; s.bucketPrefix = "callfans";
        assertDoesNotThrow(() -> RuntimeConfigValidator.storage(s));
        s.endpoint = "ftp://x"; bad(() -> RuntimeConfigValidator.storage(s));
        s.endpoint = "http://minio.test:9000"; s.bucketPrefix = "Bad_Prefix"; bad(() -> RuntimeConfigValidator.storage(s));
        var d = new RuntimeConfig.Db(); d.host = "db.test"; d.port = 3306;
        assertDoesNotThrow(() -> RuntimeConfigValidator.db(d));
        d.host = "jdbc:mysql://db.test"; bad(() -> RuntimeConfigValidator.db(d));
        d.host = "db.test"; d.dbNames.put("rx", "a;drop"); bad(() -> RuntimeConfigValidator.db(d));
    }
}
