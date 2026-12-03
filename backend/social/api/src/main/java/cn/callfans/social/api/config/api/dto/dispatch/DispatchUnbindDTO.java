package cn.callfans.social.api.config.api.dto.dispatch;

import lombok.Data;

@Data
public class DispatchUnbindDTO {

    /**
     * 事件id
     */
    private String eventId;

    /**
     * 设备id
     */
    private String deviceId;
}
