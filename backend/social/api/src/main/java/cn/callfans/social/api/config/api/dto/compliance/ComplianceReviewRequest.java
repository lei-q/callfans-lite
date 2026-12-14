package cn.callfans.social.api.config.api.dto.compliance;

import cn.callfans.social.api.config.api.vo.compliance.ComplianceHit;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * @描述：内容合规 AI 复核入参
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class ComplianceReviewRequest extends ComplianceCheckRequest {

    /**
     * 应用 id，用于从平台 AI_REVIEW 场景配置中匹配模型
     */
    private String appId;

    /**
     * 语言/地区标识，用于辅助模型判定
     */
    private String locale;

    /**
     * 预留：指定模型名称。为空时依次使用 modelConfig、平台模型配置；均未配置时提示到平台配置
     */
    private String model;

    /**
     * 预留：完整模型配置入口，可由平台侧或独立服务传入
     */
    private ComplianceModelConfig modelConfig;

    /**
     * 词库已命中的片段（下标相对 text），用于让 AI 只做补充说明，避免同一片段重复判定
     */
    private List<ComplianceHit> lexiconHits;

    /**
     * 词库版本，便于把复核结论和词库版本关联
     */
    private String lexiconVersion;
}