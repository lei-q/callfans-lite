package cn.callfans.social.api.config.api.dto.dispatch;

import lombok.Data;

@Data
public class ProjectRefreshDTO {

    /**
     * 项目id
     */
    private String projectId;

    /**
     * 设备id
     */
    private String deviceId;
}
