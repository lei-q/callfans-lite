package cn.callfans.social.api.config.api.vo.network;

import lombok.Data;

@Data
public class MobileNetworkNodeVO {
    /**
     * 节点IP
     */
    private String deviceIp;
    /**
     * 设备id
     */
    private String deviceId;

    /**
     * 节点是否被绑定 true 是 false 否
     */
    private Boolean disabled;

    /**
     * 锁定
     */
    private Boolean isLock;
}
