package cn.callfans.social.api.config.api.enums;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 项目详情 · 设备状态摘要(由"已绑定设备中可用占比"聚合得到)。
 * <p>4 个状态机:
 * <ul>
 *   <li>{@link #ALL_AVAILABLE} — 项目下所有绑定设备均满足 6 条件(已初始化 / 在线 / ADB 通 / 检测成功 / 代理开 / 未禁用)</li>
 *   <li>{@link #PARTIAL} — 至少一台可用 + 至少一台不可用</li>
 *   <li>{@link #UNAVAILABLE} — 项目下所有设备都不可用</li>
 *   <li>{@link #NONE} — 项目下没有任何绑定设备</li>
 * </ul>
 *
 * @author lja
 * @since 2026-09-03
 */
@Getter
@AllArgsConstructor
public enum DeviceStatus implements BaseEnum<String> {

    /** 全部可用 */
    ALL_AVAILABLE("device.status.all.available"),
    /** 部分可用 */
    PARTIAL("device.status.partial"),
    /** 全部不可用 */
    UNAVAILABLE("device.status.unavailable"),
    /** 无设备 */
    NONE("device.status.none")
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
        return "DEVICE_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "device.status";
    }

    @Override
    public String getContent() {
        return i18nKey;
    }
}
