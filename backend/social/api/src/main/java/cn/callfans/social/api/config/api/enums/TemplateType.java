package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;

/**
 * @描述：组件工作流类型
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月08日 9:04
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public enum TemplateType implements BaseEnum<String>  {

    TEXT("template.type.text"),

    TEMPLATE("template.type.template")
    ;
    private String i18nKey;

    TemplateType(String i18nKey) {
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
        return "ASSEMBLES_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "template.type";
    }

    @Override
    public String getValue() {
        return this.name();
    }

}
