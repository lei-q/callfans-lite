package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 入场节奏枚举
 */
@Getter
@AllArgsConstructor
public enum EntryRhythmEnum implements BaseEnum<String> {
    /**
     * S形入场
     */
    S_SHAPE("dispatch.project.entry.rhythm.s_shape"),
    /**
     * 线性入场
     */
    LINEAR("dispatch.project.entry.rhythm.linear"),
    /**
     * 脉冲入场
     */
    PULSE("dispatch.project.entry.rhythm.pulse"),
    /**
     * 立即执行
     */
    IMMEDIATELY("dispatch.project.entry.rhythm.immediately"),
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
        return "ENTRY_RHYTHM";
    }

    @Override
    public String getGroupContent() {
        return "entry.rhythm";
    }
}
