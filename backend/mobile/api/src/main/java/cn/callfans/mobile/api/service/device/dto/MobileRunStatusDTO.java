package cn.callfans.mobile.api.service.device.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

@Data
public class MobileRunStatusDTO extends BaseEntity {
    private static final long serialVersionUID = -1296415115699240974L;

    private Long id;

    private String deviceIp;

    private String devicePort;

    private String deviceStatus;

    private String nodeId;

    private String nodeIp;

    /**
     * 代理ADB链接IP
     */
    private String proxyIp;

    /**
     * 设备编号-->镜像ID
     */
    private String deviceCode;

    /**
     * imei码
     */
    private String imei;

}
