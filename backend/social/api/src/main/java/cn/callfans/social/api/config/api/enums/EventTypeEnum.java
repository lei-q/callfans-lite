package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 事件类型枚举
 */
@Getter
@AllArgsConstructor
public enum EventTypeEnum implements BaseEnum<String> {
    /**
     * 普通事件
     */
    EVENT("dispatch.project.expansion.mode.normal"),
    /**
     * 水位事件
     */
    WATER_LEVEL("dispatch.project.expansion.mode.water_level"),
    /**
     * 手动遥控器指令（场外遥控器临时派发）
     */
    MANUAL("dispatch.project.expansion.mode.manual"),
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
        return "EVENT_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "dispatch.project.event.type";
    }
}
