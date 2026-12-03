package cn.callfans.mobile.server.impl.forest.websocket.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import jakarta.validation.constraints.NotEmpty;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

/**
 * RPC 服务 - WebSocket 消息发送 Request DTO
 */
@Data
@Accessors(chain = true)
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class WebSocketSendReqDTO {

    /**
     * Session 编号
     */
    private String sessionId;
    /**
     * 用户编号
     */
    private Long userId;
    /**
     * 用户类型
     */
    private Integer userType;
    /**
     * 主题
     */
    private String topic;

    /**
     * 消息类型
     */
    @NotEmpty(message = "消息类型不能为空")
    private String messageType;

    /**
     * 消息内容
     */
    @NotEmpty(message = "消息内容不能为空")
    private String messageContent;

}
