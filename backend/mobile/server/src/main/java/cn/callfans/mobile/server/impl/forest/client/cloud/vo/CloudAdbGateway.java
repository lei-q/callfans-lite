package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 公开 SSH 网关端点及钉住的服务器公钥（OpenAPI schema: AdbGateway）。
 * <p>
 * 建立 SSH 前须把 hostKey 保存到 known_hosts 并启用 StrictHostKeyChecking；hostKey 不是认证密码。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudAdbGateway {

    /**
     * 网关 DNS 名称或 IP
     */
    private String host;

    /**
     * SSH 端口，范围 1～65535
     */
    private Integer port;

    /**
     * Ed25519 SSH 公钥
     */
    private String hostKey;
}
