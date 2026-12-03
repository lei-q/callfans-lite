package cn.callfans.social.api.config.api.dto.workstation;

import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 网络地区下拉。数据来自 social_mobile_network(deleted=0),
 * 按 (area + network_status) 聚合,proxyCount 倒序,最多 200 条。
 *
 * @author lja
 * @since 2026-08-27
 */
@Data
@Accessors(chain = true)
public class NetworkOptionVO {
    /** 地区名(area),即筛选项展示文案,也是 networkRegions 入参的取值 */
    private String region;

    /** 国家码;后端当前未填充,恒为空串(Phase 2 补) */
    private String countryCode;

    /** 该地区+状态下的代理条数 */
    private long proxyCount;

    /** 网络状态,取值同 MobileNetworkEnum(LEISURE 空闲 / ARREARAGE 欠费 / INVALID 失效 等) */
    private String status;
}