package cn.callfans.social.api.config.api.dto.dispatch;

import lombok.Data;

import java.util.List;

@Data
public class DispatchEventBatchUpdateDTO {

    /**
     * 项目ID
     */
    private String projectId;

    /**
     * 批量更新事件
     */
    private List<DispatchEventUpdateDTO> events;
}
