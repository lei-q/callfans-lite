package cn.callfans.social.api.config.api.dto.datacenter;

import cn.callfans.commons.core.domain.BaseDO;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

/**
 * @描述：社群信息分析
 * @創建人： Harman/Kardon
 * @創建時間：2026年01月28日 11:10
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class AnalysisDataDTO extends BaseDO {

    /**
     * 社群数据id
     */
    @NotEmpty
    private List<String> analysisIds;

    /**
     * 应用ID
     */
    private String appId;
    /**
     * 合并分析下的agentId
     */
    private String agentId;
}
