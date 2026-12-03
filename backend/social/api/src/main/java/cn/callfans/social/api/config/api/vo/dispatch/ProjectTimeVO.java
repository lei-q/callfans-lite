package cn.callfans.social.api.config.api.vo.dispatch;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class ProjectTimeVO {
    private String projectId;
    private String projectName;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private String projectStatus;
    private Double executedHours;
    private Long remainingMinutes;
}
