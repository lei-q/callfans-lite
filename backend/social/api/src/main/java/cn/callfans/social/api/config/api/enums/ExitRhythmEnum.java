package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 离场策略枚举
 */
@Getter
@AllArgsConstructor
public enum ExitRhythmEnum implements BaseEnum<String> {
    /**
     * 自然衰减
     */
    NATURAL_DECAY("dispatch.project.exit.rhythm.natural_decay"),
    /**
     * 线性退场
     */
    LINEAR_EXIT("dispatch.project.exit.rhythm.linear_exit"),
    /**
     * 直连退场
     */
    DIRECT_EXIT("dispatch.project.exit.rhythm.direct_exit"),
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
        return "EXIT_RHYTHM";
    }

    @Override
    public String getGroupContent() {
        return "exit.rhythm";
    }
}
