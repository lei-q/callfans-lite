package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import cn.hutool.core.util.StrUtil;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum TaskStatusEnum implements BaseEnum<String> {
    BE_EXECUTED("task.status.be.executed"),
    IN_EXECUTION("task.status.in.execution"),
    SUCCESS("task.status.success"),
    FAIL("task.status.fail"),
    CANCEL("task.status.cancel"),
    IN_QUEUE("task.status.in.queue"),
    TIMEOUT("task.status.timeout"),
    NOT_EXECUTED("task.status.not.executed")
    ;


    private final String i18nKey;

    @Override
    public String getValue() {
        return this.name();
    }

    /**
     * 枚举中文含义（用于前端展示）
     *
     * @return
     */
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
        return "TASK_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "task.status";
    }

    public static TaskStatusEnum convert(String state) {
        if (StrUtil.isBlank(state)) {return FAIL;}
        for (TaskStatusEnum value : TaskStatusEnum.values()) {
            if (value.name().equals(state.toUpperCase())) {
                return value;
            }
        }
        return FAIL;
    }
}
