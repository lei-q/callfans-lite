package cn.callfans.social.api.config.api.vo.compliance;

import lombok.Data;

import java.util.List;

/**
 * @描述：内容合规 AI 复核结果
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class ComplianceReviewResponse {

    /**
     * 复核记录ID
     */
    private String reviewId;

    /**
     * 规则域：domestic / overseas
     */
    private String domain;

    /**
     * 使用的模型
     */
    private String model;

    /**
     * 复核时间
     */
    private String reviewedAt;

    /**
     * 模型无法判定
     */
    private boolean unableToJudge;

    /**
     * 命中列表
     */
    private List<ComplianceHit> hits;
}