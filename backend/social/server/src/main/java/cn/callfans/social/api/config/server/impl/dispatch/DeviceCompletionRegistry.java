package cn.callfans.social.api.config.server.impl.dispatch;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 主事件执行(SHAPE/LINEAR/PULSE/IMMEDIATELY)与水位入口 {@link EventExecutionService} 的"等待设备执行完成" 协作点。
 * register(eventId) 由 listener 端 SyncTaskStatusListen 推 {@link #onDeviceCompleted(Long)} 完成对应 future,
 * 主路径分配结束后 register、10 分钟兜底由 EventExecutionService.registerMainPathWait 自行 schedule 完成,
 * 不再依赖本类 {@link #forceComplete(Long)}。
 * <p>
 * 状态规模:活跃条目数等于"在飞事件数"(< 飞完);{@link #onDeviceCompleted(Long)} 会 remove,无界增长被旁路;
 * 10 分钟兜底是异常情况下唯一的清账路径。
 */
@Slf4j
@Component
public class DeviceCompletionRegistry {

    private final Map<Long, CompletableFuture<Void>> futures = new ConcurrentHashMap<>();

    public CompletableFuture<Void> register(Long eventId) {
        // ★ 防御：水位入口会传入"虚拟 eventId"（{@code -projectId}）,
        //   取不到真实事件时 {@code executeWaterLevelEntry} 会构造一个 id 为 null 的 stub
        //   并继续走到 {@link EventExecutionService#waitForDeviceCompletion} →
        //   本方法。ConcurrentHashMap 不允许 null key,过去会抛 NPE。
        //   这里对 null eventId 直接返回一个已完成的 future,让调用方"立刻返回",
        //   不会卡住主流程,也不会进入 map（不会产生野条目）。
        if (eventId == null) {
            log.debug("DeviceCompletionRegistry.register 跳过: eventId 为空, 直接返回已完成的 future");
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> future = new CompletableFuture<>();
        futures.put(eventId, future);
        return future;
    }

    public void onDeviceCompleted(Long eventId) {
        if (eventId == null) {
            return;
        }
        CompletableFuture<Void> future = futures.remove(eventId);
        if (future != null) {
            future.complete(null);
        }
    }

    /**
     * 强制把对应 future 标异常完成(原语义:超时后 waitForDeviceCompletion 取消等)。
     * 当前调用方为 0 —— EventExecutionService 的兜底改走 {@code exitScheduler.schedule(... onDeviceCompleted)},
     * 直接正常完成而非异常。
     *
     * @deprecated since 2026-08-07; 留作下一轮删除。
     */
    @Deprecated(since = "2026-08-07", forRemoval = true)
    public void forceComplete(Long eventId) {
        CompletableFuture<Void> future = futures.remove(eventId);
        if (future != null) {
            future.completeExceptionally(new RuntimeException("设备执行等待超时"));
        }
    }

    /**
     * 是否在等对应事件 —— 全仓当前零调用方。
     *
     * @deprecated since 2026-08-07; 留作下一轮删除。
     */
    @Deprecated(since = "2026-08-07", forRemoval = true)
    public boolean isWaiting(Long eventId) {
        return futures.containsKey(eventId);
    }
}
