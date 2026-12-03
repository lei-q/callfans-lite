package cn.callfans.social.api.config.api.dto.datacenter;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

import java.util.List;

@Data
public class AnalysisDataExportDTO extends BaseDO {
    /**
     * 应用id
     */
    private String appId;

    /**
     * 社区信息id集合
     */
    private List<String> analysisIds;
}
