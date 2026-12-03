package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.dispatch.model.behavior.OperationFrequencyConfig;
import cn.hutool.core.collection.CollUtil;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 进程内「设备最近一次被分配时间」冷却记录。
 * <p>
 * 作为 DB 查询（任务 finishTime / triggerTime）之外的最后一道防线，严格防止单台操作频率间隔内重复分配。
 * 过滤语义与原 {@code DeviceAssignmentService.filterByLocalCache / recordLocalAssignTime} 完全一致
 * （按 {@code minIntervalSeconds} 原值比较，不含抖动）。
 * <p>
 * 与原实现的唯一差别：原 Map 只增不删，这里在 {@link #record} 时摊销清理超过保留时长
 * （{@link DispatchConstants#DEVICE_COOLDOWN_RETENTION_MS}，24 小时）的条目。保留时长远大于任何现实的
 * 间隔（HIGH 5s / LOW 180s / 自定义亦为秒级），因此被清理的条目本来就不会再命中过滤，语义不变。
 */
@Slf4j
class DeviceCooldownRegistry {

    private final ConcurrentHashMap<String, Long> lastAssignMs = new ConcurrentHashMap<>();
    private final LongSupplier clock;
    private final long retentionMs;
    private final long purgeIntervalMs;
    private volatile long lastPurgeMs;

    DeviceCooldownRegistry() {
        this(System::currentTimeMillis,
                DispatchConstants.DEVICE_COOLDOWN_RETENTION_MS,
                DispatchConstants.DEVICE_COOLDOWN_PURGE_INTERVAL_MS);
    }

    DeviceCooldownRegistry(LongSupplier clock, long retentionMs, long purgeIntervalMs) {
        this.clock = clock;
        this.retentionMs = retentionMs;
        this.purgeIntervalMs = purgeIntervalMs;
        this.lastPurgeMs = clock.getAsLong();
    }

    /** 剔除仍在冷却内的设备；freq 未配置间隔或入参为空时原样返回入参。 */
    List<String> filterCoolingDown(List<String> deviceIds, OperationFrequencyConfig freq) {
        if (freq == null || freq.getMinIntervalSeconds() == null || CollUtil.isEmpty(deviceIds)) {
            return deviceIds;
        }
        long now = clock.getAsLong();
        long minIntervalMs = freq.getMinIntervalSeconds() * 1000L;
        List<String> filtered = new ArrayList<>();
        for (String did : deviceIds) {
            Long last = lastAssignMs.get(did);
            if (last == null || (now - last) >= minIntervalMs) {
                filtered.add(did);
            }
        }
        if (filtered.size() < deviceIds.size()) {
            log.info("本地缓存频率过滤: 候选{}台, 剔除{}台, 剩余{}台, interval={}s",
                    deviceIds.size(), deviceIds.size() - filtered.size(), filtered.size(), freq.getMinIntervalSeconds());
        }
        return filtered;
    }

    /** 记录这些设备刚被分配。 */
    void record(Collection<String> deviceIds) {
        if (CollUtil.isEmpty(deviceIds)) return;
        long now = clock.getAsLong();
        for (String did : deviceIds) {
            lastAssignMs.put(did, now);
        }
        purgeExpired(now);
    }

    int size() {
        return lastAssignMs.size();
    }

    private void purgeExpired(long now) {
        if (now - lastPurgeMs < purgeIntervalMs) return;
        lastPurgeMs = now;
        int before = lastAssignMs.size();
        lastAssignMs.values().removeIf(last -> now - last > retentionMs);
        int removed = before - lastAssignMs.size();
        if (removed > 0) {
            log.debug("设备冷却缓存过期清理: 移除{}条, 剩余{}条", removed, lastAssignMs.size());
        }
    }
}
