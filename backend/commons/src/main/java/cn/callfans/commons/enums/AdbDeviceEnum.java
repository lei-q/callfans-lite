package cn.callfans.commons.enums;

import lombok.Getter;

@Getter
public enum AdbDeviceEnum {
    COMMAND_DEVICE_MODEL                ("adb", "ro_product_model",             " -s {ip:port} shell getprop ro.product.model"),
    COMMAND_DEVICE_VERSION              ("adb", "ro_build_version_release",     " -s {ip:port} shell getprop ro.build.version.release"),
    COMMAND_DEVICE_MANUFACTURER         ("adb", "ro_product_manufacturer",      " -s {ip:port} shell getprop ro.product.manufacturer"),
    COMMAND_DEVICE_BASEBAND             ("adb", "ro.gsm.version.baseband",      " -s {ip:port} shell getprop ro.gsm.version.baseband"),
    COMMAND_DEVICE_BRAND                ("adb", "ro_product_brand",             " -s {ip:port} shell getprop ro.product.brand"),
    COMMAND_DEVICE_SERIAL_NO            ("adb", "ro_serialno",                  " -s {ip:port} shell getprop ro.serialno"),
    COMMAND_DEVICE_IMEI                 ("adb", "ro_ril_oem_imei",              " -s {ip:port} shell getprop ro.ril.oem.imei"),
    COMMAND_DEVICE_WM                   ("adb", "wm",                           " -s {ip:port} shell wm size"),
    COMMAND_DEVICE_TAGS                 ("adb", "ro.build.tags",                " -s {ip:port} shell getprop ro.build.tags"),
    ;

    private String flag;
    private String adbKey;
    private String command;



    AdbDeviceEnum(String flag, String adbKey, String command) {
        this.flag = flag;
        this.command = command;
        this.adbKey = adbKey;
    }


}
