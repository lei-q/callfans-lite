package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;

/**
 * @描述：账号计划状态
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月11日 18:04
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public enum PlanAccountState implements BaseEnum<String>  {

    ENABLE("plan.account.state.enable"),

    DISABLED("plan.account.state.disabled")
    ;
    private String i18nKey;

    PlanAccountState(String i18nKey) {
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
        return "PLAN_ACCOUNT_STATE";
    }

    @Override
    public String getGroupContent() {
        return "plan.account.state";
    }

    @Override
    public String getValue() {
        return this.name();
    }
}
