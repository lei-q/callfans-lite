package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 测点枚举
 */
@Getter
@AllArgsConstructor
public enum PointsEnum implements BaseEnum<String> {
    ACCOUNT("points.account"),
    HOTPOST("points.hotpost"),
    OTHER("points.other"),
    HOTLIST("points.hotlist"),
    ANALYSIS("points.analysis");
    private final String i18nKey;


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
        return "POINTS";
    }

    @Override
    public String getGroupContent() {
        return "points";
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
