package cn.callfans.social.api.config.api.dto.dispatch;

import lombok.Data;

@Data
public class ProjectDelOrQueryDTO {

    /**
     * 项目ID
     */
    private String projectId;

    /**
     * 倒计时时间
     */
    private Integer liveRoomOverCountdownMinutes;
}
