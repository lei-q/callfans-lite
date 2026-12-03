package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @描述：aigc描述类型
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月15日 17:50
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@AllArgsConstructor
public enum CaptionType implements BaseEnum<String> {
    DESCRIPTIVE("caption.type.descriptive"),
    DESCRIPTIVE_INFORMAL("caption.type.descriptive.informal"),
    TRAINING_PROMPT("caption.type.training.prompt"),
    MIDJOURNEY("caption.type.midjourney"),
    BOORU_TAG_LIST("caption.type.booru.tag.list"),
    BOORU_LIKE_TAG_LIST("caption.type.booru.like.tag.list"),
    ART_CRITIC("caption.type.art.critic"),
    PRODUCT_LISTING("caption.type.product.listing"),
    SOCIAL_MEDIA_POST("caption.type.social.media.post")
    ;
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
        return "CAPTION_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "caption.type";
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
