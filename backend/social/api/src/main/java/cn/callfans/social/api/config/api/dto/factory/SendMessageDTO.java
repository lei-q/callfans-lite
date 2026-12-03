package cn.callfans.social.api.config.api.dto.factory;

import lombok.Data;

@Data
public class SendMessageDTO {
    /**
     * 任务id
     */
    private String taskId;
    /**
     * 消息通知dto
     */
    private String messageNotifyDTO;
}
