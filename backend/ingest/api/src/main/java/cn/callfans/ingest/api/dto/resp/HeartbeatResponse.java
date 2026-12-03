package cn.callfans.ingest.api.dto.resp;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * POST /v1/device/heartbeat 心跳响应。
 *
 * <p>老版本客户端只在安装时注册一次，之后不会再走注册流程；平台设备 ID 只能通过心跳回传。
 * 服务端对未绑定设备按来源 IP 兜底绑定后，把结果放在本字段，客户端据此持久化。</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class HeartbeatResponse {

    /** 已绑定/本次按 IP 绑定的平台设备 ID（mobile_device.id）；未绑定时为 null */
    private Long platformDeviceId;
}
