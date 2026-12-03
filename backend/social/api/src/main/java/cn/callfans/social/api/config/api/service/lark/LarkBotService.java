package cn.callfans.social.api.config.api.service.lark;

import cn.callfans.social.api.config.api.dto.lark.LarkBotSendDTO;

public interface LarkBotService {
    /**
     * 发送消息
     * @param larkBotSendDTO 消息参数
     */
    void sendMessage(LarkBotSendDTO larkBotSendDTO);

//    /**
//     * 发送邮件消息
//     * @param larkBotSendDTO 消息参数
//     */
//    void sendEmailMessage(LarkBotSendDTO larkBotSendDTO);
}
