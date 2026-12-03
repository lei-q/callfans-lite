package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum TaskCategory implements BaseEnum<String> {

    NORMAL,// 常规任务
    DEVICE_RESTART, // 设备重启任务
    DATA_COLLECTION // 数据采集
    ;



    @Override
    public String getValue() {
        return this.name();
    }

    @Override
    public String getContent() {
        return "";
    }

    @Override
    public String getName() {
        return this.name();
    }

    @Override
    public String group() {
        return "TASK_CATEGORY";
    }

    @Override
    public String getGroupContent() {
        return "task.category";
    }

    @Override
    public Integer getLevel() {
        return BaseEnum.super.getLevel();
    }

    @Override
    public String getMark() {
        return BaseEnum.super.getMark();
    }
}
