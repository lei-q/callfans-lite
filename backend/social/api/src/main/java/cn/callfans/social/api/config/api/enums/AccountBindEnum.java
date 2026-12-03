package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @描述：设备绑定相关枚举类
 * @創建人： Harman/Kardon
 * @創建時間：2024年10月16日 11:50
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@AllArgsConstructor
public enum AccountBindEnum implements BaseEnum<String> {

    BINDING("account.bind.binding"),
    UNBINDING("account.bind.unbinding")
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
        return "ACCOUNT_DEVICE_BINDING";
    }

    @Override
    public String getGroupContent() {
        return "account.bind"; // 对应国际化资源中的组键
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
