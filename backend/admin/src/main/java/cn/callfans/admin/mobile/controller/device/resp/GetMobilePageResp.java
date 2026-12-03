package cn.callfans.admin.mobile.controller.device.resp;

import cn.callfans.mobile.api.service.device.dto.UserInfoVO;
import com.fasterxml.jackson.annotation.JsonFormat;
import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import java.util.Date;
import java.util.List;

/**
 *获取设备分页信息-响应
 */
@Data
public class GetMobilePageResp extends BaseEntity {
    private static final long serialVersionUID = 3333477749936874162L;

    /**
     *设备主键ID
     */
    private String id;

    /**
     *设备编号
     */
    private String deviceCode;

    /**
     *设备型号
     */
    private String deviceMode;

    /**
     *设备名称
     */
    private String deviceName;

    /**
     *设备类别
     */
    private String deviceCategory;

    /**设备序号*/
    private String deviceIdx;
    /**
     *厂商
     */
    private String manufacturer;

    /**
     *设备状态 （ONLINE:在线/ OFFLINE :离线）
     */
    private String deviceStatus;

    /**
     *分辨率
     */
    private String resolutionRatio;

    /**
     *节点编号
     */
    private String nodeId;

    /**
     *设备IP
     */
    private String deviceIp;

    /**
     *链接IP
     */
    private String connIp;

    /**
     *代理IP
     */
    private String proxyIp;

    /**
     *代理端口
     */
    private String proxyPort;
    /**
     * 电量
     */
    private  String battery;
    /**
     * 运营商
     */
    private String netOperator;
    /**
     *端口号
     */
    private String devicePort;

    /**
     *链接端口号
     */
    private String connPort;

    /**
     *系统版本
     */
    private String systemVersion;

    /**
     *关联关系编号
     */
    private String orgId;

    /**
     *创建时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date createTime;

    /**
     *更新时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date updateTime;

    /**
     *imei
     */
    private String imei;

    /**
     *imsi
     */
    private String imsi;

    /**
     *基带
     */
    private String baseBand;

    /**
     *品牌
     */
    private String brand;

    /**
     *集成电路卡识别码
     */
    private String iccid;

    /**
     *设备MAC地址
     */
    private String deviceMac;

    /**
     *序列号
     */
    private String serialNumber;

    /**
     *手机号码 xxx-xxxx-xxxx
     */
    private String phoneNumber;

    /**分组名称*/
    private String suiteName;

    /**
     * sn
     */
    private String sn;

    /**
     * 芯片编码
     */
    private String chipCode;

    /**
     * 芯片名称（云机为云机服务器名称）
     */
    private String chipName;

    /**
     * 槽位序号（云机在板卡上的槽位）
     */
    private Integer conIdx;

    /**
     * 设备编号
     */
    private String deviceNo;

    /**
     * 节点地址（云机为云平台板卡节点地址）
     */
    private String nodeIp;

    /**
     * 是否已部署
     */
    private Boolean deployed;

    /**
     * 区域
     */
    private String armArea;
    /**
     * 是否锁定
     */
    private Boolean isLock;

    /**
     * 备注
     */
    private String remark;

    /**
     * 设备关联状态
     */
    private String relationStatus;

    /**
     * 风险状态
     */
    private String riskStatus;

    /**
     * 用户ID
     */
    private List<UserInfoVO> userInfos;

    /**
     * 所属服务器ip
     */
    private String server;

    /**
     * 创建人
     */
    private String creator;

    /**
     * 设备拥有者
     */
    private String owner;
}
