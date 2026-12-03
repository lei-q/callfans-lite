package cn.callfans.social.api.config.api.dto.workstation;

import cn.callfans.social.api.config.api.enums.workstation.AvailabilityStatusEnum;
import cn.callfans.social.api.config.api.enums.workstation.UnavailableReasonEnum;
import lombok.Data;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * 设备可用性(矩阵总览设备卡 · 整卡底色:不可用)。
 * <p>挂在 {@link DeviceVO#availability} 上,UNAVAILABLE 时返回原因列表;
 * AVAILABLE 时原因列表为空。
 *
 * @author lja
 * @since 2026-09-07
 */
@Data
@Accessors(chain = true)
public class DeviceAvailabilityVO {

    /**
     * 可用性枚举:AVAILABLE / UNAVAILABLE(业务用)。
     */
    private AvailabilityStatusEnum status;

    /**
     * 不可用原因列表(UNAVAILABLE 时非空;AVAILABLE 时为空列表)。
     * <p>枚举顺序即后端判定顺序:MANUALLY_MARKED → NOT_REFRESHED → NO_PROXY。
     */
    private List<UnavailableReasonEnum> unavailableReasons;

    /**
     * 可用性的 i18n 翻译(展示用),取 {@code status.getContent()}。
     */
    private String statusText;
}