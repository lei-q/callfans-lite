package cn.callfans.mobile.server.impl.device.cloud.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 单台云机的 WebRTC 连接凭证详情。
 * <p>
 * 前端拿到后直接交给 WebRTC SDK 建立投屏连接；凭证为一次性，断线重连需要重新申请。
 *
 * @author everyBody
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CloudScreenTicketDetailVO {

    /**
     * 设备主键 ID
     */
    private String deviceId;

    /**
     * 平台云机编号（phoneCode）
     */
    private String phoneCode;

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
     * 有序去重的公网 TURN 地址
     */
    private List<String> turnServerUris;

    /**
     * 连接截止时间（RFC 3339，含时区偏移与毫秒）
     */
    private String expiresAt;
}
