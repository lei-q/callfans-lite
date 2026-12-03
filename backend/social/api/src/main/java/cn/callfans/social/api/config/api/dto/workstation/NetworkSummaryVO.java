package cn.callfans.social.api.config.api.dto.workstation;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 网络摘要(仅 NETWORK 显示模式填充,其余模式 DeviceVO.network 为 null)。
 * <p>链路:social_mobile_network_association.phone_id = 设备 ID → network_id → social_mobile_network。
 * 设备没有关联代理时整个对象为 null;一台设备关联多条时取第一条。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Accessors(chain = true)
public class NetworkSummaryVO {

    /**
     * 代理 ip,取 social_mobile_network.ip
     * (与账号管理列表 DeviceVO.proxyIp 同一口径,不是 proxy_link_ip / node_ip)
     */
    private String proxyIp;

    /**
     * 代理 id,即 social_mobile_network.id,字符串防 JS 丢精度
     */
    private String proxyId;

    /** 归属地区(social_mobile_network.area) */
    private String region;

    /** 代理类型,取 social_mobile_network.agreement(ProtocolTypeEnum,如 HTTP / HTTPS / TCP / UDP) */
    private String proxyType;

    /**
     * 代理速率 95ms
     */
    private String proxySpeed;

    /**
     * 代理是否启用;依据 social_mobile_network.operation_status,
     * 取值 true / false(数据库 default 'false'),与 ProxySpeedWebSocketHandler
     * 等处 .eq(operationStatus, "true") 同一口径。
     * operation_status 非 "true" 一律视为未启用(null / 'false' / 其它字符串都按 false 处理)。
     */
    private Boolean proxyEnabled;

}