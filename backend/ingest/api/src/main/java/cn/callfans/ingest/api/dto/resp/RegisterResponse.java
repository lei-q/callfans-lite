package cn.callfans.ingest.api.dto.resp;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * POST /v1/devices/register 注册响应（契约 §3.1）
 * v0.2 免 token：token 仍然签发并返回，客户端可选保存；鉴权开关关闭时，服务端不校验 Authorization 头。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class RegisterResponse {

    /** 服务端确认的设备 ID */
    private String deviceId;

    /** 设备注册状态：ACTIVE / PENDING（首次注册为 ACTIVE 还是 PENDING 由服务端配置决定） */
    private String status;

    /** 签发给客户端的 Bearer token（v0.2 不校验但仍然返回，便于二期恢复鉴权时客户端零改造） */
    private String token;

    /** token 过期时间（ISO-8601，UTC） */
    private Instant tokenExpiresAt;

    /** 服务端下发的当前 configVersion（客户端用来决定是否需要主动拉配置） */
    private Integer configVersion;

    /**
     * 绑定后的平台设备 ID（{@code mobile_device.id}）。
     *
     * <p>客户端未上报、但本次注册按来源 IP 唯一匹配到平台设备时，服务端会完成
     * {@code rx_device.platform_device_id} 回填并在本字段返回；客户端可持久化后
     * 在后续心跳/上送中继续上报。无法唯一匹配时为 null。</p>
     */
    private Long platformDeviceId;
}
