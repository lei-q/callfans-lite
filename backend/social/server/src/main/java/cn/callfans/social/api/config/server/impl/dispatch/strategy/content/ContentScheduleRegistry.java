package cn.callfans.social.api.config.server.impl.dispatch.strategy.content;

import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 内容策略调度的「进程内状态」登记处：节奏线程池、延迟任务 future、续派 watcher、
 * 幂等标记、派单目标/已派计数、虚拟设备绑定。
 * <p>
 * 全部是内存态，进程重启即丢；生命周期由本类统一管理：
 * <ul>
 *     <li>{@link #cancelEvent}：事件终止/暂停时一次性取消并清理该事件的全部登记；</li>
 *     <li>{@link #fireDone}：某事件的延迟任务全部执行完毕后，自动释放 future 列表（原实现只在
 *         {@code cancelForEvent} 时清理，正常跑完的事件会一直持有已完成的 future 及其闭包）；</li>
 *     <li>{@link #shutdown}：{@code @PreDestroy} 优雅关闭线程池。</li>
 * </ul>
 * 不改变调度语义：幂等标记、目标计数、虚拟绑定的读写时机与原 ContentScheduleService 一致。
 */
@Slf4j
@Component
public class ContentScheduleRegistry {

    /** 一次 schedule 提交的延迟任务集合；{@code pending} 归零时整体释放。 */
    static final class EventSchedule {
        private final List<ScheduledFuture<?>> futures;
        private final AtomicInteger pending;

        EventSchedule(int expected) {
            this.futures = Collections.synchronizedList(new ArrayList<>(Math.max(expected, 0)));
            this.pending = new AtomicInteger(expected);
        }
    }

    /**
     * 节奏分发专用线程池（独立于 eventExecutionExecutor）。
     * 用途：把 FirePlan 按 delaySeconds 延迟派发 + 续派 watcher；4 线程足够支持多事件并行。
     */
    private final ScheduledExecutorService rhythmScheduler =
            Executors.newScheduledThreadPool(4, r -> {
                Thread t = new Thread(r, "content-rhythm-scheduler");
                t.setDaemon(true);
                return t;
            });

    /** 节奏派发幂等保护：同一 eventId 已 schedule 后再次调用直接放弃。 */
    private final ConcurrentHashMap<Long, AtomicBoolean> scheduledEvents = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, EventSchedule> eventFutures = new ConcurrentHashMap<>();
    /** 事件期望派单总数（Σ topic_content_quantity）。 */
    private final ConcurrentHashMap<Long, Integer> eventTargetFireCount = new ConcurrentHashMap<>();
    /** 事件实际已 fire 的派单数。 */
    private final ConcurrentHashMap<Long, AtomicInteger> eventDispatchedCount = new ConcurrentHashMap<>();
    /** 续派 watcher（key = eventId）。 */
    private final ConcurrentHashMap<Long, ScheduledFuture<?>> continuationWatchers = new ConcurrentHashMap<>();
    /** 事件「连续未派出」计数：派出一次清零，未派出一次 +1（续派 watcher 据此自行退出）。 */
    private final ConcurrentHashMap<Long, AtomicInteger> consecutiveMisses = new ConcurrentHashMap<>();
    /** 虚拟设备绑定（话题未选设备 + 按 totalDevices 随机分配的场景）。 */
    private final ConcurrentHashMap<Long, List<DispatchTopicDevice>> virtualTopicDevices = new ConcurrentHashMap<>();

    // ------------------------------------------------------------------ 幂等标记

    /** 首次标记返回 true；已标记过返回 false（调用方应放弃本次 schedule）。 */
    public boolean tryMarkScheduled(Long eventId) {
        AtomicBoolean guard = scheduledEvents.computeIfAbsent(eventId, id -> new AtomicBoolean(false));
        return guard.compareAndSet(false, true);
    }

    public void unmarkScheduled(Long eventId) {
        scheduledEvents.remove(eventId);
    }

    // ------------------------------------------------------------------ 延迟任务

    /** 开始登记一次 schedule 的延迟任务（覆盖该事件上一批登记，与原 put 语义一致）。 */
    EventSchedule beginSchedule(Long eventId, int expected) {
        EventSchedule s = new EventSchedule(expected);
        eventFutures.put(eventId, s);
        return s;
    }

    /** 提交一个延迟任务并登记其 future。 */
    ScheduledFuture<?> submit(EventSchedule schedule, Runnable task, long delayMs) {
        ScheduledFuture<?> f = rhythmScheduler.schedule(task, delayMs, TimeUnit.MILLISECONDS);
        schedule.futures.add(f);
        return f;
    }

    /** 一个延迟任务结束（含提交失败 / 提前 return）；全部结束后释放 future 列表。 */
    void fireDone(Long eventId, EventSchedule schedule) {
        if (schedule.pending.decrementAndGet() <= 0) {
            eventFutures.remove(eventId, schedule);
        }
    }

    /** 当前仍登记着 future 的事件数（测试 / 观测用）。 */
    int trackedEventFutureCount() {
        return eventFutures.size();
    }

    // ------------------------------------------------------------------ 续派 watcher

    /** 注册续派 watcher；同一事件已有 watcher 时先取消（幂等）。 */
    public void registerWatcher(Long eventId, Runnable task, long intervalSeconds) {
        ScheduledFuture<?> prev = continuationWatchers.remove(eventId);
        if (prev != null && !prev.isDone()) {
            prev.cancel(false);
        }
        ScheduledFuture<?> watcher = rhythmScheduler.scheduleAtFixedRate(
                task, intervalSeconds, intervalSeconds, TimeUnit.SECONDS);
        continuationWatchers.put(eventId, watcher);
    }

    /** 取出并返回 watcher（不取消）；无则 null。 */
    public ScheduledFuture<?> removeWatcher(Long eventId) {
        return continuationWatchers.remove(eventId);
    }

    // ------------------------------------------------------------------ 派单计数

    public void setTarget(Long eventId, int target) {
        eventTargetFireCount.put(eventId, target);
    }

    public Integer getTarget(Long eventId) {
        return eventTargetFireCount.get(eventId);
    }

    /** 取（必要时创建）已派单计数器。 */
    public AtomicInteger dispatchedCounter(Long eventId) {
        return eventDispatchedCount.computeIfAbsent(eventId, id -> new AtomicInteger(0));
    }

    /** 仅读取已派单计数器（不创建）。 */
    public AtomicInteger peekDispatchedCounter(Long eventId) {
        return eventDispatchedCount.get(eventId);
    }

    // ------------------------------------------------------------------ 连续未派出

    /** 一次 fire 成功派出：连续未派出计数清零。 */
    public void recordFireSuccess(Long eventId) {
        if (eventId != null) consecutiveMisses.remove(eventId);
    }

    /** 一次 fire 未派出（返回 null / 异常）：计数 +1，返回新值。 */
    public int recordFireMiss(Long eventId) {
        if (eventId == null) return 0;
        return consecutiveMisses.computeIfAbsent(eventId, id -> new AtomicInteger(0)).incrementAndGet();
    }

    /** 当前连续未派出次数（无记录为 0）。 */
    public int consecutiveMisses(Long eventId) {
        AtomicInteger c = eventId == null ? null : consecutiveMisses.get(eventId);
        return c == null ? 0 : c.get();
    }

    // ------------------------------------------------------------------ 虚拟绑定

    public void putVirtualDevices(Long eventId, List<DispatchTopicDevice> devices) {
        virtualTopicDevices.put(eventId, devices);
    }

    public List<DispatchTopicDevice> getVirtualDevices(Long eventId) {
        return virtualTopicDevices.get(eventId);
    }

    // ------------------------------------------------------------------ 生命周期

    /**
     * 该事件在内存里是否登记过派发计划状态（幂等标记 / 延迟任务 / 目标与已派计数 / watcher / 虚拟绑定 任一存在）。
     * 事件被编辑后据此判断是否需要 {@link #cancelEvent} 清理旧计划。
     */
    public boolean hasEventState(Long eventId) {
        return eventId != null
                && (scheduledEvents.containsKey(eventId)
                || eventFutures.containsKey(eventId)
                || eventTargetFireCount.containsKey(eventId)
                || eventDispatchedCount.containsKey(eventId)
                || continuationWatchers.containsKey(eventId)
                || virtualTopicDevices.containsKey(eventId));
    }

    /**
     * 取消某事件下所有未到点的延迟任务与续派 watcher，清理该事件的全部登记（含幂等标记，
     * 使暂停后恢复能重新 schedule）。
     */
    public void cancelEvent(Long eventId) {
        if (eventId == null) return;
        EventSchedule s = eventFutures.remove(eventId);
        if (s != null) {
            int cancelled = 0;
            List<ScheduledFuture<?>> snapshot;
            synchronized (s.futures) {
                snapshot = new ArrayList<>(s.futures);
            }
            for (ScheduledFuture<?> f : snapshot) {
                if (f != null && !f.isDone() && f.cancel(false)) {
                    cancelled++;
                }
            }
            log.info("节奏调度取消, eventId={}, total={}, cancelled={}", eventId, snapshot.size(), cancelled);
        }
        ScheduledFuture<?> watcher = continuationWatchers.remove(eventId);
        if (watcher != null && !watcher.isDone()) {
            watcher.cancel(false);
            log.info("续派 watcher 已取消, eventId={}", eventId);
        }
        virtualTopicDevices.remove(eventId);
        scheduledEvents.remove(eventId);
        eventTargetFireCount.remove(eventId);
        eventDispatchedCount.remove(eventId);
        consecutiveMisses.remove(eventId);
    }

    @PreDestroy
    public void shutdown() {
        rhythmScheduler.shutdown();
        try {
            if (!rhythmScheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                rhythmScheduler.shutdownNow();
            }
        } catch (InterruptedException ie) {
            rhythmScheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
