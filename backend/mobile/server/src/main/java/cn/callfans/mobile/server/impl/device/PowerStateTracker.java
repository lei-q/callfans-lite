package cn.callfans.mobile.server.impl.device;

import cn.callfans.framework.cache.RedisUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 设备开关机"进行中"状态登记（中间态）。
 * <p>
 * 背景：AIBOX 容器冷启动慢，start/stop 接口可能阻塞数十秒，期间 DB 里的
 * {@code mobile_device.device_status} 仍是操作前的旧值（OFFLINE/ONLINE）。
 * 前端拿不到"正在开机"这个事实，只能一直显示投屏加载中，用户无法判断
 * 盒子是否真的响应了 —— 于是反复点击，进一步加重盒子负担。
 * <p>
 * 本组件只在 Redis 里记一条短 TTL 的进度标记：
 * <pre>
 * mobile:power:{deviceId} = "STARTING|STOPPING:{startMillis}"
 * </pre>
 * 由 {@code GET /social/device/power-status} 读取并叠加到设备状态上，
 * 让前端可以显示"开机中 12s"，而不是无限转圈。
 * <p>
 * 约束：
 * <ul>
 *     <li>中间态只用于展示，任何 Redis 异常都不得影响开关机主流程（全部吞掉只 warn）</li>
 *     <li>开关机结束时（无论成功失败）必须 {@link #clear(Long)}，避免脏进度</li>
 *     <li>不写 DB：不新增 device_status 枚举值，避免影响所有读取该字段的既有逻辑</li>
 * </ul>
 */
@Slf4j
@Component
public class PowerStateTracker {

    /** 开机进行中 */
    public static final String PHASE_STARTING = "STARTING";
    /** 关机进行中 */
    public static final String PHASE_STOPPING = "STOPPING";

    private static final String KEY_PREFIX = "mobile:power:";
    /** 覆盖"最长开机耗时"（start readTimeout 120s + 认领轮询 90s），到点自动过期兜底 */
    private static final long TTL_SECONDS = 600L;
    private static final char SEPARATOR = ':';

    @Resource
    private RedisUtil redisUtil;

    public void markStarting(Long deviceId) {
        mark(deviceId, PHASE_STARTING);
    }

    public void markStopping(Long deviceId) {
        mark(deviceId, PHASE_STOPPING);
    }

    private void mark(Long deviceId, String phase) {
        if (deviceId == null) {
            return;
        }
        try {
            redisUtil.set(KEY_PREFIX + deviceId, phase + SEPARATOR + System.currentTimeMillis(), TTL_SECONDS);
        } catch (Exception e) {
            // 中间态仅用于前端展示，Redis 抖动不能把开关机判失败
            log.warn("登记设备中间态失败(不影响开关机), deviceId={}, phase={}", deviceId, phase, e);
        }
    }

    /**
     * 清除中间态。必须在开关机流程结束时调用（成功或失败都要清）。
     */
    public void clear(Long deviceId) {
        if (deviceId == null) {
            return;
        }
        try {
            redisUtil.del(KEY_PREFIX + deviceId);
        } catch (Exception e) {
            log.warn("清理设备中间态失败, deviceId={}", deviceId, e);
        }
    }

    /**
     * @return 该设备当前是否有开关机进行中；无则 null
     */
    public Progress get(Long deviceId) {
        if (deviceId == null) {
            return null;
        }
        try {
            return parse(redisUtil.get(KEY_PREFIX + deviceId));
        } catch (Exception e) {
            log.warn("读取设备中间态失败, deviceId={}", deviceId, e);
            return null;
        }
    }

    private Progress parse(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        // 兼容 JSON 序列化把字符串包成 "STARTING:1699..." 的情况
        if (text.length() >= 2 && text.charAt(0) == '"' && text.charAt(text.length() - 1) == '"') {
            text = text.substring(1, text.length() - 1);
        }
        int idx = text.indexOf(SEPARATOR);
        if (idx <= 0) {
            return null;
        }
        String phase = text.substring(0, idx);
        if (!PHASE_STARTING.equals(phase) && !PHASE_STOPPING.equals(phase)) {
            return null;
        }
        try {
            return new Progress(phase, Long.parseLong(text.substring(idx + 1).trim()));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 一次开关机操作的进度快照。
     *
     * @param phase       见 {@link #PHASE_STARTING}/{@link #PHASE_STOPPING}
     * @param startMillis 操作开始时间戳（毫秒）
     */
    public record Progress(String phase, long startMillis) {

        /** 已耗时秒数（满足前端展示"开机中 12s"） */
        public long elapsedSeconds() {
            return Math.max(0L, (System.currentTimeMillis() - startMillis) / 1000L);
        }
    }
}
