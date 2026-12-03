package cn.callfans.social.api.config.api.vo.network;

import lombok.Data;

@Data
public class ProxySplitLinkVO {
    /**
     * 代理ip
     */
    private String proxyLinkIp;

    /**
     * 代理端口
     */
    private String proxyLinkPort;

    /**
     * 用户名
     */
    private String username;

    /**
     * 密码
     */
    private String password;
}
