package cn.callfans.social.api.config.api.enums.workstation;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 矩阵总览卡片中部显示模式(UI 概念,无持久化)。
 *
 * @author lja
 * @since 2026-08-27
 */
@Getter
@AllArgsConstructor
public enum DisplayModeEnum implements BaseEnum<String> {

    /** 关联状态:展示已绑定的社媒 App 图标 */
    BINDING("display.mode.binding"),
    /** 账号概览:展示账号名 + 状态 */
    ACCOUNT("display.mode.account"),
    /** 网络质量:展示归属地区 + 延迟色标 */
    NETWORK("display.mode.network"),
    /** 信息提醒:展示未读/待回复数 */
    NOTIFICATION("display.mode.notification"),
    /** 设备信息:展示 Android 版本(原型第 5 种显示模式) */
    DEVICE_INFO("display.mode.device.info")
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
        return "DISPLAY_MODE";
    }

    @Override
    public String getGroupContent() {
        return "display.mode"; // 对应国际化资源中的组键
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
