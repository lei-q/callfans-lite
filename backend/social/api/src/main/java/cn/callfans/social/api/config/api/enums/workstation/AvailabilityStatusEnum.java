package cn.callfans.social.api.config.api.enums.workstation;

import cn.callfans.commons.config.BaseEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 设备可用性(矩阵总览设备卡 · 整卡底色:不可用)。
 *
 * <p>判定口径:命中任一 {@link UnavailableReasonEnum} 即为 UNAVAILABLE;
 * 否则 AVAILABLE。
 *
 * @author lja
 * @since 2026-09-07
 */
@Getter
@AllArgsConstructor
public enum AvailabilityStatusEnum implements BaseEnum<String> {
    /** 正常:设备可用,当前用户有权限。 */
    AVAILABLE("availability.status.available"),
    /** 不可用:isLock=true 运营标记禁用 / 隔离 / 锁机。 */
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