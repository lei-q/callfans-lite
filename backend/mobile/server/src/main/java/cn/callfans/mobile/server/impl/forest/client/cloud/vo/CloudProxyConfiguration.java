package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.Data;

/**
 * 代理配置。
 * <p>
 * 协议必选；IPv4 或 DNS 主机名，无 scheme/路径。用户名和密码必须同时提供或同时为空。
 *
 * @author everyBody
 */
@Data
public class CloudProxyConfiguration {

    /**
     * 代理协议：1 SOCKS5，2 HTTP CONNECT
     */
    private Integer protocol;

    /**
     * 代理主机，IPv4 或 DNS 主机名
     */
    private String host;

    /**
     * 代理端口
     */
    private Integer port;

    /**
     * 代理用户名
     */
    private String username;

    /**
     * 代理密码
     */
    private String password;
}
