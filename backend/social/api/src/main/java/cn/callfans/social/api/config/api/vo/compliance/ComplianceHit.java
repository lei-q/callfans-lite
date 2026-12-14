package cn.callfans.social.api.config.api.vo.compliance;

import lombok.Data;

import java.util.List;

/**
 * @描述：内容合规命中项
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class ComplianceHit {

    /**
     * 原文起始下标（含）
     */
    private int start;

    /**
     * 原文结束下标（不含）
     */
    private int end;

    /**
     * 原文片段
     */
    private String snippet;

    /**
     * 违规类别中文名
     */
    private String category;

    /**
     * 风险级别：critical（词库命中）/ high / medium / low（AI 复核）
     */
    private String level;

    /**
     * 命中来源：lexicon（词库）/ ai（AI 复核）
     */
    private String source;

    /**
     * 判定原因
     */
    private String reason;

    /**
     * 判定依据
     */
    private String basis;

    /**
     * 法律/监管层面风险结论
     */
    private String legalRisk;

    /**
     * 平台社区规范层面风险结论
     */
    private String platformRisk;

    /**
     * 安全替换建议，为空表示建议删除
     */
    private String replacement;

    /**
     * 备选替换建议
     */
    private List<String> alternatives;

    /**
     * 缺失信息（如资质材料）
     */
    private String missingInfo;
}