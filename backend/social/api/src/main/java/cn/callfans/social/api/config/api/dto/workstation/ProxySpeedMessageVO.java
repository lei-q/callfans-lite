package cn.callfans.social.api.config.api.dto.workstation;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 代理速率 WebSocket 推送消息(矩阵总览设备卡 · 网络速率实时刷新)。
 * <p>每测完一个代理即推一条(不等全量),前端按 {@link #deviceId} 匹配设备卡,
 * 直接更新 {@code device.network.proxySpeed} 文案。
 *
 * <p>字段最小集:设备 ID + 代理入口(ip:port)+ 速率字符串。
 * <p>速率字符串与 {@link NetworkSummaryVO#getProxySpeed()} 一致:
 * "95ms" / "timeout" / "测速中"。
 *
 * @author lja
 * @since 2026-09-07
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProxySpeedMessageVO {

    /** 设备 ID(对应 {@link DeviceVO#getId()}) */
    private String deviceId;

    /** 代理入口 IP(对应 {@link NetworkSummaryVO#getProxyIp()}) */
    private String proxyIp;

    /** 代理入口端口(对应 {@link NetworkSummaryVO#getProxyId()},但语义是端口) */
    private int proxyPort;

    /** 速率字符串:"95ms" / "timeout" / "测速中" */
    private String speed;

    /** 代理地区(对应 {@link NetworkSummaryVO#getRegion()},如 "CN" / "1" 等) */
    private String region;
}