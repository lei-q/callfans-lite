package cn.callfans.social.api.config.api.dto.compliance;

import lombok.Data;

/**
 * @描述：内容合规单条动作回传
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class ComplianceFeedbackItem {

    /**
     * AI 能力类型：AI_REVIEW（AI 复核）/ AI_SELF_HEAL（AI 自愈）/ CHATBOT（聊天机器人）
     */
    private String type;

    /**
     * 用户动作：adopt（采纳）/ ignore（忽略）/ false_positive（标为误判）
     */
    private String action;

    /**
     * 违规类别
     */
    private String category;

    /**
     * 规则域：domestic / overseas
     */
    private String domain;

    /**
     * 入口：batch_posting / batch_operation / task
     */
    private String entry;

    /**
     * 用户最终采用的片段文本
     */
    private String finalText;

    /**
     * 风险级别：critical / high / medium / low
     */
    private String level;

    /**
     * 词库版本
     */
    private String lexiconVersion;

    /**
     * AI 模型
     */
    private String model;

    /**
     * 投放平台
     */
    private String platform;

    /**
     * AI 复核记录 ID
     */
    private String reviewId;

    /**
     * 来源：lexicon / ai
     */
    private String source;

    /**
     * 建议文本
     */
    private String suggestion;

    /**
     * 命中词条（原文片段）
     */
    private String word;
}