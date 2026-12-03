package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum LicenseCustomerTypeEnum implements BaseEnum<String> {
    COMPANY("公司"),
    ORGANIZATION("组织"),
    PERSONAL("个人"),
    ;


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
        return content;
    }

    @Override
    public String getName() {
        return this.name();
    }

    @Override
    public String group() {
        return "LICENSE_CUSTOMER_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "认证许可客户类型";
    }
}
