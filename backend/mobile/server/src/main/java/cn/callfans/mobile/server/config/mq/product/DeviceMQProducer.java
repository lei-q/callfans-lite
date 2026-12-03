package cn.callfans.mobile.server.config.mq.product;

import cn.callfans.mobile.server.impl.forest.websocket.WebSocketSenderApi;
import cn.callfans.mobile.server.impl.forest.websocket.dto.WebSocketSendReqDTO;
//import cn.callfans.skeleton.framework.base.topic.RocketmqTopicConstant;
import com.alibaba.fastjson.JSON;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

/**
 * @描述：设备相关消息通知
 * @創建人： Harman/Kardon
 * @創建時間：2025年02月12日 17:05
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
public class DeviceMQProducer {

//    @Resource
    private WebSocketSenderApi webSocketSenderApi;

    public String sendMessage(Object deviceInfo) {
        return null; /*webSocketSenderApi.send(WebSocketSendReqDTO.builder()
                .userType(1).messageType("social-media").messageContent(JSON.toJSONString(deviceInfo))
                .topic(RocketmqTopicConstant.MOBILE_STATUS_MODIFY).build())
                .getMsg();*/
    }

    public void sendMessage(Object deviceInfo, String topic) {
        webSocketSenderApi.send(WebSocketSendReqDTO.builder()
                        .userType(1).messageType("social-media").messageContent(JSON.toJSONString(deviceInfo))
                        .topic(topic).build())
                /*.getMsg()*/;
    }
}
