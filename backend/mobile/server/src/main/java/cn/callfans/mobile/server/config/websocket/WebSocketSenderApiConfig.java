package cn.callfans.mobile.server.config.websocket;

import cn.hutool.core.util.StrUtil;
import cn.callfans.mobile.server.impl.forest.websocket.WebSocketSenderApi;
import cn.callfans.mobile.server.impl.forest.websocket.dto.WebSocketSendReqDTO;
import cn.callfans.commons.core.domain.AjaxResult;
//import cn.callfans.skeleton.framework.websocket.core.sender.WebSocketMessageSender;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

import static cn.callfans.commons.core.domain.AjaxResult.success;

//@Component
//@Validated
public class WebSocketSenderApiConfig implements WebSocketSenderApi {

//    @Resource
//    private WebSocketMessageSender webSocketMessageSender;

    @Override
    public Boolean send(WebSocketSendReqDTO message) {
//        if (StrUtil.isNotEmpty(message.getSessionId())) {
//            webSocketMessageSender.send(message.getSessionId(),
//                    message.getMessageType(), message.getMessageContent(), null);
//        } else if (message.getUserType() != null && message.getUserId() != null) {
//            webSocketMessageSender.send(message.getUserType(), message.getUserId(),
//                    message.getMessageType(), message.getMessageContent(), null);
//        } else if (message.getUserType() != null) {
//            webSocketMessageSender.send(message.getSessionId(),
//                    message.getMessageType(), message.getMessageContent(), message.getTopic());
//        }
        return true;
    }
}
