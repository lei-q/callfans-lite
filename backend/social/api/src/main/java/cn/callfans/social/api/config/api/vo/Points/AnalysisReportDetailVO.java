package cn.callfans.social.api.config.api.vo.Points;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class AnalysisReportDetailVO {
    /**
     * 主键id
     */
    private String id;

    /**
     * 分析Id
     */
    private Long analysisId;

    /**
     * 分析过程
     */
    private String analysisProcess;

    /**
     * 分析报告
     */
    private String analysisReport;
    /**
     * 报告名称
     */
    private String reportName;
    /**
     * 分析过程名称
     */
    private String processName;

}
