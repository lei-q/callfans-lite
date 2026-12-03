package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 事件模式枚举
 */
@Getter
@AllArgsConstructor
public enum EventModeEnum implements BaseEnum<String> {
    /**
     * 一次性任务
     */
    ONE_TIME_TASK("dispatch.project.event.mode.one_time_task"),
    /**
     * 长驻任务
     */
    LONG_STAY("dispatch.project.event.mode.long_stay"),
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
        return "EVENT_MODE";
    }

    @Override
    public String getGroupContent() {
        return "event.mode";
    }
}
