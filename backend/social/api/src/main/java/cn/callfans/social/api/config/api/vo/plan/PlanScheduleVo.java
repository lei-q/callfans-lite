package cn.callfans.social.api.config.api.vo.plan;


import cn.callfans.commons.enums.ScheduleType;
import cn.callfans.social.api.config.api.dto.task.TaskDTO;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.*;

import java.time.LocalDateTime;
import java.util.Date;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
public class PlanScheduleVo extends TaskDTO {
    /**
     * 日程编号
     */
//    private String scheduleId;
    /**
     * 任务名称
     */
    private String scheduleName;
    public String getScheduleName() {
        if (null != this.get("scheduleName")) {
            return this.get("scheduleName").toString();
        }
        return null;
    }
    /**
     * 执行时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime executionTime;
    public LocalDateTime getExecutionTime() {
        if (null != this.get("executionTime")) {
            return (LocalDateTime) this.get("executionTime");
        }
        return null;
    }
    /**
     * 日程类型
     */
    private ScheduleType scheduleType;
    public String getScheduleType() {
        if (null != this.get("scheduleType")) {
            return this.get("scheduleType").toString();
        }
        return null;
    }
    /**
     * 截至时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private Date endTime;
    public Date getEndTime() {
        if (null != this.get("endTime")) {
            return (Date) this.get("endTime");
        }
        return null;
    }
    /**
     * 任务状态
     */
    private TaskStatusEnum taskStatus;
    public TaskStatusEnum getTaskStatus() {
        if (null != this.get("taskStatus")) {
            return TaskStatusEnum.convert(this.get("taskStatus").toString());
        }
        return null;
    }
    /**
     * 卡片颜色
     */
    private String taskColour;
    public String getTaskColour() {
        if (null != this.get("taskColour")) {
            return this.get("taskColour").toString();
        }
        return null;
    }
    /**
     * 间隔时间
     */
    private Integer repeatInterval;
    public Integer getRepeatInterval() {
        if (null != this.get("repeatInterval")) {
            return (Integer) this.get("repeatInterval");
        }
        return null;
    }

    private String tagId;
    public String getTagId() {
        if (null != this.get("tagId")) {
            return this.get("tagId").toString();
        }
        return null;
    }

    /**
     * 延后执行时间范围（分钟），0=不延后
     */
    private Integer delayTimeRange;
    public Integer getDelayTimeRange() {
        if (null != this.get("delayTimeRange")) {
            return Integer.valueOf(this.get("delayTimeRange").toString());
        }
        return null;
    }

}
