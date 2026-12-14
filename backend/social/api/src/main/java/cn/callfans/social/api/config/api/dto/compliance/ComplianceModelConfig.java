package cn.callfans.social.api.config.api.dto.compliance;

import lombok.Data;

import java.util.Map;

/**
 * @描述：AI 复核模型配置（平台侧配置或预留接口传入）
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class ComplianceModelConfig {

    /**
     * 模型名称
     */
    private String model;

    /**
     * 模型服务地址；为空时使用系统默认地址
     */
    private String endpoint;

    /**
     * 访问令牌；为空时使用系统默认令牌
     */
    private String token;

    /**
     * 模型调用扩展参数，由独立调用服务解释
     */
    private Map<String, Object> params;
}