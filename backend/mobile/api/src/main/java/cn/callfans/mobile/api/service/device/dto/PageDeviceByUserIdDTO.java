package cn.callfans.mobile.api.service.device.dto;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

@Data
public class PageDeviceByUserIdDTO extends BaseEntity {
    /**
     * 设备id
     */
    private String deviceId;

    /**
     * 设备ip
     */
    private String deviceIp;

    /**
     * 锁定
     */
    private Boolean isLock;
}
