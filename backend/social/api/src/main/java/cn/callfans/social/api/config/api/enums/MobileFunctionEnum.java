package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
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
public enum MobileFunctionEnum implements BaseEnum<String> {

    ROTATE("mobile.function.rotate"),
    APK("mobile.function.apk"),
    SCREENSHOT_TO_COMPUTER("mobile.function.screenshot.to.computer"),
    SCREENSHOT_TO_ALBUM("mobile.function.screenshot.to.album"),
    LONG_SCREENSHOT("mobile.function.long.screenshot"),
    LOCATION("mobile.function.location"),
    SIMULATE_CAMERA("mobile.function.simulate.camera"),
    SIMULATE_MICROPHONE("mobile.function.simulate.microphone"),
    RESOLUTION_RATIO("mobile.function.resolution.ratio"),
    IP("mobile.function.ip"),
    DEVICE_ID("mobile.function.device.id"),
//    SCREEN_DENSITY          ("画质"),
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
        return "MOBILE_FUNCTION";
    }

    @Override
    public String getGroupContent() {
        return "mobile.function";
    }

    @Override
    public String getContent() {
        return i18nKey;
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
