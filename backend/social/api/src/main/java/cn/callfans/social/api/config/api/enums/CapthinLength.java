package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @描述：aigc描述长度枚举
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月15日 17:55
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@AllArgsConstructor
public enum CapthinLength implements BaseEnum<String> {

    ANY("capthin.length.any"),
    VERY_SHORT("capthin.length.very.short"),
    SHORT_("capthin.length.short"),
    MEDIUM_LENGTH("capthin.length.medium.length"),
    LONG_("capthin.length.long"),
    VERY_LONG("capthin.length.very.long"),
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
        return "CAPTHIN_LENGTH";
    }

    @Override
    public String getGroupContent() {
        return "capthin.length";
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
