package cn.callfans.social.api.config.api.dto.dispatch;

import lombok.Data;

import java.util.List;

@Data
public class ProjectAllocateDTO {

    /**
     * 项目id
     */
    private String projectId;

    /**
     * 设备id集合
     */
    private List<String> deviceIds;
}
