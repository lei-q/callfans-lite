package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.Data;

import java.util.List;

/**
 * 代理路由策略。
 * <p>
 * 默认流量走代理，应用或目标地址任意命中即直连。省略或传空数组表示清除此前名单并使用全量代理。
 *
 * @author everyBody
 */
@Data
public class CloudProxyRoutingPolicy {

    /**
     * 绕过代理、直接联网的应用包名，每项一个包名
     */
    private List<String> bypassPackages;

    /**
     * 绕过代理、直接访问的目标 IPv4 地址，每项一个地址
     */
    private List<String> bypassDestinations;
}
