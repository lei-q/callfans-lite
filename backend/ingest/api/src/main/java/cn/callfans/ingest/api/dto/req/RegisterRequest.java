package cn.callfans.ingest.api.dto.req;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

import java.time.Instant;

import static cn.callfans.ingest.api.constant.IngestConstants.DEVICE_ID_REGEX;

/**
 * POST /v1/device/register 注册请求（契约 §3.1）
 */
@Data
public class RegisterRequest {

    @NotBlank(message = "deviceId 不能为空")
    @Pattern(regexp = DEVICE_ID_REGEX, message = "deviceId 必须为 32 位小写 hex")
    private String deviceId;

    /**
     * 平台设备 ID（mobile_device.id，bigint）。
     *
     * <p>采集端自生成的 32 位 hex deviceId 与平台设备体系没有交集，前端（平台后台）
     * 只认这个 bigint ID，因此由 App 在部署绑定时把平台设备 ID 上报上来，
     * 服务端存入 rx_device.platform_device_id 作为两套 ID 的唯一映射。
     * 未绑定时为空，推送照常进行但标记 bound=false。</p>
     */
    private Long platformDeviceId;

    /** 客户端版本号（含 build，如 "1.0(1)"），无 appVersion 时作为兜底 */
    private String clientVersion;

    /** 客户端 schemaVersion，当前仅支持 1 */
    private Integer schemaVersion;

    /** Android SDK 版本（Build.VERSION.SDK_INT） */
    private Integer androidSdk;

    /** 设备名称（可选，最长 64） */
    private String deviceName;

    /** 操作系统：android / ios / harmony / other */
    private String os;

    /** App 版本号 */
    private String appVersion;

    /** 系统版本号 */
    private String osVersion;

    /** 设备型号（如 "Pixel 8 Pro"） */
    private String model;

    /** 设备首次活跃时间（毫秒 epoch ms） */
    private Long firstSeenAt;

    /** 客户端所在局域网 IP（可选，客户端自报，仅作运维参考） */
    private String lanIp;

    /**
     * 客户端完整设备档案（厂商/品牌/机型代号/Build 指纹/ROM/ABI/屏幕/内存/区域等），
     * 服务端整体存入 rx_device.profile_json，不做逐字段建列。
     */
    private JsonNode profile;
}
