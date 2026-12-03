package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 板卡资产、所属机房、板卡型号架构、当前绑定云机规格及最新运行画像（OpenAPI schema: BoardQueryItem）。
 * <p>
 * 所有键固定存在；缺失关联或未采集值返回 null。内存与存储字节数等大整数以十进制字符串传输，避免精度丢失。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudBoardQueryItem {

    /**
     * 平台内全局唯一且稳定的板卡编码
     */
    private String boardCode;

    /**
     * 板卡硬件序列号
     */
    private String serialNumber;

    /**
     * 板卡管理网卡 MAC 地址，采用冒号分隔的十六进制文本
     */
    private String macAddress;

    /**
     * 板卡管理网络的 IPv4 或 IPv6 地址
     */
    private String ipAddress;

    /**
     * 板卡采用的板卡型号编码
     */
    private String boardModelCode;

    /**
     * 板卡当前绑定的云机资源规格编码；可通过修改板卡云机规格接口变更
     */
    private String phoneSpecCode;

    /**
     * 机房名称，通过板卡所属服务器及集群关联机房；关联缺失时为 null
     */
    private String idcName;

    /**
     * CPU 架构，读取板卡型号的 cpuArchitecture，如 arm64；未维护或关联缺失时为 null
     */
    private String cpuArchitecture;

    /**
     * 板卡分配到期时间；null 表示长期分配。采用 RFC 3339、Asia/Shanghai 时区偏移及固定三位毫秒
     */
    private String allocationExpiresAt;

    /**
     * 板卡当前绑定的云机规格，包含开数和单台云机配额；规格停用仍展示，关联缺失时为 null
     */
    private CloudBoardPhoneSpec phoneSpec;

    /**
     * 板卡生命周期状态。1=AVAILABLE（待分配），2=ALLOCATED（已分配），3=FAULT（故障），4=MAINTENANCE（维护中）；异常缺失时为 null
     */
    private Integer status;

    /**
     * 最近一次上报的在线状态；没有画像时为 null
     */
    private Boolean online;

    /**
     * 在线状态最后变化时间，RFC 3339 格式
     */
    private String onlineChangedAt;

    /**
     * 最新运行画像的采集时间，RFC 3339 格式
     */
    private String reportedAt;

    /**
     * 板卡宿主操作系统主机名
     */
    private String hostname;

    /**
     * 板卡宿主操作系统版本
     */
    private String osVersion;

    /**
     * 板卡宿主操作系统内核版本
     */
    private String kernelVersion;

    /**
     * 板卡 Docker Engine 支持的 API 版本
     */
    private String dockerApiVersion;

    /**
     * 板卡 Docker Engine 版本
     */
    private String dockerVersion;

    /**
     * 板卡宿主系统本次启动时间，RFC 3339 格式
     */
    private String bootAt;

    /**
     * 板卡宿主 CPU 型号
     */
    private String cpuModel;

    /**
     * 板卡宿主逻辑 CPU 核数
     */
    private Integer cpuCores;

    /**
     * 板卡宿主物理 CPU 核数
     */
    private Integer cpuPhysicalCores;

    /**
     * 板卡宿主内存总字节数，以十进制字符串传输
     */
    private String memoryTotal;

    /**
     * 板卡宿主内存已用字节数，以十进制字符串传输
     */
    private String memoryUsed;

    /**
     * 板卡宿主存储总字节数，以十进制字符串传输
     */
    private String storageTotal;

    /**
     * 板卡宿主存储已用字节数，以十进制字符串传输
     */
    private String storageUsed;

    /**
     * 板卡资产创建时间，RFC 3339 格式
     */
    private String createdAt;

    /**
     * 板卡资产最后更新时间，RFC 3339 格式
     */
    private String updatedAt;

    /**
     * 板卡已购买支持的云机类型：1 标准云机，2 高端真机
     */
    private List<Integer> phoneTypes;

    /**
     * 云机类型；null 表示未设置。1=标准云机，2=高端真机
     */
    private Integer phoneType;
}
