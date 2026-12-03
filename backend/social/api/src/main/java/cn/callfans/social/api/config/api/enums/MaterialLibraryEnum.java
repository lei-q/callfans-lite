package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 素材库枚举
 */
@Getter
@AllArgsConstructor
public enum MaterialLibraryEnum implements BaseEnum<String> {

    ALL("material.library.all"),
    UNCLASSIFIED("material.library.unclassified"),
    UNLABELED("material.library.unlabeled"),
    UNSCORED("material.library.unscored"),
    RECYCLE_BIN("material.library.recycle.bin");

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
        return "MATERIAL_LIBRARY";
    }

    @Override
    public String getGroupContent() {
        return "material.library";
    }

}
