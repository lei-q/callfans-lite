package cn.callfans.social.api.config.api.dto.task;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.util.HashMap;
import java.util.List;

public class TaskDTO extends HashMap<String, Object> {
    /**
     * 主键id
     */
    private String id;
    public String getId() {
        if (null != this.get("id")) {
            return this.get("id").toString();
        }
        return null;
    }

    public void setId(String id) {
        this.put("id", id);
    }

    private String tagId;
    public String getTagId() {
        if (null != this.get("tagId")) {
            return this.get("tagId").toString();
        }
        return null;
    }
    public void setTagId(String tagId) {
        this.put("tagId", tagId);
    }

    /**
     * 应用功能id
     */
    @JsonSerialize(using = ToStringSerializer.class)
    private String programId;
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
     * 任务标题
     */
    private String title;
    public String getTitle() {
        if (null != this.get("title")) {
            return this.get("title").toString();
        }
        return null;
    }
    public void setTitle(String title) {
        this.put("title", title);
    }

    /**
     * 分组id
     */
    private String groupId;
    public String getGroupId() {
        if (null != this.get("groupId")) {
            return this.get("groupId").toString();
        }
        return null;
    }
    public void setGroupId(String groupId) {
        this.put("groupId", groupId);
    }


    /**
     * 设备id集合
     */
    private List<String> deviceIds;
    public List<String> getDeviceIds() {
        if (null != this.get("deviceIds")) {
            return (List<String>) this.get("deviceIds");
        }
        return null;
    }

    /**
     * 应用id
     */
    private String appId;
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
     * 任务id
     */
    private String taskId;
    public String getTaskId() {
        if (null != this.get("taskId")) {
            return this.get("taskId").toString();
        }
        return null;
    }
    public void setTaskId(String taskId) {
        this.put("taskId", taskId);
    }
    /**
     * 计划编号
     */
    private Long planId;
    /**
     * 日程编号
     */
    private String scheduleId;

    public Long getPlanId() {
        if (null != this.get("planId")) {
            return Long.valueOf(this.get("planId").toString());
        }
        return null;
    }
    public void setPlanId(String planId) {
        this.put("planId", planId);
    }

    public String getScheduleId() {
        if (null != this.get("scheduleId")) {
            return this.get("scheduleId").toString();
        }
        return null;
    }

    public void setScheduleId(String scheduleId) {
        this.put("scheduleId", scheduleId);
    }

    private String creatorId;
    public void setCreatorId(String creatorId) {
        this.put("creatorId", creatorId);
    }

    public String getCreatorId() {
        if (null != this.get("creatorId")) {
            return this.get("creatorId").toString();
        }
        return null;
    }

    @Override
    public String toString() {
        return super.toString();
    }
}
