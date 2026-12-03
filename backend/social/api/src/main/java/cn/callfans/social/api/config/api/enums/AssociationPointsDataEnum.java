package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum AssociationPointsDataEnum implements BaseEnum<String> {

    ACCOUNT_DATA("association.points.account.data", "ACCOUNT_DATA"),
    /**
     * 社群信息
     */
    ASSOCIATION_DATA("association.points.association.data", "ASSOCIATION_DATA"),
    /**
     * 舆情信息
     */
    PUBLIC_SENTIMENT_DATA("association.points.public.sentiment.data", "PUBLIC_SENTIMENT_DATA")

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
