package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.typehandler.MapJsonTypeHandler;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;
import org.apache.ibatis.type.JdbcType;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * <p>
 * 系统计划临时表
 * </p>
 *
 * @author zhuyakang_enginee
 * @since 2025-03-08
 */
@Getter
@Setter
@TableName(value = "social_system_schedule_template",autoResultMap = true)
public class SystemScheduleTemplate extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 日程临时表主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 日程名称
     */
    private String scheduleName;

    /**
     * 标签ID
     */
    private String tagId;

    /**
     * cron表达式
     */
    private String cronExpr;

    /**
     * 日程类型 （week:周/day:天/min:分钟）
     */
    private String scheduleType;

    /**
     * 间隔时长
     */
    private Integer repeatInterval;

    /**
     * 日程截止时间
     */
    private LocalDateTime endTime;

    /**
     * 执行时间
     */
    private LocalDateTime executionTime;

    /**
     * 任务色块
     */
    private String taskColour;

    /**
     * 计划主键
     */
    private Long planId;

    /**
     * 任务数据
     */
    @TableField(typeHandler = MapJsonTypeHandler.class, jdbcType = JdbcType.JAVA_OBJECT)
    private Map<String,Object> taskData;

    /**
     * 任务标题
     */
    private String title;

    /**
     * 应用名称
     */
    private String appName;

    /**
     * 发帖链接
     */
    private String postUrl;

    /**
     * 持续时间
     */
    private Integer durationTime;

    /**
     * 执行时间范围
     */
    private String executionTimeRange;

    /**
     * 养号时长
     */
    private Integer raisingTime;

    /**
     * 应用ID
     */
    private Long appId;

    /**
     * 文件地址
     */
    private String fileUrl;

    /**
     * 应用功能编号
     */
    private Long programId;

    /**
     * 任务类型
     */
    private String taskType;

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
}
