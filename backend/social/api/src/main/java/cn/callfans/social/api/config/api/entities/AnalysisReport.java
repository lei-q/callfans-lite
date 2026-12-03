package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2026年01月28日 16:40
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@Setter
@TableName("social_analysis_report")
public class AnalysisReport extends BaseDO {

    private static final long serialVersionUID = 1L;
    /**
     * 主键编号
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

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
    /**
     * 应用ID
     */
    private Long appId;
    /**
     * 创建日期
     */
    private LocalDateTime createTime;
    /**
     * 分析Id
     */
    private Long agentId;
}
