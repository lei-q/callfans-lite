package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 设备分配模式枚举
 */
@Getter
@AllArgsConstructor
public enum DeviceAssignModeEnum implements BaseEnum<String> {
    /**
     * 随机设备
     */
    RANDOM_DEVICE("dispatch.project.device.assign.mode.random_device"),
//    /**
//     * 运行设备
//     */
//    RUNNING_DEVICE("dispatch.project.device.assign.mode.running_device"),
//    /**
//     * 未执行设备
//     */
//    UNEXECUTED_DEVICE("dispatch.project.device.assign.mode.unexecuted_device"),
//    /**
//     * 自定义过滤
//     */
//    CUSTOM_FILTER("dispatch.project.device.assign.mode.custom_filter"),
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
        return "DEVICE_ASSIGN_MODE";
    }

    @Override
    public String getGroupContent() {
        return "device.assign.mode";
    }
}
