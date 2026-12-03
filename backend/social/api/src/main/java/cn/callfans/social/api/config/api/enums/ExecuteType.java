package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;

/**
 * @描述：计划作用域类型
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月11日 10:02
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public enum ExecuteType implements BaseEnum<String> {

    SINGLE("execute.type.single"),
    DAY("execute.type.day"),
    WEEK("execute.type.week"),
    MINUTE("execute.type.minute")
    ;

    private final String i18nKey;


    ExecuteType(String i18nKey) {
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
        return "EXECUTE_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "execute.type";
    }

    @Override
    public String getValue() {
        return this.name();
    }
}
