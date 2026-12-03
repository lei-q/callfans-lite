package cn.callfans.social.api.config.api.dto.network;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.enums.AccountSortTypeEnum;
import cn.callfans.social.api.config.api.entities.MobileNetwork;
import lombok.Data;

import java.util.List;

@Data
public class MobileNetworkPageDTO extends Page<MobileNetwork> {
    /**
     * IP地址
     */
    private String ip;

    /**
     * 地区
     */
    private String area;

    /**
     * 地区（如：北京、旧金山）
     */
    private List<String> areas;

    /**
     * 节点IP
     */
    private String phoneIp;

    /**
     * 协议类型（如HTTP/HTTPS、TCP/UDP）
     */
    private String agreement;

    /**
     * 网络状态（LEISURE/IN_USE/MAINTENANCE）
     */
    private String networkStatus;

    /**
     * 待续费
     */
    private Boolean isNearExpire = Boolean.FALSE;

    /**
     * 代理
     */
    private String proxy;

    /**
     * 排序条件   1. 按风险排序（低风险的靠上）   2. 按录入时间排序（新录入的先显示）
     */
    private AccountSortTypeEnum sortType;

    /**
     * 分组id
     */
    private List<String> suiteIds;

    /**
     * 设备 ID 集合:只查绑定了这些设备的网络配置。
     * <p>链路 {@code social_mobile_network_association.phone_id IN (deviceIds) AND deleted=0 →
     * networkId → social_mobile_network};任一设备命中即保留该网络。
     * <p>前端以字符串数组形式提交(防 JS 长整数丢精度);为空 / null 时不参与过滤。
     */
    private List<String> deviceIds;

    /**
     * 代理id集合
     */
    private List<String> proxyIds;

    @Override
    public MobileNetwork toEntity() {
        return super.convert2entity(this, MobileNetwork.class);
    }
}
