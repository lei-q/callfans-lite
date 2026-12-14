package cn.callfans.social.api.config.api.service;

import cn.callfans.social.api.config.api.dto.compliance.ComplianceModelConfig;

/**
 * @描述：AI 复核调用器（占位接口）
 * <p>
 * 实际模型调用后续由独立服务实现；当前默认实现沿用 HTTP 调用，作为过渡。
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public interface IComplianceAiInvoker {

    /**
     * 执行一次 AI 复核调用
     *
     * @param config       模型配置
     * @param systemPrompt 系统提示词
     * @param userPrompt   用户提示词
     * @return 模型返回的文本内容
     */
    String invoke(ComplianceModelConfig config, String systemPrompt, String userPrompt);
}