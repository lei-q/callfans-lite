package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 执行周期枚举
 */
@Getter
@AllArgsConstructor
public enum ExecuteCycleEnum implements BaseEnum<String> {
    /**
     * 自定义时间
     */
    CUSTOM_TIME("dispatch.project.execute.cycle.custom_time"),
    /**
     * 直到完成
     */
    EXECUTE_UNTIL_DONE("dispatch.project.execute.cycle.execute_until_done"),
    ;

    private final String i18nKey;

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
        return "EXECUTE_CYCLE";
    }

    @Override
    public String getGroupContent() {
        return "execute.cycle";
    }
}
