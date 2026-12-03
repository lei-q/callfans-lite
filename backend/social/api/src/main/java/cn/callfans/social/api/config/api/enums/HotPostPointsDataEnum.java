package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum HotPostPointsDataEnum implements BaseEnum<String> {
    ACCOUNTDATA("hot.post.points.data.accountdata", "ACCOUNTDATA"),
    WORKDATA("hot.post.points.data.workdata", "WORKDATA"),
    BASEDATA("hot.post.points.data.basedata", "BASEDATA"),
    INTERACTIVITYDATA("hot.post.points.data.interactivitydata", "INTERACTIVITYDATA"),
    RECOMMENDDATA("hot.post.points.data.recommenddata", "RECOMMENDDATA"),
    PLATFORMDATA("hot.post.points.data.platformdata", "PLATFORMDATA");

    ;

    private final String i18nKey;

    private final String word;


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
        return "HOT_POST_POINTS_DATA";
    }

    @Override
    public String getGroupContent() {
        return "hot.post.points.data";
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
