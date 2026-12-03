package cn.callfans.social.api.config.api.dto.account;

import lombok.Data;

import java.util.List;

@Data
public class DeviceEnableDTO {
    /**
     * 容器（设备）ID 集合
     */
    private String deviceId;

    /**
     * 容器（设备）IP
     */
    private String deviceIp;

    /**
     * 账号 ID 集合
     */
    private List<String> accountIds;

    /**
     * 代理（网络）id
     */
    private String proxyId;
}
