package cn.callfans.social.api.config.api.enums.workstation;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 设备可用性(矩阵总览设备卡 · 整卡底色:不可用)。
 *
 * <p>判定口径与顶部「不可用」统计 / 设备状态筛选一致:
 * 命中任一 {@link UnavailableReasonEnum}(锁定 / 未新机 / 无代理 / ADB 无响应)
 * 即为 {@link #UNAVAILABLE};当前用户无权限为 {@link #PERMISSION_DENIED};否则 {@link #AVAILABLE}。
 *
 * @author lja
 * @since 2026-09-07
 */
@Getter
@AllArgsConstructor
public enum AvailabilityStatusEnum implements BaseEnum<String> {
    /** 正常:设备可用,当前用户有权限。 */
    AVAILABLE("availability.status.available"),
    /** 结构性不可用:锁定 / 未新机 / 无代理 / ADB 无响应(与 stats.unavailable 同口径)。 */
    UNAVAILABLE("availability.status.unavailable"),
    /** 权限问题:当前用户没被分配该设备(hasPermission=false)。 */
    PERMISSION_DENIED("availability.status.permission.denied")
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
        return "AVAILABILITY_STATUS";
    }

    @Override
    public String getGroupContent() {
        return "availability.status";
    }
}