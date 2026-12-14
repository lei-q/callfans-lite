package cn.callfans.social.api.config.api.dto.compliance;

import lombok.Data;

/**
 * @描述：内容合规用户动作回传入参
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class ComplianceFeedbackRequest {

    /**
     * 待回传的动作记录
     */
    private java.util.List<ComplianceFeedbackItem> records;
}