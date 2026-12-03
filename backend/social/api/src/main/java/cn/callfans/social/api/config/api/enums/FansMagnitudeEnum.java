package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 粉丝量级枚举
 */
@Getter
@AllArgsConstructor
public enum FansMagnitudeEnum implements BaseEnum<String> {
    LT_1000("fans.magnitude.lt.1000"),
    RANGE_1000_5K("fans.magnitude.range.1000.5k"),
    RANGE_5K_10K("fans.magnitude.range.5k.10k"),
    RANGE_10K_50K("fans.magnitude.range.10k.50k"),
    RANGE_50K_100K("fans.magnitude.range.50k.100k"),
    RANGE_100K_500K("fans.magnitude.range.100k.500k"),
    RANGE_500K_1M("fans.magnitude.range.500k.1m"),
    GT_1M("fans.magnitude.gt.1m"),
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
        return "FANS_MAGNITUDE";
    }

    @Override
    public String getGroupContent() {
        return "fans.magnitude";
    }

}
