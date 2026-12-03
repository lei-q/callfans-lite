package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.dispatch.model.behavior.OperationFrequencyConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class DeviceCooldownRegistryTest {

    private static OperationFrequencyConfig freq(Integer sec) {
        OperationFrequencyConfig f = new OperationFrequencyConfig();
        f.setMinIntervalSeconds(sec);
        return f;
    }

    @Test
    @DisplayName("间隔内被挡，到点放行；未记录的设备放行")
    void cooldownWindow() {
        AtomicLong now = new AtomicLong(1_000_000);
        DeviceCooldownRegistry r = new DeviceCooldownRegistry(now::get, 86_400_000L, 600_000L);
        r.record(List.of("1"));
        now.addAndGet(99_999);
        assertEquals(List.of("2"), r.filterCoolingDown(List.of("1", "2"), freq(100)));
        now.addAndGet(1);
        assertEquals(List.of("1", "2"), r.filterCoolingDown(List.of("1", "2"), freq(100)));
    }

    @Test
    @DisplayName("freq 为空/无间隔/入参为空：原样返回同一实例")
    void passThrough() {
        DeviceCooldownRegistry r = new DeviceCooldownRegistry();
        List<String> in = List.of("1");
        assertSame(in, r.filterCoolingDown(in, null));
        assertSame(in, r.filterCoolingDown(in, freq(null)));
        List<String> empty = List.of();
        assertSame(empty, r.filterCoolingDown(empty, freq(10)));
    }

    @Test
    @DisplayName("过期清理：超过保留时长的条目在后续 record 时被摊销清掉，且不影响未过期条目")
    void purgesExpired() {
        AtomicLong now = new AtomicLong(0);
        DeviceCooldownRegistry r = new DeviceCooldownRegistry(now::get, 1_000L, 100L);
        r.record(List.of("old"));
        now.addAndGet(500);
        r.record(List.of("mid"));
        assertEquals(2, r.size());
        now.addAndGet(700); // old 已 1200ms 过期，mid 700ms 未过期
        r.record(List.of("new"));
        assertEquals(2, r.size());
        assertEquals(List.of("old"), r.filterCoolingDown(List.of("old", "mid"), freq(1)));
    }

    @Test
    @DisplayName("清理节流：距上次清理不足间隔时不扫描")
    void purgeThrottled() {
        AtomicLong now = new AtomicLong(0);
        DeviceCooldownRegistry r = new DeviceCooldownRegistry(now::get, 10L, 1_000_000L);
        r.record(List.of("a"));
        now.addAndGet(500);
        r.record(List.of("b"));
        assertEquals(2, r.size());
    }
}
