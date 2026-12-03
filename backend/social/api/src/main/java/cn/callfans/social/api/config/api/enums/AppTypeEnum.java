package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody.ProcessScript;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @描述：APP类型
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月10日 14:31
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@AllArgsConstructor
public enum AppTypeEnum implements BaseEnum<String> {

    YOUTUBE("app.type.youtube", new String[]{ProcessScript.YOUTUBE_LOGIN, ProcessScript.YOUTUBE_PUBLISH, ProcessScript.YOUTUBE_SYNC_BASE_INFO, ProcessScript.YOUTUBE_SET_BASE_INFO}, "youtube登錄_"),
    TWITTER("app.type.twitter", new String[]{ProcessScript.TWITTER_LOGIN, ProcessScript.TWITTER_PUBLISH, ProcessScript.TWITTER_SYNC_BASE_INFO, ProcessScript.TWITTER_SET_BASE_INFO}, "twitter登錄_"),
    FACEBOOK("app.type.facebook", new String[]{ProcessScript.FACEBOOK_LOGIN, ProcessScript.FACEBOOK_PUBLISH, ProcessScript.FACEBOOK_SYNC_BASE_INFO, ProcessScript.FACEBOOK_SET_BASE_INFO}, "facebook登錄_"),
    TIKTOK("app.type.tiktok", new String[]{}, ""),
    NOT_SUPPORTED("app.type.not.supported", new String[]{}, "")
    ;

    private final String i18nKey;

    private final String[] script;

    private final String content;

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
        return "APP_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "app.type";
    }

    @Override
    public String getValue() {
        return this.name();
    }

    public static AppTypeEnum convert(String name) {
        for (AppTypeEnum value : AppTypeEnum.values()) {
            if (value.name().equals(name)) {
                return value;
            }
        }
        return NOT_SUPPORTED;
    }

    public Boolean isSupported() {
        return NOT_SUPPORTED.equals(this);
    }
}
