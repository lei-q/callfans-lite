package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;

/**
 * @描述：文本库执行生成方向
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月08日 9:04
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public enum TextThemeSettings implements BaseEnum<String>  {

    L("text.theme.settings.l"),

    R("text.theme.settings.r"),
    ;
    private String i18nKey;

    TextThemeSettings(String i18nKey) {
        this.i18nKey = i18nKey;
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
        return "TEXT_THEME_SETTINGS";
    }

    @Override
    public String getGroupContent() {
        return "text.theme.settings";
    }

    @Override
    public String getValue() {
        return this.name();
    }
}
