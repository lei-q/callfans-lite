package cn.callfans.mobile.api.service.device.param;

import cn.callfans.commons.core.domain.BaseEntity;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

@Data
public class AddMobileDeviceParam implements Serializable {
    private static final long serialVersionUID = 1L;
    /**
     * 设备编号(容器编号)
     */
    private String deviceCode;

    /**
     * 设备型号
     */
    private String deviceMode;

    /**
     * 系统版本
     */
    private String systemVersion;

    /**
     * 设备名称
     */
    private String deviceName;

    /**
     * 设备类别（apply、huawei、oppo等）
     */
    private String deviceCategory;

    /**
     * 厂商
     */
    private String manufacturer;

    /**
     * 设备状态（OFFLINE:离线，ONLINE:在线，SHUTDOWN:关机）
     */
    private String deviceStatus;

    /**
     * 分辨率
     */
    private String resolutionRatio;

//    /**
//     * 服务器主键ID
//     */
//    private Long armId;

//    /**
//     * 节点编号
//     */
//    private Long nodeId;

//    /**
//     * 节点IP地址
//     */
//    private String nodeIp;

    /**
     * 设备宿主机Ip地址
     */
    private String deviceIp;

    /**
     * 设备MAC地址
     */
    private String deviceMac;

    /**
     * 端口号
     */
    private String devicePort;

//    /**
//     * 链接IP
//     */
//    private String connIp;
//
//    /**
//     * 链接端口
//     */
//    private String connPort;

//    /**
//     * 镜像序列码
//     */
//    private Integer conIdx;

    /**
     * 设备序号
     */
    private String deviceNo;

    /**
     * 设备别名
     */
    private String deviceAliases;

//    /**
//     * 设备序号-组合
//     */
//    private String deviceIdx;

    /**
     * imei
     */
    private String imei;

    /**
     * 品牌
     */
    private String brand;

    /**
     * 手机序列号
     */
    private String serialNumber;

    /**
     * 序号
     */
    private String sn;

    /**
     * 电量
     */
    private String battery;
}

