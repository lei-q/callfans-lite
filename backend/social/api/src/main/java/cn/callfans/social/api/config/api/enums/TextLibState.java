package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;

/**
 * @描述：文本库状态
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月11日 18:04
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public enum TextLibState implements BaseEnum<String>  {

    ENABLE("text.lib.state.enable"),

    DISABLED("text.lib.state.disabled")
    ;
    private String i18nKey;

    TextLibState(String i18nKey) {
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
        return "TEXT_LIB_STATE";
    }

    @Override
    public String getGroupContent() {
        return "text.lib.state";
    }

    @Override
    public String getValue() {
        return this.name();
    }
}
