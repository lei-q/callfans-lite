package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @描述：设备开、关及重启枚举类
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月05日 11:50
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@AllArgsConstructor
public enum DeviceOperateEnum implements BaseEnum<String> {

    SHUTDOWN("device.operate.shutdown"),
    POWER_ON("device.operate.power.on"),
    RESTART("device.operate.restart"),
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
        return "DEVICE_OPERATE_FUNCTION";
    }

    @Override
    public String getGroupContent() {
        return "device.operate";
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
