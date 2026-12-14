package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.TaskCategory;
import cn.callfans.social.api.config.api.typehandler.MapJsonTypeHandler;
import com.baomidou.mybatisplus.annotation.*;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.*;
import lombok.experimental.Accessors;
import org.apache.ibatis.type.JdbcType;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * <p>
 * 计划日程表
 * </p>
 *
 * @author zhuyakang_enginee
 * @since 2024-12-02
 */
@Data
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = false)
@TableName(value = "social_system_task_schedule",autoResultMap = true)
public class SystemTaskSchedule extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 日程主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 日程名称
     */
    private String scheduleName;

    /**
     * 计划主键
     */
    private Long planId;
    /**
     * 日程模板编号
     */
    private Long templateId;
    /**
     * 应用编号
     */
    private Long appId;
    /**
     * 应用功能编号
     */
    private Long programId;

    /**
     * 任务编号
     */
    private Long taskId;

    /**
     * cron表达式
     */
    private String cronExpr;

    /**
     * 日程类型 （week:周/day:天/min:分钟）
     */
    private String scheduleType;

    /**
     * 任务数据
     */
    @TableField(value = "task_data", typeHandler = JacksonTypeHandler.class)
    private Map<String,Object> taskData;

    /**
     * 应用名称
     */
    private String appName;
    /**
     * 日程截止时间
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDateTime endTime;

    /**
     * 持续时间
     */
    private Integer durationTime = 0;

    /**
     * 执行时间
     */
    private LocalDateTime executionTime;

    /**
     * 下次执行时间
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private LocalDateTime nextTime;

    /** 最近一次实际触发时间，用于 N4 判断某期是否执行 */
    private LocalDateTime lastTriggerTime;

    /**
     * 是否可用  1 不可用 0 可用
     */
    private Integer isActive;

    /**
     * 任务调度平台编号
     */
    private Integer jobId;

    /**
     * 任务色块
     */
    private String taskColour;

    /**
     * 间隔时长
     */
    private Integer repeatInterval;

    /**
     * 账号主键
     */
    private Long accountId;

    /**
     * 发帖链接
     */
    private String postUrl;
    /**
     * 文件地址
     */
    private String fileUrl;
    /**
     * 养号时长
     */
    private Integer raisingTime;
    /**
     * 任务类型
     */
    private String taskType;
    /**
     * 任务标头
     */
    private String title;

    /**
     * 任务标签id
     */
    private String tagId;

    /**
     * 设备ID（用于设备重启任务）
     */
    @TableField("device_id")
    private Long deviceId;

    /**
     * 任务分类：NORMAL-普通任务，DEVICE_RESTART-设备重启任务
     */
    @TableField("task_category")
    private TaskCategory taskCategory;

    /**
     * 延后执行时间范围（分钟）。
     * <ul>
     *     <li>0 = 不延后，到点立即执行</li>
     *     <li>>0 = 在 [1, delayTimeRange] 区间随机选一个延迟分钟数，
     *         任务实际触发时间 = {@link #executionTime} + 随机分钟数，
     *         由 {@code TaskServiceJobDelayQueue} 持久化入队等待触发</li>
     * </ul>
     */
    private Integer delayTimeRange = 0;

    /**
     * 脱离源日程ID：非空表示该日程由循环日程某一期脱离生成（单次日程）
     */
    private Long sourceScheduleId;

}
