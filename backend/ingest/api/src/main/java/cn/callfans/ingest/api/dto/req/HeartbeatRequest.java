package cn.callfans.ingest.api.dto.req;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Pattern;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import static cn.callfans.ingest.api.constant.IngestConstants.DEVICE_ID_REGEX;

/**
 * POST /v1/devices/heartbeat 心跳请求（契约 §4.1）
 * v0.2 免 token：仅需有效 X-Device-Id 头 + 注册表 ACTIVE。
 * 客户端可附带状态信息（可选），否则仅返回 204 No Content。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class HeartbeatRequest {

    /** 确认 deviceId 与头一致（可选校验字段） */
    @Pattern(regexp = DEVICE_ID_REGEX, message = "deviceId 必须为 32 位小写 hex")
    private String deviceId;

    /** 平台设备 ID（mobile_device.id）；随心跳一起上报，用于补绑定与变更 */
    private Long platformDeviceId;

    /** 客户端上报的电量百分比（0-100） */
    private Integer batteryPercent;

    /** 客户端上报的网络类型 */
    private String networkType;

    /** 客户端运行的 App 版本 */
    private String appVersion;

    /** 客户端版本号（含 build） */
    private String clientVersion;

    /** 通知监听服务是否已连接 */
    private Boolean nlsConnected;

    /** 通知使用权是否已授予 */
    private Boolean permissionGranted;

    /** 是否已忽略电池优化 */
    private Boolean batteryOptimizationIgnored;

    /** 本地待上送队列积压条数 */
    private Integer queueDepth;

    /** 队列中最旧事件等待时长（毫秒） */
    private Long oldestPendingAgeMs;

    /** 最近一次采集时间（毫秒 epoch ms） */
    private Long lastCaptureAt;

    /** 最近一次上送时间（毫秒 epoch ms） */
    private Long lastUploadAt;

    /** 24 小时采集条数 */
    private Integer captured24h;

    /** 24 小时正文完整度分布，如 {"FULL":10,"PARTIAL":2,"NONE":1} */
    private JsonNode bodyQuality24h;

    /** 客户端所在局域网 IP */
    private String lanIp;

    /** 客户端设备档案快照（注册时同构，服务端合并到 rx_device.profile_json） */
    private JsonNode profile;
}
