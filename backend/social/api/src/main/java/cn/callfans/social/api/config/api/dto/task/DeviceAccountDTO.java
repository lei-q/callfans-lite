package cn.callfans.social.api.config.api.dto.task;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * @描述：获取设备及设备下账号信息
 * @創建人： Harman/Kardon
 * @創建時間：2025年03月31日 17:25
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class DeviceAccountDTO extends BaseDO {

    private Long deviceId;

    private String deviceIp;

    private String deviceIdx;

    private String deviceAliases;

    private Long accId;

    private String appAccount;

    private Long suiteId;

}
