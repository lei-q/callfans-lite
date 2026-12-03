package cn.callfans.social.api.config.api.dto.datacenter;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.AnalysisReport;
import lombok.Data;


/**
 * @描述：社群分析报告信息分页查询入参
 * @創建人： Harman/Kardon
 * @創建時間：2026年01月28日 11:10
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class AnalysisReportListDTO extends Page<AnalysisReport> {

    /**
     * 应用ID
     */
    private String appId;
    /**
     * 社群数据ID
     */
    private String analysisId;

    @Override
    public AnalysisReport toEntity() {
        return super.convert2entity(this, AnalysisReport.class);
    }
}
