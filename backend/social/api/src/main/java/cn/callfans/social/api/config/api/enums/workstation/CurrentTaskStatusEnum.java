package cn.callfans.social.api.config.api.enums.workstation;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 设备当前任务状态(矩阵总览设备卡 · 卡片底部"5 选 1"主态)。
 *
 * <p>优先级(FATAL &gt; RUNNING &gt; PENDING &gt; COMPLETED &gt; IDLE):
 * <ol start="1">
 *   <li>{@link #FATAL}     —— 今日有失败任务</li>
 *   <li>{@link #RUNNING}   —— 今日有正在执行的任务</li>
 *   <li>{@link #PENDING}   —— 今日有待执行日程,但无执行中</li>
 *   <li>{@link #COMPLETED} —— 今日任务全部完成(无失败/无运行/无待执行,但有成功记录)</li>
 *   <li>{@link #IDLE}      —— 今日无任何任务</li>
 * </ol>
 *
 * <p>老 3 态语义(RUNNING/PENDING/IDLE)由 {@code taskStatus} 字段维持,这里 5 态用于
 * 单选徽标渲染(全设备列表不可能同时显示 5 个)。
 *
 * @author lja
 * @since 2026-09-07
 */
@Getter
@AllArgsConstructor
public enum CurrentTaskStatusEnum implements BaseEnum<String> {
    IDLE("current.task.status.idle"),
    PENDING("current.task.status.pending"),
    RUNNING("current.task.status.running"),
    COMPLETED("current.task.status.completed"),
    FATAL("current.task.status.failed")
    ;

    private final String i18nKey;

    @Override
    public String getValue() {
        return this.name();
    }

    @Override
    public String getContent() {
        return i18nKey;
    }

    @Override
    public String getName() {
        return this.name();
    }

    @Override
    public String group() {
        return "CURRENT_TASK_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "current.task.status";
    }
}