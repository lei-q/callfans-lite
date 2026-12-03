package cn.callfans.social.api.config.api.dto.task;

import lombok.Data;

import java.util.List;

@Data
public class TaskIdsDTO {
    /**
     * 任务id集合
     */
    private List<String> taskIds;
}
