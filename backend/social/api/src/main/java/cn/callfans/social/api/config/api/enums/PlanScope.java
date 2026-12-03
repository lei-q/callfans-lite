package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;

/**
 * @描述：计划作用域类型
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月11日 10:02
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public enum PlanScope implements BaseEnum<String> {

    PUBLIC("plan.scope.public"),
    PRIVATE("plan.scope.private")
    ;

    private String i18nKey;


    PlanScope(String i18nKey) {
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
        return "SCOPE_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "plan.scope";
    }

    @Override
    public String getValue() {
        return this.name();
    }
}
