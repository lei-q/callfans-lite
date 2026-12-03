package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum BatchBindEnum implements BaseEnum<String> {

    /**
     * 代理/账号/全部
     */
    PROXY("batchBind.proxy"),
    ACCOUNT("batchBind.account"),
    ALL("batchBind.all");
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
        return "BATCH_BIND";
    }

    @Override
    public String getGroupContent() {
        return "batch_bind";
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
