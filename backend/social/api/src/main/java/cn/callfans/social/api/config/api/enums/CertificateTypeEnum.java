package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum CertificateTypeEnum implements BaseEnum<String> {
    ID_CARD("居民身份证"),
    SOCIAL_SECURITY_CARD("社会保障卡"),
    RESIDENCE_PERMIT("居住证"),
    HOUSEHOLD_REGISTER("户口簿"),
    MILITARY_ID("军官证/士兵证"),
    ARMED_POLICE_ID("武警警官证"),
    VETERAN_CARD("退役军人优待证"),
    DISABILITY_CARD("残疾人证"),
    DRIVER_LICENSE("机动车驾驶证"),
    PASSPORT("护照"),
    HK_MC_PASS("港澳居民来往内地通行证"),
    TW_PASS("台湾居民来往大陆通行证"),
    FOREIGN_PERMANENT_RESIDENCE("外国人永久居留身份证"),
    FOREIGN_RESIDENCE_PERMIT("外国人居留许可证");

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
        return "CERTIFICATE_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "认证许可客户证件类型";
    }
}
