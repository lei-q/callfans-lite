package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

/**
 * @描述：内容合规用户动作回传
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@Setter
@TableName("social_compliance_feedback")
public class ComplianceFeedback extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * AI 能力类型：AI_REVIEW / AI_SELF_HEAL / CHATBOT
     */
    private String type;

    /**
     * 命中词条（原文片段）
     */
    private String word;

    /**
     * 违规类别
     */
    private String category;

    /**
     * 风险级别：critical / high / medium / low
     */
    private String level;

    /**
     * 来源：lexicon / ai
     */
    private String source;

    /**
     * 规则域：domestic / overseas
     */
    private String domain;

    /**
     * AI 模型，词库命中为空
     */
    private String model;

    /**
     * 投放平台
     */
    private String platform;

    /**
     * 用户动作：adopt / ignore / false_positive
     */
    private String action;

    /**
     * 建议文本
     */
    private String suggestion;

    /**
     * 用户最终采用的片段文本
     */
    private String finalText;

    /**
     * 词库版本
     */
    private String lexiconVersion;

    /**
     * AI 复核记录 ID
     */
    private String reviewId;

    /**
     * 入口：batch_posting / batch_operation / task
     */
    private String entry;
}