package cn.callfans.mobile.api.service.device.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @描述: 手机功能枚举
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月29日 9:49
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@AllArgsConstructor
public enum MobileFunctionEnum {

    ROTATE                  ("旋转"),
    APK                     ("安装软件"),
    SCREENSHOT_TO_COMPUTER  ("截图到电脑"),
    SCREENSHOT_TO_ALBUM     ("截图到相册"),
    LONG_SCREENSHOT         ("长截图"),
    LOCATION                ("位置信息"),
    RESOLUTION_RATIO        ("分辨率"),
    VOLUME_UP               ("音量+"),
    VOLUME_DOWN             ("音量-"),
    RESTORE_RESOLUTION      ("恢复分辨率"),
    SCREEN_DENSITY          ("画质"),
    ;


    public final String content;


    public String getValue() {
        return this.name();
    }

    public String getName() {
        return this.name();
    }

    public String group() {
        return "MOBILE_FUNCTION";
    }
    public String getGroupContent() {
        return "社交媒体手机功能";
    }

    public static MobileFunctionEnum convert(String name) {
        for (MobileFunctionEnum value : MobileFunctionEnum.values()) {
            if (value.name().equals(name)) {
                return value;
            }
        }
        return null;
    }
}
