package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * ADB 授权创建请求（OpenAPI schema: AdbCreateRequest）。
 * <p>
 * 目标必须通过真实隔离检查，租户必须有并发额度；同一 AK、租户及相同参数的创建由 idempotencyKey 保证幂等。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CloudAdbCreateRequest {

    /**
     * 当前 AK 租户的云机业务编号；最长 64 位，仅允许字母、数字、下划线和连字符
     */
    private String phoneCode;

    /**
     * 首次连接截止时长（毫秒），平台上限 1 小时；
     * 须在当前租户设置的首连范围内，且必须小于通道时长，范围 30000～3600000
     */
    private Integer connectDurationMs;

    /**
     * 通道 B 初始时长（毫秒），平台上限 2 天，含重连等待；
     * 须在当前租户设置的通道范围内，且不得超过租户最长授权有效期和资源到期时间，范围 120000～172800000
     */
    private Integer channelDurationMs;

    /**
     * 是否允许在最后 10% B 窗口中有客户端业务活动时续期
     */
    private Boolean slidingEnabled;

    /**
     * 同一 AK、租户及相同参数的创建幂等标识；长度 16～64 位，仅允许字母、数字、下划线和连字符
     */
    private String idempotencyKey;
}
