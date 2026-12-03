package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 云机资产及其最新运行画像（OpenAPI schema: PhoneQueryItem）。
 * <p>
 * 所有键固定存在；没有画像或没有采集到的值返回 null。内存、存储、网络流量等大整数以十进制字符串传输，避免精度丢失。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneQueryItem {

    /**
     * 云机类型：1 标准云机，2 高端真机
     */
    private Integer phoneType;

    /**
     * 平台内全局唯一且稳定的云机编码
     */
    private String phoneCode;

    /**
     * 云机运行所在板卡的全局唯一编码
     */
    private String boardCode;

    /**
     * 云机采用的预定义机型编码；未绑定机型时为 null
     */
    private String phoneModelCode;

    /**
     * 云机采用的预定义机型名称；未绑定机型时为 null
     */
    private String phoneModelName;

    /**
     * 创建云机容器所用镜像的名称
     */
    private String imageName;

    /**
     * 创建云机容器所用镜像的标签
     */
    private String imageTag;

    /**
     * 云机在所属板卡内从 1 开始的槽位序号
     */
    private Integer slotIndex;

    /**
     * 云机容器的 IPv4 或 IPv6 地址
     */
    private String ipAddress;

    /**
     * 云机运行状态。0=UNKNOWN（未知），1=STARTING（启动中），2=RUNNING（运行中），3=SHUTDOWN（已停机），4=ERROR（异常）；没有画像时为 null
     */
    private Integer status;

    /**
     * 云机最近一次上报的在线状态；没有画像时为 null
     */
    private Boolean online;

    /**
     * 在线状态最后变化时间，RFC 3339 格式
     */
    private String onlineChangedAt;

    /**
     * 运行状态最后变化时间，RFC 3339 格式
     */
    private String statusChangedAt;

    /**
     * 云机本次启动时间，RFC 3339 格式
     */
    private String bootAt;

    /**
     * 最新运行画像的采集时间，RFC 3339 格式
     */
    private String reportedAt;

    /**
     * CPU 使用率百分比；多核并行时可超过 100
     */
    private Double cpuUsagePercent;

    /**
     * 内存已用字节数，以十进制字符串传输
     */
    private String memoryUsed;

    /**
     * 内存限制字节数，以十进制字符串传输
     */
    private String memoryLimit;

    /**
     * 内存使用率百分比，范围 0～100
     */
    private Double memoryUsagePercent;

    /**
     * 容器累计接收字节数，以十进制字符串传输
     */
    private String networkRx;

    /**
     * 容器累计发送字节数，以十进制字符串传输
     */
    private String networkTx;

    /**
     * 容器累计块设备读取字节数，以十进制字符串传输
     */
    private String blockRead;

    /**
     * 容器累计块设备写入字节数，以十进制字符串传输
     */
    private String blockWrite;

    /**
     * 数据卷已用字节数，以十进制字符串传输
     */
    private String storageUsed;

    /**
     * 数据卷配额字节数，以十进制字符串传输
     */
    private String storageLimit;

    /**
     * 容器观察到的 GPU 当前频率，单位 Hz，以十进制字符串传输
     */
    private String gpuCurrentFrequencyHz;

    /**
     * GPU 使用率百分比，范围 0～100
     */
    private Double gpuUsagePercent;

    /**
     * 云机实际出口 IPv4 或 IPv6 地址
     */
    private String egressIp;

    /**
     * 去重后的当前前台应用包名数组，最多 100 项；无法采集时为 null
     */
    private List<String> foregroundApps;

    /**
     * Android ro.product.brand 实际值
     */
    private String brand;

    /**
     * Android ro.product.manufacturer 实际值
     */
    private String manufacturer;

    /**
     * Android 实际机型
     */
    private String model;

    /**
     * Android 实际系统版本
     */
    private String androidVersion;

    /**
     * Android 实际 SDK/API Level
     */
    private Integer androidApiLevel;

    /**
     * Android 实际构建指纹
     */
    private String buildFingerprint;

    /**
     * Android 安全补丁级别，完整日期格式
     */
    private String securityPatch;

    /**
     * 实际屏幕宽度，单位像素
     */
    private Integer screenWidth;

    /**
     * 实际屏幕高度，单位像素
     */
    private Integer screenHeight;

    /**
     * 云机当前 IANA 时区标识，例如 Asia/Shanghai
     */
    private String timezone;

    /**
     * 云机当前语言区域标识，例如 zh-CN
     */
    private String locale;

    /**
     * 云机资产创建时间，RFC 3339 格式
     */
    private String createdAt;

    /**
     * 云机资产最后更新时间，RFC 3339 格式
     */
    private String updatedAt;

    /**
     * 出口 IP 地域，仅出口 IP 对应的国家或地区名称，不包含省州或城市；未查询成功时为 null
     */
    private String egressIpRegion;

    /**
     * 云机所属机房名称，关联缺失时为 null
     */
    private String idcName;

    /**
     * 关联镜像的 Android 版本字典值；缺失时为 null，字段固定存在
     */
    private String imageAndroidVersion;

    /**
     * 镜像 Android 版本名称；按 android_version 字典匹配，匹配不到或 label 为 null 时返回 imageAndroidVersion 原值；版本值缺失时为 null，字段固定存在
     */
    private String imageAndroidVersionLabel;
}
