package cn.callfans.mobile.api.service.device.param;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.*;

/**
 * @描述：绑定或解绑设备
 * @創建人： Harman/Kardon
 * @創建時間：2025年04月27日 11:46
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@EqualsAndHashCode(callSuper = false)
@AllArgsConstructor
@NoArgsConstructor
public class BindingDeviceParam extends BaseEntity {

    private String orgId;

    private String deviceId;

    private String accountId;

    private Long appId;

    private String appType;
}
