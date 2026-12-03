package cn.callfans.social.api.config.api.vo.account;

import lombok.Data;

import java.util.List;

@Data
public class AssociationDeviceInfoVO {
    /**
     * 设备ip
     */
    private String deviceIp;

    /**
     * 分组信息
     */
    private List<String> suiteNames;

    /**
     * 网络代理
     */
    private String proxy;

    /**
     * 代理关联 id
     */
    private String assId;

    /**
     * 代理 ip
     */
    private String proxyIp;

    /**
     * 代理地区
     */
    private String area;

    /**
     * 代理id
     */
    private String proxyId;

    /**
     * 账号信息
     */
    private List<AccountInfosVO> accountInfos;

    /**
     * 设备版本
     */
    private String deviceVersion;

    /**
     * 设备 id
     */
    private String deviceId;

    /**
     * 设备状态
     */
    private String deviceStatus;

    /**
     * 连接 ip
     */
    private String connIp;

    /**
     * 连接端口
     */
    private String connPort;

    /**
     * 风险颜色
     */
    private String riskColor;

    /**
     * 风险提示
     */
    private String riskTip;

    /**
     * 设备品牌
     */
    private String brand;

    /**
     * 代理状态
     */
    private String proxyStatus;
}


