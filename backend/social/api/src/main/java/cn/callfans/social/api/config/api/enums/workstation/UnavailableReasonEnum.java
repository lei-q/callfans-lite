package cn.callfans.social.api.config.api.enums.workstation;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 设备不可用原因(矩阵总览设备卡 · UNAVAILABLE 命中原因)。
 *
 * <p>判定口径与 {@code MatrixQueryServiceImpl#classifyAvailability} / 顶部「不可用」统计一致
 * (详见 {@code MatrixQueryServiceImpl#resolveAvailability}):
 * <ul>
 *   <li>{@link #MANUALLY_MARKED}   —— {@code mobile_device.is_lock = true}(运维手动锁定)</li>
 *   <li>{@link #NOT_REFRESHED}     —— {@code mobile_device.deployed = false}(未执行一键新机)</li>
 *   <li>{@link #NO_PROXY}          —— 设备未关联任何代理;或关联了代理但代理未启用</li>
 *   <li>{@link #ADB_UNRESPONSIVE}  —— ADB 探测不通,或降级时 {@code conn_ip} 为空</li>
 * </ul>
 *
 * @author lja
 * @since 2026-09-07
 */
@Getter
@AllArgsConstructor
public enum UnavailableReasonEnum implements BaseEnum<String> {
    MANUALLY_MARKED("availability.reason.manually.marked"),
    NOT_REFRESHED("availability.reason.not.refreshed"),
    NO_PROXY("availability.reason.no.proxy"),
    ADB_UNRESPONSIVE("availability.reason.adb.unresponsive")
    ;

    private final String i18nKey;

    @Override
    public String getValue() {
        return this.name();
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
        return "UNAVAILABLE_REASON";
    }

    @Override
    public String getGroupContent() {
        return "availability.reason";
    }
}