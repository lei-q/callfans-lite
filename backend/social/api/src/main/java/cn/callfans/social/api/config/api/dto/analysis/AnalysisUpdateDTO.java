package cn.callfans.social.api.config.api.dto.analysis;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

/**
 * @描述：更新社群分析Agent
 * @創建人： Harman/Kardon
 * @創建時間：2026年01月30日 17:22
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class AnalysisUpdateDTO extends BaseDO {
    /**
     * 社群信息编号
     */
    private String analysisId;
    /**
     * agentId
     */
    private String settingId;
    /**
     * 群标签
     */
    private String groupTag;

}
