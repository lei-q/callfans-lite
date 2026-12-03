package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 单台操作频率枚举
 */
@Getter
@AllArgsConstructor
public enum OperationFrequencyEnum implements BaseEnum<String> {
    /**
     * 高频间隔 3-5s
     */
    HIGH_FREQ("dispatch.project.operation.frequency.high_freq", "3-5"),
    /**
     * 中频间隔 10-20s（默认）
     */
    MED_FREQ("dispatch.project.operation.frequency.med_freq", "10-20"),
    /**
     * 低频间隔 3-5min
     */
    LOW_FREQ("dispatch.project.operation.frequency.low_freq", "180-300"),
    /**
     * 自定义
     */
    CUSTOM("dispatch.project.operation.frequency.custom", "custom"),
    ;

    private final String i18nKey;

    private final String mark;

    @Override
    public String getMark() {
        return this.mark;
    }

    @Override
    public String getValue() {
        return this.name();
    }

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
        return "OPERATION_FREQUENCY";
    }

    @Override
    public String getGroupContent() {
        return "operation.frequency";
    }
}
