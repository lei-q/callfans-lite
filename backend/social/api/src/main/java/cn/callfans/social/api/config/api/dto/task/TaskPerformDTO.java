package cn.callfans.social.api.config.api.dto.task;


import lombok.Data;

import java.util.List;

/**
 * 任务执行DTO
 */
@Data
public class TaskPerformDTO {
    /**
     * 任务id
     */
    private String id;

    /**
     * 设备id集合
     */
    private List<String> deviceIds;

    private Child child;


    @Data
    public static class Child {
        private String deviceIp;
        private String deviceNum;
        private String endTime;
        private String id;
        private String startTime;
        private String taskStatus;
    }
}
