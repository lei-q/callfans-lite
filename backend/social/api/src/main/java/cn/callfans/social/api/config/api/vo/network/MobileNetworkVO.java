package cn.callfans.social.api.config.api.vo.network;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.MobileNetworkEnum;
import cn.callfans.social.api.config.api.enums.ProtocolTypeEnum;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
public class MobileNetworkVO extends BaseDO {
    /**
     * 主键ID
     */
    private String id;

    /**
     * IP地址
     */
    private String ip;

    /**
     * 地区（如：北京、旧金山）
     */
    private String area;

    /**
     * 节点信息
     */
    private List<PhoneInfo> phones;

    /**
     * 协议类型（如HTTP/HTTPS、TCP/UDP）
     */
    private ProtocolTypeEnum agreement;

    /**
     * 协议类型名称
     */
    private String agreementName;

    /**
     * 网络状态 BINDING(已绑定)/ARREARAGE(欠费)/LEISURE(空闲)/INVALID(无效)
     */
    private MobileNetworkEnum networkStatus;

    /**
     * 网络状态名称
     */
    private String networkStatusName;

    /**
     * 过期时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime expirationTime;

    /**
     * 网络链接URL
     */
    private String networkLink;

    /**
     * 是否临近过期
     */
    private Boolean isNearExpire;

    /**
     * 代理操作状态(true 开启 false 关闭)
     */
    private Boolean operationStatus;

    /**
     * 备注
     */
    private String remark;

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

    /**
     * 分组id（一个代理可属于多个分组）
     */
    private List<String> suiteId;
    /**
     * 分组名称（一个代理可属于多个分组）
     */
    private List<String> suiteName;

    /**
     * 关联账号名称
     */
    private List<String> appAccounts;

    /**
     * 风险提示
     */
    private String riskTips;

    /**
     * 颜色
     */
    private String color;

    /**
     * 剩余天数
     */
    private String surplusDays;

    /**
     * 天数颜色
     */
    private String surplusDaysColor;

    /**
     * 绑定数量
     */
    private String bandingCount;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 代理连接是否可用
     */
    private Boolean available;

    @EqualsAndHashCode(callSuper = true)
    @Data
    @Builder
    public static class PhoneInfo extends BaseDO {
        /**
         * 关联主键
         */
        private String assId;
        /**
         * 设备id
         */
        private String phoneId;
        /**
         * 设备ip
         */
        private String phoneIp;

        /**
         * 设备序号
         */
        private String deviceIdx;

        /**
         * 设备号
         */
        private String deviceNum;

        /**
         * 设备别名
         */
        private String deviceAliases;

        /**
         * 连接 ip
         */
        private String connIp;

        /**
         * 连接端口
         */
        private String connPort;

        /**
         * 状态
         */
        private String deviceStatus;
    }
}
