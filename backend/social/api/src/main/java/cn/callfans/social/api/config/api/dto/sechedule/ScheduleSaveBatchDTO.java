package cn.callfans.social.api.config.api.dto.sechedule;

import cn.callfans.social.api.config.api.enums.PostOrderEnum;
import cn.callfans.commons.enums.ScheduleType;
import cn.callfans.social.api.config.api.dto.task.TaskDTO;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;

@Data
public class ScheduleSaveBatchDTO extends TaskDTO {

    /**
     * 账号id
     */
    private String accountId;

    public String getAccountId() {
        Object value = this.get("accountId");
        if (value instanceof String) {
            return (String) value;
        } else if (value instanceof Integer) {
            // 如果 accountId 是 Integer 类型，尝试转换为 String
            return String.valueOf(value);
        }
        return null;
    }

    public void setAccountId(String accountId) {
        this.put("accountId", accountId);
    }

    /**
     * 任务标题
     */
    private String title;

    public String getTitle() {
        if (null != this.get("title")) {
            return (String) this.get("title");
        }
        return null;
    }

    public void setTitle(String title) {
        this.put("title", title);
    }

    /**
     * 重复类型
     */
    private ScheduleType scheduleType = ScheduleType.SINGLE;

    public ScheduleType getScheduleType() {
        if (null != this.get("scheduleType")) {
            return (ScheduleType) this.get("scheduleType");
        }
        return null;
    }

    public void setScheduleType(ScheduleType scheduleType) {
        this.put("scheduleType", scheduleType);
    }

    /**
     * 放入数量
     */
    private Integer putCount;

    public Integer getPutCount() {
        if (null != this.get("putCount")) {
            return (Integer) this.get("putCount");
        }
        return 0;
    }

    public void setPutCount(Integer putCount) {
        this.put("putCount", putCount);
    }

    /**
     * 发布方式
     */
    private PostOrderEnum postOrderEnum;

    public PostOrderEnum getPostOrderEnum() {
        Object value = this.get("postOrderEnum");
        if (value instanceof PostOrderEnum) {
            return (PostOrderEnum) value;
        } else if (value instanceof String) {
            try {
                // 将字符串转换为枚举类型
                return PostOrderEnum.valueOf((String) value);
            } catch (IllegalArgumentException e) {
                // 如果字符串不是有效的枚举值，返回 null 或抛出异常
                return null; // 或者 throw new IllegalArgumentException("Invalid PostOrderEnum value: " + value, e);
            }
        }
        return null;
    }


    public void setPostOrderEnum(PostOrderEnum postOrderEnum) {
        if (postOrderEnum != null) {
            this.put("postOrderEnum", postOrderEnum.name()); // 存储枚举的名称
        } else {
            this.put("postOrderEnum", null); // 如果值为 null，直接存储 null
        }
    }


    /**
     * 窗口开始时间
     */
    private LocalTime windowStartTime;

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
    private LocalTime windowEndTime;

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
     * 发布数量
     */
    private Integer publishCount;

    public Integer getPublishCount() {
        if (null != this.get("publishCount")) {
            return (Integer) this.get("publishCount");
        }
        return null;
    }

    public void setPublishCount(Integer publishCount) {

    }


    /**
     * 间隔时间
     */
    private Integer intervalTime;

    public Integer getIntervalTime() {
        if (null != this.get("intervalTime")) {
            return Integer.parseInt(this.get("intervalTime").toString());
        }
        return null;
    }

    public void setIntervalTime(Integer intervalTime) {
        this.put("intervalTime", intervalTime);
    }


    /**
     * 偏移量
     */
    private Integer offsetTime;

    public Integer getOffsetTime() {
        if (null != this.get("offsetTime")) {
            return Integer.parseInt(this.get("offsetTime").toString());
        }
        return null;
    }

    public void setOffsetTime(Integer offsetTime) {
        this.put("offsetTime", offsetTime);
    }

    /**
     * 是否冲突 true 规避冲突 false 不规避不冲突
     */
    private Boolean conflict;

    public Boolean getConflict() {
        if (null != this.get("conflict")) {
            return (Boolean) this.get("conflict");
        }
        return null;
    }

    public void setConflict(Boolean conflict) {
        this.put("conflict", conflict);
    }

    /**
     * 日程开始时间
     */
    private LocalDate startDate;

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
    private String timeZone;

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

}
