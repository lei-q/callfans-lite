package cn.callfans.mobile.api.service.device.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

/**
 * @描述：获取未使用设备信息
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月09日 14:07
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
public class PageUnusedDeviceDTO extends BaseEntity {

    private Long orgId;

    private String appId;

    private String appType;

    private String armId;

    private String nodeId;

    private String nodeIp;

    private String deviceId;

    private String devicePort;

    private String deviceIp;

    private String appAccount;

    private String proxyIp;

    private String deviceIdx;

    private String deviceNo;

    private String chipType;

    private String deviceAliases;
}
