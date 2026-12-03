package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import cn.hutool.core.util.StrUtil;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @描述：手机品牌枚举类
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月02日 16:57
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@AllArgsConstructor
public enum MobileBrandEnum  implements BaseEnum<String> {
    OPPO("mobile.brand.oppo", new String[]{"OPPO-Find-X7" , "OPPO-Find-N3" , "OPPO-K11" , "OPPO-Reno-10"  , "OPPO-Reno-11-Pro" , "OPPO-A1-5G"  , "OPPO-Reno-9-Pro" }),
    HUAWEI("mobile.brand.huawei",new String[]{"HUAWEI-Mate-6-RS" , "HUAWEI-Mate-6-Pro" , "HUAWEI-nova-12-Ultra" , "HUAWEI-nova-12" }),
    VIVO("mobile.brand.vivo",new String[]{}),
    XIAOMI("mobile.brand.xiaomi",new String[]{"XIAOMI8" , "XIAOMICactus" , "XIAOMIS1" , "XIAOMIE6" , "XIAOMI7_Lite" , "XIAOMIR1" }),
    MEIZU("mobile.brand.meizu",new String[]{}),
    HONOR("mobile.brand.honor",new String[]{}),
    HTC("mobile.brand.htc",new String[]{}),
    REALME("mobile.brand.realm",new String[]{}),
    SAMSUNG("mobile.brand.samsung",new String[]{}),
    NOKIA("mobile.brand.nokia",new String[]{}),
    ZTE("mobile.brand.zte",new String[]{}),
    LENOVO("mobile.brand.lenovo",new String[]{}),
    REDMI("mobile.brand.redmi",new String[]{"Redmi-K70" , "Redmi-K7--Pro" , "Redmi-Note-13-Pro" , "Redmi-K70E"  , "Redmi-K40" , "Redmi-Note-12T-Pro" , "Redmi-K60"  , "Redmi-Note-12-Turbo" }),
    ASUS("mobile.brand.asus",new String[]{}),
    BLUELINE("mobile.brand.blue.line", new String[]{"Pixel"}),
    COOLPET("mobile.brand.cool.pet",new String[]{}),
    LG("mobile.brand.lg",new String[]{}), HISENSE("mobile.brand.hi.sense",new String[]{}),
    GIONEE("mobile.brand.gionee",new String[]{}),
    ONEPLUS("mobile.brand.one.plus",new String[]{"ONEPLUS-12", "ONEPLUS-ACE-3", "ONEPLUS-ACE-2", "ONEPLUS-ACE-2-Pro", "ONEPLUS-11"}),
    LEECO("mobile.brand.lee.co",new String[]{}),
    NUBIA("mobile.brand.nubia",new String[]{}),
    MOTOROLA("mobile.brand.motorola",new String[]{}),
    OTHER("mobile.brand.other",new String[]{})
    ;

    private final String i18nKey;
    private String[] categories;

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
        return "MOBILE_BRAND";
    }

    @Override
    public String getGroupContent() {
        return "mobile.brand";
    }

    @Override
    public String getContent() {
        return i18nKey;
    }

    public static String convertName(String name) {
        if (!StrUtil.isEmpty(name)) {
            for (MobileBrandEnum value : MobileBrandEnum.values()) {
                if (value.name().equals(name.toUpperCase())) {
                    return value.getContent();
                }
            }
        }
        return "UNKOWN";
    }
    public static MobileBrandEnum convert(String name) {
        if (!StrUtil.isEmpty(name)) {
            for (MobileBrandEnum value : MobileBrandEnum.values()) {
                if (value.name().equals(name.toUpperCase())) {
                    return value;
                }
            }
        }
        return XIAOMI;
    }
}
