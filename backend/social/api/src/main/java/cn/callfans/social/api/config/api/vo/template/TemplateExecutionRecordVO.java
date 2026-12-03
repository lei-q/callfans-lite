package cn.callfans.social.api.config.api.vo.template;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class TemplateExecutionRecordVO {
    /**
     * 主键id
     */
    private String id;

    /**
     * 模板id
     */
    private String templateLibraryId;

    /**
     * 开始时间
     */
    private LocalDateTime startTime;

    /**
     * 实际执行时间
     */
    private LocalDateTime actualFinishTime;

    /**
     * 结束时间
     */
    private LocalDateTime endTime;

    /**
     * 执行状态
     */
    private String executionStatus;

    /**
     * 失败原因
     */
    private String failureReason;

    /**
     * 批次号
     */
    private String bp;
}
