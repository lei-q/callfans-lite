package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum MessageChannelEnum implements BaseEnum<String> {
    FEISHU("message.channel.feishu", "飞书"),
    EMAIL("message.channel.email", "邮箱"),
    DEFAULT("message.channel.default", "默认"),
    ;

    private final String i18nKey;
    private final String desc;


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
        return "MESSAGE_CHANNEL";
    }

    @Override
    public String getGroupContent() {
        return "message.channel";
    }
}
