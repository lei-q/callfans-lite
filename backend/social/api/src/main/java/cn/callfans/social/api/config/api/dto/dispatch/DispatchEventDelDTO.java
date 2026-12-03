package cn.callfans.social.api.config.api.dto.dispatch;

import lombok.Data;

@Data
public class DispatchEventDelDTO {
    /**
     * 事件ID
     */
    private String eventId;

    /**
     * 话题id
     */
    private String topicId;
}
