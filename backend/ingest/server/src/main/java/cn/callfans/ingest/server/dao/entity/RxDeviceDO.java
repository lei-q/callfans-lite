package cn.callfans.ingest.server.dao.entity;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 设备注册表（rx_device）
 * v0.2 免 token：设备合法判定 = 注册表存在 + status=ACTIVE + X-Device-Id 头格式正确
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("rx_device")
public class RxDeviceDO extends BaseDO {

    /** 设备唯一 ID（32 位小写 hex，主键） */
    @TableId(value = "device_id", type = IdType.INPUT)
    private String deviceId;

    /** 平台设备 ID（mobile_device.id，bigint），App 上报；空 = 尚未绑定平台设备 */
    private Long platformDeviceId;

    /** 设备名称（客户端上报，可空） */
    private String deviceName;

    /** 操作系统：android / ios / harmony / other */
    private String os;

    /** App 版本号 */
    private String appVersion;

    /** 系统版本号 */
    private String osVersion;

    /** 设备型号 */
    private String model;

    /** 客户端自报的局域网 IP（最近一次注册/心跳） */
    private String lanIp;

    /** 设备首次活跃时间（客户端上报，毫秒 epoch ms 转换） */
    private LocalDateTime firstSeenAt;

    /** 客户端完整设备档案快照（JSON：厂商/品牌/机型代号/Build 指纹/ROM/ABI/屏幕/内存/区域等） */
    private String profileJson;

    /** 设备状态：ACTIVE / DISABLED / PENDING / DELETED */
    private String status;

    /** 首次注册时间 */
    private LocalDateTime firstRegisteredAt;

    /** 最近一次心跳时间 */
    private LocalDateTime lastHeartbeatAt;

    /** 最近一次上送时间 */
    private LocalDateTime lastIngestAt;

    /** 累计上送事件条数 */
    private Long totalEventsIngested;

    /** 累计上送事件被拒条数 */
    private Long totalEventsRejected;

    /** 最近一次上送时的来源 IP（审计用） */
    private String lastIngestIp;

    /** 最近一次上送时的 User-Agent（审计用） */
    private String lastIngestUa;

    /** 注册来源：manual / api / import */
    private String registeredBy;

    // ---------- 客户端健康字段（来自 HeartbeatRequest，V7 新增） ----------

    /** 最近一次心跳上报的通知监听连接状态（null=客户端未上报） */
    private Boolean nlsConnected;

    /** 通知使用权是否已授予（null=客户端未上报） */
    private Boolean permissionGranted;

    /** 是否已忽略电池优化（root 后自设置） */
    private Boolean batteryOptimizationIgnored;

    /** 本地待上送队列积压条数 */
    private Integer queueDepth;

    /** 队列中最旧事件等待时长（毫秒） */
    private Long oldestPendingAgeMs;

    /** 最近一次成功上送时间 */
    private java.time.LocalDateTime lastUploadAt;
}
