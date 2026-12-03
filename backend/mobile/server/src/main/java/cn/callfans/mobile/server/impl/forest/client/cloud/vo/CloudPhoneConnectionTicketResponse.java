package cn.callfans.mobile.server.impl.forest.client.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 云机连接凭证响应（OpenAPI schema: PhoneConnectionTicketResponse）。
 * <p>
 * WebRTC 连接参数，Token 为短期一次性凭证，不可缓存或复用。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudPhoneConnectionTicketResponse {

    /**
     * 浏览器可访问的公网信令 WebSocket 地址
     */
    private String signalServerUrl;

    /**
     * 云机信令房间标识
     */
    private String roomId;

    /**
     * 短期一次性连接 Token
     */
    private String token;

    /**
     * 有序去重的公网 TURN 地址，不包含服务端 TURN 凭据
     */
    private List<String> turnServerUris;

    /**
     * 连接截止时间，RFC 3339 格式（含 offset 与三位毫秒），为签发开始时间加 durationMs
     */
    private String expiresAt;
}
