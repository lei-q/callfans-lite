package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum EncodingEnum implements BaseEnum<String> {
    routine("encoding.routine"),
    BASE64("encoding.base64")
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
        return "ENCODING";
    }

    @Override
    public String getGroupContent() {
        return "encoding";
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
