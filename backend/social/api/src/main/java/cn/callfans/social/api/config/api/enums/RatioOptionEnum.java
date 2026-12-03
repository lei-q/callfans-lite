package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @描述：adb修改分辨率的选择
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月30日 17:37
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@AllArgsConstructor
public enum RatioOptionEnum implements BaseEnum<String> {
    DEFAULT("ratio.option.default", 4),
    WXGA("ratio.option.wxga", 3),
    WSVGA("ratio.option.wsvga", 2),
    DVGA("ratio.option.dvga", 1)
    ;
    private final String i18nKey;

    private final Integer level;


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
        return "RATIO_OPTION";
    }

    @Override
    public String getGroupContent() {
        return "ratio.option";
    }

    public static RatioOptionEnum convert(String name) {
        for (RatioOptionEnum value : RatioOptionEnum.values()) {
            if (value.name().equals(name)) {
                return value;
            }
        }
        return null;
    }

    public static RatioOptionEnum convert(Integer level) {
        for (RatioOptionEnum value : RatioOptionEnum.values()) {
            if (value.getLevel().equals(level)) {
                return value;
            }
        }
        return DEFAULT;
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
