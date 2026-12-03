package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 事件策略枚举
 */
@Getter
@AllArgsConstructor
public enum EventStrategyEnum implements BaseEnum<String> {
    /**
     * 行为策略、内容策略、风险策略
     */
    BEHAVIOR_STRATEGY("dispatch.project.event.strategy.behavior"),
    CONTENT_STRATEGY("dispatch.project.event.strategy.content"),
    RISK_STRATEGY("dispatch.project.event.strategy.risk");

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
        return "EVENT_STRATEGY";
    }

    @Override
    public String getGroupContent() {
        return "event.strategy";
    }
}
