package cn.callfans.social.api.config.server.event;

import java.time.LocalDateTime;

/**
 * 日程延迟任务撤销事件。
 *
 * <p>日程被<b>删除</b>或<b>移入暂存区</b>时发布，
 * 由 {@code TaskServiceJobDelayQueue} 监听并撤销 Redis ZSet 中尚未触发的延迟任务，
 * 避免扫描器在日程失效后仍按 score 触发执行。</p>
 *
 * <p>通过事件驱动解耦，避免 {@code SystemTaskScheduleRepositoryImpl} 直接依赖
 * {@code TaskServiceJobDelayQueue} 形成的 Bean 循环依赖。</p>
 *
 * @author lay
 */
public class ScheduleDelayCancelEvent {

    /**
     * 日程编号
     */
    private final Long scheduleId;

    /**
     * 触发来源（如 "DELETE" / "CACHE"），仅用于日志排查
     */
    private final String source;

    private final LocalDateTime timestamp;

    public ScheduleDelayCancelEvent(Long scheduleId, String source) {
        this.scheduleId = scheduleId;
        this.source = source;
        this.timestamp = LocalDateTime.now();
    }

    public Long getScheduleId() {
        return scheduleId;
    }

    public String getSource() {
        return source;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }
}
