package cn.callfans.mobile.api.enums;

import lombok.Generated;

/**
 * @描述：aibox相关属性值获取
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月16日 17:43
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public enum AiboxDeviceEnum {
    PROP("adb", "prop", " -s {ip:port} shell dg dump prop sim"),;

    private String flag;
    private String adbKey;
    private String command;

    private AiboxDeviceEnum(String flag, String adbKey, String command) {
        this.flag = flag;
        this.command = command;
        this.adbKey = adbKey;
    }

    @Generated
    public String getFlag() {
        return this.flag;
    }

    @Generated
    public String getAdbKey() {
        return this.adbKey;
    }

    @Generated
    public String getCommand() {
        return this.command;
    }
}
