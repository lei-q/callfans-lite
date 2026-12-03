package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 进入模式枚举
 */
@Getter
@AllArgsConstructor
public enum EntryModeEnum implements BaseEnum<String> {
    /**
     * 自然进入
     */
    NATURAL_ENTRY("dispatch.project.entry.mode.natural_entry"),
    /**
     * 直接进入
     */
    DIRECT_ENTRY("dispatch.project.entry.mode.direct_entry"),
    /**
     * 搜索进入
     */
    SEARCH_ENTRY("dispatch.project.entry.mode.search_entry"),
    /**
     * 智能混合（默认模式）：综合自然/直接/搜索三种来源自动匹配设备
     */
    SMART_MIXED("dispatch.project.entry.mode.smart_mixed"),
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
        return "ENTRY_MODE";
    }

    @Override
    public String getGroupContent() {
        return "entry.mode";
    }
}
