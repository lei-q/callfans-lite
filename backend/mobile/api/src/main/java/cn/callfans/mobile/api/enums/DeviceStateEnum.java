package cn.callfans.mobile.api.enums;

import lombok.Getter;

@Getter
public enum DeviceStateEnum {

    OFFLINE ( "离线"),
    ONLINE("在线"),
//    SHUTDOWN("关机")
    ;

    private String value;

    DeviceStateEnum(String value) {
        this.value = value;
    }

    public void setValue(String value) {
        this.value = value;
    }

    public static DeviceStateEnum convert(String name) {
        for (DeviceStateEnum value : DeviceStateEnum.values()) {
            if (value.name().equals(name)) {
                return value;
            }
        }
        return ONLINE;
    }

    public static DeviceStateEnum operaConvert(String name) {
        return switch (name) {
            case "SHUTDOWN" -> OFFLINE;
            case "RESTART", "POWER_ON" -> ONLINE;
            default -> ONLINE;
        };
    }
}
