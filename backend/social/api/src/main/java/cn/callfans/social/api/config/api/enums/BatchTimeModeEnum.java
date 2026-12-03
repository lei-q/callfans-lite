package cn.callfans.social.api.config.api.enums;

/**
 * 批量修改日程执行时间模式。
 * <ul>
 *   <li>{@link #SHIFT}：平移模式，所有选中日程按统一分钟偏移量整体移动（拖拽场景），保持任务块间相对间隔；</li>
 *   <li>{@link #SET}：设定模式，所有选中日程统一设置到指定执行时间，同账号冲突逐条失败。</li>
 * </ul>
 *
 * @author lay
 * @since 2026-09-10 REQ-2609-113
 */
public enum BatchTimeModeEnum {

    /**
     * 平移：新时间 = 原时间 + deltaMinutes（负值表示提前）
     */
    SHIFT,

    /**
     * 设定：新时间 = targetExecutionTime
     */
    SET
}
