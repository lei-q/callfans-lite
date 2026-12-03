package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import cn.hutool.core.util.StrUtil;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @描述：设备状态枚举类
 * @創建人： Harman/Kardon
 * @創建時間：2024年08月02日 16:54
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@AllArgsConstructor
public enum DeviceStateEnum implements BaseEnum<String> {

    ONLINE("device.state.online"),
    OFFLINE("device.state.offline")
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
        return "MOBILE_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "device.state";
    }

    @Override
    public String getContent() {
        return i18nKey;
    }

    public static String convertState(String state) {
        if (StrUtil.isNotBlank(state)) {
            for (DeviceStateEnum value : DeviceStateEnum.values()) {
                if (value.name().equals(state.toUpperCase())) {
                    return value.getContent();
                }
            }
        }
        return "";
    }

    public static DeviceStateEnum convert(String state) {
        if (StrUtil.isNotBlank(state)) {
            for (DeviceStateEnum value : DeviceStateEnum.values()) {
                if (value.name().equals(state.toUpperCase())) {
                    return value;
                }
            }
        }
        return OFFLINE;
    }
}
