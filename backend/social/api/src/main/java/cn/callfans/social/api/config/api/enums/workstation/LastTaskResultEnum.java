package cn.callfans.social.api.config.api.enums.workstation;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 设备最近一次任务结果(矩阵总览设备卡 · 卡片底部"异常 / 已完成 / 空闲"次态)。
 *
 * <p>与 {@link CurrentTaskStatusEnum} 独立,共同渲染任务栏:
 * <ul>
 *   <li>{@link #FAILED}  —— 今日有 SystemTask = FAIL → 卡片底色"异常"</li>
 *   <li>{@link # SUCCESS }—— 今日有 SystemTask = SUCCESS(且无 FAIL)</li>
 *   <li>{@link #NONE}    —— 今日无任何任务结果(未跑过 / 全是 BE_EXECUTED 排队中)</li>
 * </ul>
 *
 * @author lja
 * @since 2026-09-07
 */
@Getter
@AllArgsConstructor
public enum LastTaskResultEnum implements BaseEnum<String> {
    NONE("last.task.result.none"),
    SUCCESS("last.task.result.success"),
    FAILED("last.task.result.failed")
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
        return "LAST_TASK_RESULT";
    }

    @Override
    public String getGroupContent() {
        return "last.task.result";
    }
}