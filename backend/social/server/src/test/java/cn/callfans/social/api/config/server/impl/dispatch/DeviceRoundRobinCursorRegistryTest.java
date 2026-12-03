package cn.callfans.social.api.config.server.impl.dispatch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DeviceRoundRobinCursorRegistryTest {

    @Test
    @DisplayName("记录/读取游标；按 项目+事件 隔离；null 入参被忽略")
    void recordAndRead() {
        DeviceRoundRobinCursorRegistry r = new DeviceRoundRobinCursorRegistry();
        String k1 = DeviceRoundRobinCursorRegistry.key(1L, 7L);
        String k2 = DeviceRoundRobinCursorRegistry.key(1L, 8L);
        assertNull(r.last(k1));
        r.record(k1, "5");
        r.record(k2, "9");
        r.record(k1, null);
        r.record(null, "1");
        assertEquals("5", r.last(k1));
        assertEquals("9", r.last(k2));
        assertEquals(2, r.size());
    }

    @Test
    @DisplayName("clearEvent：清掉该事件游标，不影响其它事件，也不会误清 id 后缀相同的其它事件（17 vs 7）")
    void clearEvent() {
        DeviceRoundRobinCursorRegistry r = new DeviceRoundRobinCursorRegistry();
        r.record(DeviceRoundRobinCursorRegistry.key(1L, 7L), "5");
        r.record(DeviceRoundRobinCursorRegistry.key(1L, 17L), "6");
        r.clearEvent(7L);
        assertNull(r.last(DeviceRoundRobinCursorRegistry.key(1L, 7L)));
        assertEquals("6", r.last(DeviceRoundRobinCursorRegistry.key(1L, 17L)));
        r.clearEvent(null);
        assertEquals(1, r.size());
    }

    @Test
    @DisplayName("24 小时过期：读取时视为无游标，写入时摊销清理过期条目")
    void expiry() {
        AtomicLong now = new AtomicLong(1_000);
        long day = 24L * 3600 * 1000;
        DeviceRoundRobinCursorRegistry r = new DeviceRoundRobinCursorRegistry(now::get, day, 10_000);
        r.record("1:1", "5");
        r.record("1:2", "6");
        now.addAndGet(day - 1);
        assertEquals("5", r.last("1:1"));
        now.addAndGet(2); // 刚过 24h
        assertNull(r.last("1:1"));
        // 过期条目在下一次 record（超过清理间隔）时被摊销清理，只剩新写入的
        r.record("1:3", "7");
        assertEquals(1, r.size());
        assertEquals("7", r.last("1:3"));
    }
}
