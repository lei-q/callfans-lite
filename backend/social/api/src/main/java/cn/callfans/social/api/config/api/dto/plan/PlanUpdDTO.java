package cn.callfans.social.api.config.api.dto.plan;

import cn.callfans.commons.utils.DateUtils;
import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.enums.PlanScope;
import cn.callfans.social.api.config.api.enums.PlanState;
import cn.callfans.commons.enums.ScheduleType;
import cn.callfans.social.api.config.api.dto.task.TaskDTO;
import cn.callfans.social.api.config.api.entities.SystemPlan;
import cn.hutool.core.date.LocalDateTimeUtil;
import jakarta.validation.constraints.NotNull;
import lombok.*;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * @描述：更新作业计划入参
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月08日 16:03
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@Builder
@EqualsAndHashCode(callSuper = true)
public class PlanUpdDTO extends BaseDTO<SystemPlan> {

    /**
     * 计划主键编号
     */
    private String planId;
    /**
     * 计划名称
     */
    private String planName;
    /**
     * 账号编号
     */
    private String accountId;
    /**
     * 作用域
     */
    private PlanScope planScope;
    /**
     * 状态
     */
    private PlanState planState;
    /**
     * 账号下创建日程绑定
     */
    private List<String> accIds;
    /**
     * 删除的日程编号集合
     */
    private List<String> delScheduleIds;

    /**
     * 任务日程信息
     */
    private List<UpTaskSchedule> taskSchedules;

    @Override
    public SystemPlan toEntity() {
        return super.convert2entity(this, SystemPlan.class);
    }


    @EqualsAndHashCode(callSuper = true)
    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class UpTaskSchedule extends TaskDTO {
        /**
         * 日程名称
         */
        private String scheduleName;
        /**
         * 执行时间
         */
        private LocalDateTime executionTime;
        /**
         * 截至日期
         */
        private LocalDateTime endTime;
        /**
         * 重复类型
         */
        private ScheduleType scheduleType = ScheduleType.SINGLE;
        /**
         * 间隔时长
         */
        private Integer repeatInterval;
        /**
         * 色块
         */
        private String taskColour;
        /**
         * 持续时间
         */
        private Integer durationTime;

        /**
         * 延迟时间
         */
        private Integer delayTimeRange;

        /**
         * 任务数据
         */
        private Map<String, Object> taskData ;
        public Map<String, Object> getTaskData() {
            Object taskDataObj = this.get("taskData");
            if (taskDataObj instanceof Map) {
                return (Map<String, Object>) taskDataObj;
            }
            return new LinkedHashMap<>();
        }

        public void setTaskData(Map<String, Object> taskData) {
            this.put("taskData", taskData);
        }


        public String getScheduleName() {
            return this.get("scheduleName").toString();
        }

        public Integer getDurationTime() {
            Object durationTimeObj = this.get("durationTime");
            if (durationTimeObj != null) {
                return Integer.parseInt(durationTimeObj.toString());
            }
            return 10;
        }

        public @NotNull(message = "执行时间不能为空") LocalDateTime getExecutionTime() {
            Object executionTimeObj = this.get("executionTime");
            if (executionTimeObj != null) {
                String executionTimeStr = executionTimeObj.toString();
                try {
                    // 如果是时间戳格式，则直接解析为 Long
                    return LocalDateTime.ofEpochSecond(Long.parseLong(executionTimeStr) / 1000, 0, java.time.ZoneOffset.ofHours(8));
                } catch (NumberFormatException e) {
                    // 如果是日期时间字符串，则使用 DateTimeFormatter 解析
                    try {
                        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
                        return LocalDateTime.parse(executionTimeStr, formatter);
                    } catch (Exception parseException) {
                        throw new IllegalArgumentException("Invalid executionTime format: " + executionTimeStr, parseException);
                    }
                }
            }
            return null;
        }

        public LocalDateTime getEndTime() {
            if (null == this.get("endTime")) {
                return null;
            }
            String endTimeStr = this.get("endTime").toString();
            // 判断是否为纯数字（时间戳）
            if (endTimeStr.matches("\\d+")) {
                return LocalDateTimeUtil.of(Long.parseLong(endTimeStr));
            }
            // 处理日期字符串格式，例如 "yyyy-MM-dd HH:mm:ss"
            return LocalDateTimeUtil.parse(endTimeStr, "yyyy-MM-dd HH:mm:ss");
        }

        public ScheduleType getScheduleType() {
            return ScheduleType.convert(this.get("scheduleType")) ;
        }

        public Integer getRepeatInterval() {
            if (null == this.get("repeatInterval")) return 5;
            return Integer.valueOf(this.get("repeatInterval").toString());
        }

        /**
         * 延后执行时间范围（分钟）。
         * <ul>
         *     <li>0 = 不延后</li>
         *     <li>>0 = 触发时从 [1, delayTimeRange] 随机出延迟分钟数，
         *         任务入 {@code TaskServiceJobDelayQueue}（Redis ZSet）等待触发</li>
         * </ul>
         * 默认 0：前端漏传时不会让 cron 重建路径 NPE。
         */
        public Integer getDelayTimeRange() {
            if (null == this.get("delayTimeRange")) return 0;
            return Integer.valueOf(this.get("delayTimeRange").toString());
        }

    }

    /**
     * localDateTime 转 date
     * @param dateTime
     * @return
     */
    public static Date convert(LocalDateTime dateTime) {
        if (null == dateTime) return null;
        return Date.from(dateTime.atZone(ZoneId.systemDefault()).toInstant());
    }

    /**
     * date 转  localDateTime
     * @param dateTime
     * @return
     */
    public static LocalDateTime convert(Date dateTime) {
        if (null == dateTime) return null;
        return dateTime.toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime();
    }

}
