package cn.callfans.social.api.config.api.vo.task;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 任务VO
 */
@Data
public class TaskVO extends BaseDO {
    /**
     * 主键id
     */
    private String id;

    /**
     * 任务名称
     */
    private String title;

    /**
     * 任务数据
     */
    private Map<String,Object> taskData;

    /**
     * 任务id
     */
    private String rpaTaskId;

    /**
     * 计划id
     */
    private String rpaJobId;

    /**
     * 分组id
     */
    private String groupId;

    /**
     * 设备ip
     */
    private String deviceIp;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 结束时间
     */
    private LocalDateTime endTime;

    /**
     * 设备分组
     */
    private String cellGroup;

    /**
     * 任务类型
     */
    private String taskType;
}
