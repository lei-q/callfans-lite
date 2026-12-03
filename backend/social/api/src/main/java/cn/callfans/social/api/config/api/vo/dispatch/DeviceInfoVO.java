package cn.callfans.social.api.config.api.vo.dispatch;

import lombok.Data;

@Data
public class DeviceInfoVO {
    /**
     * 设备ID
     */
    private String deviceId;
    /**
     * 设备IP
     */
    private String deviceIp;

    /**
     * 账号名称
     */
    private String accountName;
}
