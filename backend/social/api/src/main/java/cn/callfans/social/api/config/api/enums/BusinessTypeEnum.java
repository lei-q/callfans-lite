package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum BusinessTypeEnum implements BaseEnum<String> {

    /**
     * 网络导入
     */
    NETWORK_IMPORT("businessType.network.import"),
    /**
     * 账号导入
     */
    ACCOUNT_IMPORT("businessType.account.import"),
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
        return "BUSINESS_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "business_type";
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
