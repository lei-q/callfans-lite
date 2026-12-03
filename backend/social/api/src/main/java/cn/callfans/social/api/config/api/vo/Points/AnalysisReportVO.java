package cn.callfans.social.api.config.api.vo.Points;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class AnalysisReportVO {
    /**
     * 主键id
     */
    private String id;

    /**
     * 分析Id
     */
    private Long analysisId;

    /**
     * 报告名称
     */
    private String reportName;
    /**
     * 分析过程名称
     */
    private String processName;

}
