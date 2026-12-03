package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;

/**
 * @描述：新机类型枚举
 * @創建人： Harman/Kardon
 * @創建時間：2026年04月07日 9:04
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public enum NewDeviceStatus implements BaseEnum<String>  {

    INUSE("new.device.status.inuse"),

    UNUSED("new.device.status.unused"),

    TOBEREFESHED("new.device.status.toberefeshed")
    ;
    private String i18nKey;

    NewDeviceStatus(String i18nKey) {
        this.i18nKey = i18nKey;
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
        return "NEW_DEVICE_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "new.device.status";
    }

    @Override
    public String getValue() {
        return this.name();
    }

}
