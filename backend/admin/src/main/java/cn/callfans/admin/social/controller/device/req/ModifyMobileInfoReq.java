package cn.callfans.admin.social.controller.device.req;

import cn.callfans.commons.core.domain.BaseDO;
import jakarta.validation.constraints.NotNull;
import lombok.*;

/**
 * @描述：更新设备信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年01月17日 14:31
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Builder
public class ModifyMobileInfoReq extends BaseDO {

    /**
     * 设备编号
     */
    @NotNull(message = "设备编号不可为空")
    private String deviceId;

    /**
     * 设备别名
     */
    private String deviceAliases;
}
