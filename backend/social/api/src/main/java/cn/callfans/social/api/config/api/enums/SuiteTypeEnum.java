package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @描述: 分组类型枚举
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月29日 9:49
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@AllArgsConstructor
public enum SuiteTypeEnum implements BaseEnum<String> {

    PRODUCT("suite.type.product"),
    USER("suite.type.user"),
    ACC("suite.type.acc"),
    Proxy("suite.type.proxy")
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
        return "SUITE_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "suite.type";
    }

    public static SuiteTypeEnum convert(String name) {
        for (SuiteTypeEnum value : SuiteTypeEnum.values()) {
            if (value.name().equals(name)) {
                return value;
            }
        }
        return null;
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
