package cn.callfans.admin.mobile.controller.device.resp;

import cn.callfans.commons.enums.ArmChipEnum;
import com.fasterxml.jackson.annotation.JsonFormat;
import cn.callfans.commons.core.domain.BaseEntity;

import lombok.Data;

import java.util.Date;
/**
 *获取设备详情-响应
 */
@Data
public class GetMobileDetailResp extends BaseEntity {
    private static final long serialVersionUID = 3333477749936874162L;

    /**
     * 设备主键ID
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
    private String category;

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
     *设备端口号
     */
    private String devicePort;

    /**
     *链接IP
     */
    private String connIp;

    /**
     *链接端口号
     */
    private String connPort;

    /**
     *代理IP
     */
    private String proxyIp;

    /**
     *代理端口号
     */
    private String proxyPort;

    /**
     *系统版本
     */
    private String systemVersion;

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
     *镜像版本
     */
    private String imgVersion;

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

    /**
     * 电量
     */
    private  String battery;
    /**
     * 运营商
     */
    private String netOperator;

    /**
     * 产品类型
     */
    private ArmChipEnum productType;

    private String sn;

    /**
     * 芯片编码
     */
    private String chipCode;

    /**
     * 芯片名称
     */
    private String chipName;

    public void setDevicePort(String devicePort) {
        this.devicePort = "5555";
        this.proxyPort = devicePort;
    }
}
