package cn.callfans.social.api.config.server.impl.dispatch.strategy.content;

import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ContentScheduleRegistry：幂等标记 / future 生命周期 / watcher / 取消清理 / 关闭。 */
class ContentScheduleRegistryTest {

    private ContentScheduleRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new ContentScheduleRegistry();
    }

    @AfterEach
    void tearDown() {
        registry.shutdown();
    }

    private static void awaitTrue(java.util.function.BooleanSupplier c) throws InterruptedException {
        for (int i = 0; i < 100 && !c.getAsBoolean(); i++) Thread.sleep(20);
    }

    @Test
    @DisplayName("幂等标记：首次 true，重复 false；unmark / cancelEvent 后可再次标记")
    void idempotentGuard() {
        assertTrue(registry.tryMarkScheduled(1L));
        assertFalse(registry.tryMarkScheduled(1L));
        assertTrue(registry.tryMarkScheduled(2L));
        registry.unmarkScheduled(1L);
        assertTrue(registry.tryMarkScheduled(1L));
        registry.cancelEvent(2L);
        assertTrue(registry.tryMarkScheduled(2L));
    }

    @Test
    @DisplayName("全部延迟任务执行完：future 列表自动释放（修复：原实现跑完后一直占内存直到 cancelForEvent）")
    void futuresReleasedWhenAllFired() throws Exception {
        ContentScheduleRegistry.EventSchedule s = registry.beginSchedule(1L, 3);
        CountDownLatch latch = new CountDownLatch(3);
        for (int i = 0; i < 3; i++) {
            registry.submit(s, () -> {
                try {
                    latch.countDown();
                } finally {
                    registry.fireDone(1L, s);
                }
            }, 0);
        }
        assertTrue(latch.await(2, TimeUnit.SECONDS));
        awaitTrue(() -> registry.trackedEventFutureCount() == 0);
        assertEquals(0, registry.trackedEventFutureCount());
    }

    @Test
    @DisplayName("还有未执行的延迟任务时不释放；cancelEvent 取消未到点任务并清理")
    void cancelEventCancelsPending() throws Exception {
        ContentScheduleRegistry.EventSchedule s = registry.beginSchedule(1L, 2);
        AtomicInteger ran = new AtomicInteger();
        registry.submit(s, () -> {
            ran.incrementAndGet();
            registry.fireDone(1L, s);
        }, 0);
        ScheduledFuture<?> far = registry.submit(s, ran::incrementAndGet, 60_000);
        awaitTrue(() -> ran.get() == 1);
        assertEquals(1, registry.trackedEventFutureCount()); // 第 2 个还没跑，不能释放
        registry.cancelEvent(1L);
        assertTrue(far.isCancelled());
        assertEquals(0, registry.trackedEventFutureCount());
        assertEquals(1, ran.get());
    }

    @Test
    @DisplayName("旧批次的 fireDone 不会误删新批次登记（cancel 后重新 schedule 的场景）")
    void staleFireDoneDoesNotRemoveNewSchedule() {
        ContentScheduleRegistry.EventSchedule old = registry.beginSchedule(1L, 1);
        ContentScheduleRegistry.EventSchedule fresh = registry.beginSchedule(1L, 1);
        registry.fireDone(1L, old);
        assertEquals(1, registry.trackedEventFutureCount());
        registry.fireDone(1L, fresh);
        assertEquals(0, registry.trackedEventFutureCount());
    }

    @Test
    @DisplayName("续派 watcher：重复注册会取消旧的；removeWatcher 取出；cancelEvent 取消")
    void watcherLifecycle() {
        registry.registerWatcher(1L, () -> {
        }, 3600);
        ScheduledFuture<?> first = registry.removeWatcher(1L);
        assertNotNull(first);
        assertNull(registry.removeWatcher(1L));
        registry.registerWatcher(1L, () -> {
        }, 3600);
        registry.registerWatcher(1L, () -> {
        }, 3600);
        ScheduledFuture<?> second = registry.removeWatcher(1L);
        assertNotNull(second);
        registry.registerWatcher(2L, () -> {
        }, 3600);
        ScheduledFuture<?> w2 = registry.removeWatcher(2L);
        registry.registerWatcher(2L, () -> {
        }, 3600);
        registry.cancelEvent(2L);
        assertNull(registry.removeWatcher(2L));
        w2.cancel(false);
        second.cancel(false);
    }

    @Test
    @DisplayName("cancelEvent 清理目标 / 已派计数 / 虚拟绑定")
    void cancelEventClearsCounters() {
        registry.setTarget(1L, 10);
        registry.dispatchedCounter(1L).incrementAndGet();
        registry.putVirtualDevices(1L, List.of(new DispatchTopicDevice()));
        assertEquals(10, registry.getTarget(1L));
        assertEquals(1, registry.peekDispatchedCounter(1L).get());
        assertNotNull(registry.getVirtualDevices(1L));
        registry.cancelEvent(1L);
        assertNull(registry.getTarget(1L));
        assertNull(registry.peekDispatchedCounter(1L));
        assertNull(registry.getVirtualDevices(1L));
        registry.cancelEvent(null); // 不抛异常
    }

    @Test
    @DisplayName("shutdown（@PreDestroy）后线程池关闭，不再接受新任务")
    void shutdownStopsScheduler() {
        registry.shutdown();
        ContentScheduleRegistry.EventSchedule s = registry.beginSchedule(1L, 1);
        assertThrows(RejectedExecutionException.class, () -> registry.submit(s, () -> {
        }, 0));
    }
}
