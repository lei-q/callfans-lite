package cn.callfans.social.api.config.api.vo.template;

import cn.callfans.social.api.config.api.entities.AigcExecDetail;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Data
public class TemplateExecutionRecordDetailVO {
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

    /**
     * 执行详情
     */
    private List<AigcExecDetail> execDetail;


    /**
     * 组件链接
     */
    private List<Map<String, Object>> assembles;
}
