package cn.callfans.social.api.config.api.dto.network;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor

public class NetworkLinkDTO {

    /**
     * 网络链接
     */
    private String networkLink;

    /**
     * 协议
     */
    private String agreement;

    private String proxyLinkIp;

    private String proxyLinkPort;

    private String username;

    private String password;
}
