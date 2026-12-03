package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum MobileNetworkEnum implements BaseEnum<String> {
    BINDING("mobile.network.binding"),
    ARREARAGE("mobile.network.arrearage"),
    LEISURE("mobile.network.leisure"),
    INVALID("mobile.network.invalid"),
//    PENDING("待续费"),
    ;


    private final String i18nKey;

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
        return "MOBILE_NETWORK_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "mobile.network";
    }
}
