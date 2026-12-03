package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum AccountPointsDataEnum implements BaseEnum<String> {
    ACCOUNTDATA("account.points.data.accountdata", "field.account_info"),
    BASEDATA("account.points.data.basedata", "field.basic_data"),
    INTERACTIVITYDATA("account.points.data.interactivitydata", "field.interaction_data"),
    RECOMMENDDATA("account.points.data.recommenddata", "field.recommendation_data"),
    PLATFORMDATA("account.points.data.platformdata", "field.platform_data");

    private final String i18nKey;
    private final String i18nGroupKey;

    @Override
    public String getValue() {
        return this.name();
    }

    @Override
    public String getName() {
        return this.name();
    }

    @Override
    public String group() {
        return "POINTS_DATA";
    }

    @Override
    public String getGroupContent() {
        return "account.points.data";
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
