package cn.callfans.social.api.config.api.vo.schedule;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.commons.enums.ScheduleType;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import lombok.Data;

import java.util.Date;

/**
 * @描述：接受日程数据库查询
 * @創建人： Harman/Kardon
 * @創建時間：2025年03月11日 11:19
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class ScheduleAccDbVo extends BaseDO {

    /**
     * 计划编号
     */
    private String planId;
    /**
     * 日程编号
     */
    private String scheduleId;
    /**
     * 日程名称
     */
    private String scheduleName;
    /**
     * 结束时间
     */
    private Date endTime;
    /**
     * 执行时间
     */
    private Date executionTime;
    /**
     * 色块
     */
    private String taskColour;
    /**
     * 间隔时间
     */
    private Integer repeatInterval;
    /**
     * 日程类型
     */
    private ScheduleType scheduleType;
    /**
     * 任务状态
     */
    private TaskStatusEnum taskStatus;
    /**
     * 软件编号
     */
    private String appId;
    /**
     * 应用编号
     */
    private String programId;
    /**
     * 归属账号编号
     */
    private String accountId;

    /**
     * 归属设备编号（设备重启日程等设备级任务直接挂设备）
     */
    private String deviceId;

    private String appName;

    private String taskType;

    private Integer durationTime;

    private String tagId;

    private String taskCategory;

    /**
     * 延后执行时间范围（分钟），0=不延后
     */
    private Integer delayTimeRange;
}
