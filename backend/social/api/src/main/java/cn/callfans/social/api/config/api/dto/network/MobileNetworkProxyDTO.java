package cn.callfans.social.api.config.api.dto.network;

import lombok.Data;

import java.util.List;

@Data
public class MobileNetworkProxyDTO {

    /**
     * 网络id
     */
    private String networkId;

    /**
     * 代理操作状态(true 开启 false 关闭)
     */
    private Boolean operationStatus;

    /**
     * 解绑ids
     */
    private List<String> assIds;
}
