package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ExpansionEnum implements BaseEnum<String> {
    /**
     * 有序
     */
    MAX_CYCLE("dispatch.project.expansion.mode.max_cycle"),
    /**
     * 乱序
     */
    CONTINUOUS_RANDOM("dispatch.project.expansion.mode.continuous_random"),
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
        return "EXPANSION_MODE";
    }

    @Override
    public String getGroupContent() {
        return "dispatch.project.expansion.mode";
    }
}
