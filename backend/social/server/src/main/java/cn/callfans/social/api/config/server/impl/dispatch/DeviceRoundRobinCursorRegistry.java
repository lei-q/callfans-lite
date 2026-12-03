package cn.callfans.social.api.config.server.impl.dispatch;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * 进程内「轮转（ROUND_ROBIN）游标」：记录某个 项目+事件 上一次轮转最后选中的设备 ID。
 * <p>
 * 限制：只存在于内存，应用重启后游标丢失、轮转从候选里 ID 最小的设备重新开始；多实例间不共享。
 * 清理：事件结束时由调用方 {@link #clearEvent(Long)}；兜底在 {@link #record} 时摊销清理超过
 * {@link DispatchConstants#DEVICE_COOLDOWN_RETENTION_MS}（24 小时）未更新的条目。
 */
class DeviceRoundRobinCursorRegistry {

    private record Cursor(String lastDeviceId, long updatedMs) {
    }

    private final ConcurrentHashMap<String, Cursor> cursors = new ConcurrentHashMap<>();
    private final LongSupplier clock;
    private final long retentionMs;
    private final long purgeIntervalMs;
    private volatile long lastPurgeMs;

    DeviceRoundRobinCursorRegistry() {
        this(System::currentTimeMillis,
                DispatchConstants.DEVICE_COOLDOWN_RETENTION_MS,
                DispatchConstants.DEVICE_COOLDOWN_PURGE_INTERVAL_MS);
    }

    DeviceRoundRobinCursorRegistry(LongSupplier clock, long retentionMs, long purgeIntervalMs) {
        this.clock = clock;
        this.retentionMs = retentionMs;
        this.purgeIntervalMs = purgeIntervalMs;
        this.lastPurgeMs = clock.getAsLong();
    }

    static String key(Long projectId, Long eventId) {
        return projectId + ":" + eventId;
    }

    /** 上一次最后选中的设备 ID；没有游标 / 已过期返回 null（从头开始）。 */
    String last(String key) {
        Cursor c = cursors.get(key);
        if (c == null) return null;
        if (clock.getAsLong() - c.updatedMs > retentionMs) {
            cursors.remove(key, c);
            return null;
        }
        return c.lastDeviceId;
    }

    void record(String key, String lastDeviceId) {
        if (key == null || lastDeviceId == null) return;
        long now = clock.getAsLong();
        cursors.put(key, new Cursor(lastDeviceId, now));
        purgeExpired(now);
    }

    /** 事件结束：清掉该事件（任意项目下）的游标。 */
    void clearEvent(Long eventId) {
        if (eventId == null) return;
        String suffix = ":" + eventId;
        cursors.keySet().removeIf(k -> k.endsWith(suffix));
    }

    int size() {
        return cursors.size();
    }

    private void purgeExpired(long now) {
        if (now - lastPurgeMs < purgeIntervalMs) return;
        lastPurgeMs = now;
        cursors.values().removeIf(c -> now - c.updatedMs > retentionMs);
    }
}
