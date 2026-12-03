package cn.callfans.mobile.api.enums;

import lombok.Generated;

/**
 * @描述：aibox相关属性值获取
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月16日 17:43
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public enum AiboxDeviceAdbEnum {
    /**
     * 品牌
     */
    COMMAND_DEVICE_MODEL("prop", "prop.ro.product.model", "ro.product.model"),
    /**
     * 版本
     */
    COMMAND_DEVICE_VERSION("prop", "prop.ro.odm.build.fingerprint", "ro.build.fingerprint"),
    /**
     * 厂商
     */
    COMMAND_DEVICE_MANUFACTURER("prop", "prop.ro.product.system.manufacturer", "ro.product.manufacturer"),
    /**
     * 基带
     */
    COMMAND_DEVICE_BASEBAND("prop", "prop.gsm.version.baseband", "ro.product.baseband"),
    /**
     * 型号
     */
    COMMAND_DEVICE_BRAND("prop", "prop.ro.product.product.brand", "ro.product.brand"),
    /**
     * 序列号
     */
    COMMAND_DEVICE_SERIAL_NO("prop", "prop.ro.serialno", "ro.serialno"),
    /**
     * imei
     */
    COMMAND_DEVICE_IMEI("prop", "sim.imei", "imei"),
    /**
     * sn
     */
    COMMAND_DEVICE_SN("sim", "prop.ro.serialno", "serialNum"),
    /**
     * imsi
     */
    COMMAND_DEVICE_IMSI("prop", "sim.imsi", "imsi"),
    /**
     * 手机号
     */
    COMMAND_DEVICE_PHONENUM("prop", "sim.msisdn", "phoneNum"),
    /**
     * 运营商
     */
    COMMAND_DEVICE_NET("prop", "sim.operatorLongName", "operatorName"),
    /**
     * ICCID
     */
    COMMAND_DEVICE_ICCID("prop", "sim.iccid", "iccid"),
    /**
     * 设备MAC地址
     */
    COMMAND_DEVICE_MAC("prop", "net.if.mac", "mac"),;

    private String flag;

    private String adbKey;

    private String value;

    private AiboxDeviceAdbEnum(String flag, String adbKey, String value) {
        this.flag = flag;
        this.adbKey = adbKey;
        this.value = value;
    }

    @Generated
    public String getAdbKey() {
        return this.adbKey;
    }
    @Generated
    public String getFlag() {
        return this.flag;
    }

    public String getValue() {
        return value;
    }
}
