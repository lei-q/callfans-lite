package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 单台云机的查询结果。
 * <p>
 * 前半部分来自云平台的 {@code POST /open-api/phone/query}（运行画像），
 * 后半部分来自本地的设备表（业务侧的设备编号与 ADB 连接地址）。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneItemVO {

    /**
     * 平台云机编号（phoneCode），全局唯一且稳定
     */
    private String phoneCode;

    /**
     * 云机运行所在板卡的全局唯一编码
     */
    private String boardCode;

    /**
     * 云机类型：1 标准云机，2 高端真机
     */
    private Integer phoneType;

    /**
     * 云机类型名称
     */
    private String phoneTypeLabel;

    /**
     * 运行状态：0 未知、1 启动中、2 运行中、3 已停机、4 异常
     */
    private Integer status;

    /**
     * 运行状态名称
     */
    private String statusLabel;

    /**
     * 在线状态
     */
    private Boolean online;

    /**
     * 云机容器 IP
     */
    private String ipAddress;

    /**
     * 板卡内槽位序号（从 1 开始）
     */
    private Integer slotIndex;

    /**
     * 云机名称（机型名称）
     */
    private String phoneModelName;

    /**
     * 品牌机型编码
     */
    private String phoneModelCode;

    /**
     * 镜像名称
     */
    private String imageName;

    /**
     * 镜像标签
     */
    private String imageTag;

    /**
     * 品牌
     */
    private String brand;

    /**
     * 制造商
     */
    private String manufacturer;

    /**
     * 机型
     */
    private String model;

    /**
     * Android 版本
     */
    private String androidVersion;

    /**
     * Android SDK 版本（API Level）
     */
    private Integer androidApiLevel;

    /**
     * 屏幕宽度（像素）
     */
    private Integer screenWidth;

    /**
     * 屏幕高度（像素）
     */
    private Integer screenHeight;

    /**
     * 时区标识，例如 Asia/Shanghai
     */
    private String timezone;

    /**
     * 机房名称
     */
    private String idcName;

    /**
     * 云机出口 IPv4 地址
     */
    private String egressIp;

    /**
     * 本次启动时间
     */
    private String bootAt;

    /**
     * 运行画像采集时间
     */
    private String reportedAt;

    /**
     * CPU 使用率（百分比）
     */
    private Double cpuUsagePercent;

    /**
     * 内存已用字节数
     */
    private String memoryUsed;

    /**
     * 内存限制字节数
     */
    private String memoryLimit;

    /**
     * 内存使用率（百分比）
     */
    private Double memoryUsagePercent;

    /**
     * 存储已用字节数
     */
    private String storageUsed;

    /**
     * 存储配额字节数
     */
    private String storageLimit;

    /**
     * 容器累计接收字节数
     */
    private String networkRx;

    /**
     * 容器累计发送字节数
     */
    private String networkTx;

    /**
     * 去重后的当前前台应用包名数组
     */
    private List<String> foregroundApps;

    /**
     * 资产创建时间
     */
    private String createdAt;

    /**
     * 资产最后更新时间
     */
    private String updatedAt;

    /**
     * 本地设备编号（{@code mobile_device.id}）。
     * <p>
     * 平台侧只有云机编号，业务侧的操作都用设备编号，这里把两边的编号对上，
     * 调用方不用再自己查一次设备表。
     */
    private String deviceId;

    /**
     * 本地设备名称
     */
    private String deviceName;

    /**
     * 本地设备的 ADB 连接地址，形如 {@code 172.19.0.2:5555}。
     * <p>
     * 取自设备表的 {@code conn_ip} / {@code conn_port}，也就是
     * 「在服务器上 adb connect 时该填的地址」；云机还没建隧道时为 null。
     */
    private String adbAddress;

    /**
     * 本地设备的运行状态（ONLINE / OFFLINE）
     */
    private String deviceStatus;
}
