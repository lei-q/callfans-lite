package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 素材标签枚举
 */
@Getter
@AllArgsConstructor
public enum MaterialLabelEnum implements BaseEnum<String> {
    ALL("material.label.all"),
    UNGROUPED("material.label.ungrouped");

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
        return "MATERIAL_LABEL";
    }

    @Override
    public String getGroupContent() {
        return "material.label";
    }
}
