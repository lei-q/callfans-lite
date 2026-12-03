package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;

/**
 * @描述：计划状态枚举
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月11日 10:05
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public enum PlanState implements BaseEnum<String> {

    PUBLISH("plan.state.publish"),
    EXPIRE ("plan.state.expire"),
    OBSOLETE ("plan.state.obsolete"),
    DRAFT ("plan.state.draft"),
    ;

    private String i18nKey;

    PlanState(String i18nKey) {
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
        return "PLAN_STATE";
    }

    @Override
    public String getGroupContent() {
        return "plan.state";
    }

    @Override
    public String getValue() {
        return this.name();
    }
}
