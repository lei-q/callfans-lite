package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 社交媒体应用枚举
 */
@Getter
@AllArgsConstructor
public enum ApplicationTypeEnum implements BaseEnum<String> {

    // 养号 发帖 点赞 评论 关注 (有些脚本暂无)
    TIKTOK("application.type.tiktok", new String[]{RunJobBody.ProcessScript.TIKTOK_NURSING, RunJobBody.ProcessScript.TIKTOK_LIKE_COLLECT_COMMENT, RunJobBody.ProcessScript.TIKTOK_LIKE, RunJobBody.ProcessScript.TIKTOK_LIKE_COLLECT_COMMENT, RunJobBody.ProcessScript.TIKTOK_FOLLOW}, "tiktok"),

    FACEBOOK("application.type.facebook", new String[]{RunJobBody.ProcessScript.FACEBOOK_NURTURING, RunJobBody.ProcessScript.FACEBOOK_COLLECT, RunJobBody.ProcessScript.FACEBOOK_LIKE, RunJobBody.ProcessScript.FACEBOOK_COMMENT, RunJobBody.ProcessScript.FACEBOOK_ADD_FRIEND}, "facebook"),

    TWITTER("application.type.twitter", new String[]{RunJobBody.ProcessScript.TWITTER_SHARE_AND_COMMENT, RunJobBody.ProcessScript.TWITTER_COLLECT, RunJobBody.ProcessScript.TWITTER_LIKE, RunJobBody.ProcessScript.TWITTER_COMMENT, RunJobBody.ProcessScript.TWITTER_ADD_FRIEND}, "twitter"),

    YOUTUBE("application.type.youtube", new String[]{RunJobBody.ProcessScript.YOUTUBE_NURSING, RunJobBody.ProcessScript.YOUTUBE_PUBLISH, RunJobBody.ProcessScript.YOUTUBE_LIKE, RunJobBody.ProcessScript.FACEBOOK_LIKE, RunJobBody.ProcessScript.YOUTUBE_VIEW}, "youtube");

//    WHATSAPP("whatsapp"),
//
//    INSTAGRAM("instagram"),
//
//    TELEGRAM("telegram");

    private final String i18nKey;

    private final String[] script;

    private final String content;


    @Override
    public String getValue() {
        return this.name();
    }

    /**
     * 枚举中文含义（用于前端展示）
     *
     * @return
     */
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
        return "MOBILE_APP_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "application.type";
    }
}
