package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * @描述: 手机ADB功能枚举
 * @創建人： Harman/Kardon
 * @創建時間：2024年07月29日 9:49
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@AllArgsConstructor
public enum MobileAdbEnum implements BaseEnum<String> {
    SHUTDOWN("mobile.adb.shutdown"),
    POWER_ON("mobile.adb.power.on"),
    RESTART("mobile.adb.restart"),
    VOLUME_UP("mobile.adb.volume.up"),
    VOLUME_DOWN("mobile.adb.volume.down"),
    RESTORE_RESOLUTION("mobile.adb.restore.resolution"),
    ;


    private final String i18nKey;


    @Override
    public String getValue() {
        return this.name();
    }

    /**
     * 枚举中文含义（用于前端展示）
     *
     * @return
     */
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
        return "MOBILE_ADB_FUNCTION";
    }

    @Override
    public String getGroupContent() {
        return "mobile.adb";
    }

    public static MobileAdbEnum convert(String name) {
        for (MobileAdbEnum value : MobileAdbEnum.values()) {
            if (value.name().equals(name)) {
                return value;
            }
        }
        return null;
    }
}
