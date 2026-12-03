package cn.callfans.commons.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @描述：任务重复类型枚举
 * @創建人： Harman/Kardon
 * @創建時間：2024年12月02日 10:22
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@AllArgsConstructor
public enum ScheduleType implements BaseEnum<String> {

    SINGLE("schedule.type.single"),
    MINUTE("schedule.type.minute"),
    DAY("schedule.type.day"),
    WEEK("schedule.type.week"),
    MONTH("schedule.type.month"),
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
        return "SCHEDULE_TYPE";
    }

    @Override
    public String getGroupContent() {
        return "schedule.type";
    }

    public static  ScheduleType convert(Object content) {
        if (content == null) {return SINGLE;}
        for (ScheduleType type : ScheduleType.values()) {
            if (type.getValue().equals(content)) {
                return type;
            }
        }
        return SINGLE;
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
