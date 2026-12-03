package cn.callfans.social.api.config.api.dto.sechedule;

import cn.callfans.commons.enums.ScheduleType;
import cn.callfans.social.api.config.api.dto.task.TaskDTO;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalTimeDeserializer;
import lombok.Data;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

@Data
public class ScheduleBatchOperateDTO extends TaskDTO {

    /**
     * 多模态参数列表
     */
//    @NotNull(message = "多模态参数列表不能为空")
    private List<AccountScheduleDTO> scheduleParams;
//    @NotNull(message = "多模态参数列表不能为空")
    public List<AccountScheduleDTO> getScheduleParams() {
        if (null != this.get("scheduleParams")) {
            return (List<AccountScheduleDTO>) this.get("scheduleParams");
        }
        return null;
    }
    public void setScheduleParams(List<AccountScheduleDTO> scheduleParams) {
        this.put("scheduleParams", scheduleParams);
    }
    /**
     * 账号ID列表（当scheduleParams为空时使用）
     */
    private List<String> accountIds;

    public List<String> getAccountIds() {
        if (null != this.get("accountIds")) {
            return (List<String>) this.get("accountIds");
        }
        return null;
    }

    public void setAccountIds(List<String> accountIds) {
        this.put("accountIds", accountIds);
    }

    /**
     * 应用id
     */
//    @NotNull(message = "应用id不能为空")
    private String appId;

//    @NotNull(message = "应用id不能为空")
    public String getAppId() {
        if (null != this.get("appId")) {
            return this.get("appId").toString();
        }
        return null;
    }

    public void setAppId(String appId) {
        this.put("appId", appId);
    }

    /**
     * 应用功能id
     */
//    @NotNull(message = "应用功能id不能为空")
    private String programId;

//    @NotNull(message = "应用功能id不能为空")
    public String getProgramId() {
        if (null != this.get("programId")) {
            return this.get("programId").toString();
        }
        return null;
    }

    public void setProgramId(String programId) {
        this.put("programId", programId);
    }

    /**
     * 重复类型
     */
    private ScheduleType scheduleType = ScheduleType.SINGLE;
    /**
     * 全局执行次数
     */
//    @NotNull(message = "全局执行次数不能为空")
    private Integer globalExecuteCount;

//    @NotNull(message = "全局执行次数不能为空")
    public Integer getGlobalExecuteCount() {
        if (null != this.get("globalExecuteCount")) {
            return Integer.parseInt(this.get("globalExecuteCount").toString());
        }
        return null;
    }

    public void setGlobalExecuteCount(Integer globalExecuteCount) {
    }

    /**
     * 间隔时间（分钟）。
     * <p>批量操作日程时直接使用调用方传入的间隔，服务端不再随机取值。
     * 可用区间可先调 {@code POST /social/system-schedule/batch/interval-range} 获取
     * （最小间隔固定 5 分钟，最大间隔 = 窗口总分钟数 / 执行次数）。
     */
    private Integer interval;
    public Integer getInterval() {
        if (null != this.get("interval")) {
            return Integer.parseInt(this.get("interval").toString());
        }
        return null;
    }

    public void setInterval(Integer interval) {
        this.put("interval", interval);
    }

    /**
     * 窗口开始时间
     */
//    @NotNull(message = "窗口开始时间不能为空")
    @JsonDeserialize(using = LocalTimeDeserializer.class)
    @JsonFormat(pattern = "HH:mm")
    private LocalTime windowStartTime;

//    @NotNull(message = "窗口开始时间不能为空")
    public LocalTime getWindowStartTime() {
        if (null != this.get("windowStartTime")) {
            return LocalTime.parse(this.get("windowStartTime").toString());
        }
        return null;
    }

    public void setWindowStartTime(LocalTime windowStartTime) {
        this.put("windowStartTime", windowStartTime);
    }

    /**
     * 窗口结束时间
     */
//    @NotNull(message = "窗口结束时间不能为空")
    @JsonDeserialize(using = LocalTimeDeserializer.class)
    @JsonFormat(pattern = "HH:mm")
    private LocalTime windowEndTime;

//    @NotNull(message = "窗口结束时间不能为空")
    public LocalTime getWindowEndTime() {
        if (this.get("windowEndTime") != null) {
            String timeString = this.get("windowEndTime").toString();
            try {
                // 预处理：将 '24:00' 转换为 '00:00'
                if ("24:00".equals(timeString)) {
                    return LocalTime.MAX;
                }
                return LocalTime.parse(timeString);
            } catch (DateTimeParseException e) {
                // 捕获解析异常并记录日志
                System.err.println("Invalid time format: " + timeString + ". Exception: " + e.getMessage());
                return null;
            }
        }
        return null;
    }

    public void setWindowEndTime(LocalTime windowEndTime) {
        this.put("windowEndTime", windowEndTime);
    }

    /**
     * 开始日期
     */
//    @NotNull(message = "开始日期不能为空")
    private LocalDate startDate;

//    @NotNull(message = "开始日期不能为空")
    public LocalDate getStartDate() {
        if (null != this.get("startDate")) {
            return LocalDate.parse(this.get("startDate").toString());
        }
        return null;
    }

    public void setStartDate(LocalDate startDate) {
        this.put("startDate", startDate);
    }

    /**
     * 时区
     */
//    @NotNull(message = "时区不能为空")
    private String timeZone;

//    @NotNull(message = "时区不能为空")
    public String getTimeZone() {
        if (null != this.get("timeZone")) {
            return (String) this.get("timeZone");
        }
        return null;
    }

    public void setTimeZone(String timeZone) {
        this.put("timeZone", timeZone);
    }

    /**
     * 任务标签
     */
    private String tagId;
    public String getTagId() {
        if (null != this.get("tagId")) {
            return (String) this.get("tagId");
        }
        return null;
    }
    public void setTagId(String tagId) {
        this.put("tagId", tagId);
    }

    /**
     * 延后执行时间范围（分钟）。
     * <ul>
     *     <li>0 = 不延后</li>
     *     <li>>0 = 触发时从 [1, delayTimeRange] 随机出延迟分钟数，
     *         任务入 {@code TaskServiceJobDelayQueue}（Redis ZSet）等待触发</li>
     * </ul>
     * 默认 0。
     */
    private Integer delayTimeRange;

    public Integer getDelayTimeRange() {
        Object value = this.get("delayTimeRange");
        if (null == value) return 0;
        return Integer.parseInt(value.toString());
    }

    public void setDelayTimeRange(Integer delayTimeRange) {
        this.put("delayTimeRange", delayTimeRange);
    }

    /**
     * 内部DTO：单个账号的专属调度参数
     * （每个账号的差异化参数都放在这里）
     */
    @Data
    public static class AccountScheduleDTO {
        /**
         * 账号ID（每个元素对应一个独立账号）
         */
        private String accountId;
        /**
         * 执行次数
         */
        private Integer executeCount;
        /***
         * 执行参数列表
         */
        private List<Map<String, Object>> items;
    }

}