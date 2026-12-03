package cn.callfans.mobile.server.impl.forest.websocket;

import cn.callfans.commons.utils.json.JsonUtils;
import cn.callfans.mobile.server.impl.forest.websocket.dto.WebSocketSendReqDTO;
import cn.callfans.mobile.api.constants.ApiConstants;
import cn.callfans.commons.core.domain.AjaxResult;
//import cn.callfans.commons.utils.bean.json.JsonUtils;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.RequestBody;

//@FeignClient(name = ApiConstants.NAME) // TODO 芋艿：fallbackFactory =
public interface WebSocketSenderApi {

    String PREFIX = ApiConstants.PREFIX + "/websocket";

//    @PostMapping(PREFIX + "/send")

    /**
     * 发送 WebSocket 消息
     * @param message
     * @return
     */
    Boolean send(@Valid @RequestBody WebSocketSendReqDTO message);

    /**
     * 发送消息给指定用户
     *
     * @param userType 用户类型
     * @param userId 用户编号
     * @param messageType 消息类型
     * @param messageContent 消息内容，JSON 格式
     */
    default void send(Integer userType, Long userId, String messageType, String messageContent) {
        send(new WebSocketSendReqDTO().setUserType(userType).setUserId(userId)
                .setMessageType(messageType).setMessageContent(messageContent));
    }

    /**
     * 发送消息给指定用户类型
     *
     * @param userType 用户类型
     * @param messageType 消息类型
     * @param messageContent 消息内容，JSON 格式
     */
    default void send(Integer userType, String messageType, String messageContent) {
        send(new WebSocketSendReqDTO().setUserType(userType)
                .setMessageType(messageType).setMessageContent(messageContent));
    }

    /**
     * 发送消息给指定 Session
     *
     * @param sessionId Session 编号
     * @param messageType 消息类型
     * @param messageContent 消息内容，JSON 格式
     */
    default void send(String sessionId, String messageType, String messageContent) {
        send(new WebSocketSendReqDTO().setSessionId(sessionId)
                .setMessageType(messageType).setMessageContent(messageContent));
    }

    default void sendObject(Integer userType, Long userId, String messageType, Object messageContent) {
        send(userType, userId, messageType, JsonUtils.toJsonString(messageContent));
    }

    default void sendObject(Integer userType, String messageType, Object messageContent) {
        send(userType, messageType, JsonUtils.toJsonString(messageContent));
    }

    default void sendObject(String sessionId, String messageType, Object messageContent) {
        send(sessionId, messageType, JsonUtils.toJsonString(messageContent));
    }

}
