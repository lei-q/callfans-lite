package cn.callfans.social.api.config.api.dto.workstation;

import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import lombok.Data;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;

/**
 * 近期任务摘要(设备卡片底部单行展示)。
 * <p>基于今日 {@code social_system_task_schedule} 日程聚合,与 {@link DeviceVO#getTasks}
 * 配合使用:phase 表达整体倾向,tasks 给出明细列表。
 * <p>"今日"以日程表的 {@code execution_time} 在今日 00:00 ~ 24:00 之间为准;
 * 执行结果通过 schedule_id 反查 {@code social_system_task} 得出。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Accessors(chain = true)
public class RecentTaskVO {
    /**
     * 当前整体阶段,取值同 {@link TaskStatusEnum}(FAIL/IN_EXECUTION/BE_EXECUTED/SUCCESS 等)。
     * 优先级 FAIL &gt; IN_EXECUTION &gt; BE_EXECUTED &gt; SUCCESS;
     * 今日无日程或仅 SKIPPED 时为 null,前端渲染"空闲 —"。
     */
    private TaskStatusEnum phase;

    /** 今日日程总数(social_system_task_schedule) */
    private int totalToday;

    /** 已成功数:status=SUCCESS 的日程条数 */
    private int completedToday;

    /** 失败次数:可叠加,等于今日所有日程 status=FAIL 的失败 SystemTask 总数(不是日程条数) */
    private int failedToday;

    /** SCHEDULED 且尚未到点的日程条数 */
    private int pendingCount;

    /**
     * 今日是否全部完成。
     * 条件:今日有日程(总>0)且全部日程处于终态(SUCCESS / FAIL / SKIPPED),
     * 且没有待执行(SCHEDULED 计划时间未到)的日程。
     * 用于渲染"今日任务全部完成 ✅"。
     */
    private boolean allCompletedToday;

    /** 最近的待执行日程 scheduledAt(SCHEDULED 中 scheduledAt 最小的);无 SCHEDULED 时 null */
    private LocalDateTime nextRunAt;

    /** 最近待执行日程的标题(schedule.title) */
    private String nextRunTitle;

    /** 正在执行的日程标题;无 RUNNING 时为空串 */
    private String runningTitle;
}