package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月17日 13:53
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public enum MessageTypeEnum implements BaseEnum<String> {

    READ("message.type.read"),
    UNREAD("message.type.unread");


    private final String i18nKey;

    MessageTypeEnum(String i18nKey) {
        this.i18nKey = i18nKey;
    }

    @Override
    public String getContent() {
        return i18nKey;
    }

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
        return "MESSAGE_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "message.type";
    }
}
