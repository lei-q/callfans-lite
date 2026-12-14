package cn.callfans.social.api.config.api.service;

import cn.callfans.social.api.config.api.dto.compliance.ComplianceModelConfig;

/**
 * @描述：平台 AI 模型配置提供者
 * <p>
 * 从平台配置中心读取模型服务配置与 AI_REVIEW 场景下的应用模型配置；
 * 平台未部署、未配置或未校验通过时抛出 BusinessException，由复核服务回落到本地配置。
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public interface IPlatformAiModelProvider {

    /**
     * 获取指定应用在指定场景/规则域下的模型配置
     *
     * @param appId    应用 id
     * @param platform 投放平台
     * @param domain   规则域：domestic / overseas
     * @return 模型配置
     * @throws RuntimeException 平台配置不可用，异常信息包含具体原因
     */
    ComplianceModelConfig getConfig(String appId, String platform, String domain);
}