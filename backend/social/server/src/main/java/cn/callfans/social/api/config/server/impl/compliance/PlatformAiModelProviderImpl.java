package cn.callfans.social.api.config.server.impl.compliance;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.social.api.config.api.dto.compliance.ComplianceModelConfig;
import cn.callfans.social.api.config.api.service.IPlatformAiModelProvider;
import cn.callfans.social.api.config.server.forest.PlatformConfigClient;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.dtflys.forest.http.ForestResponse;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Objects;

/**
 * @描述：平台 AI 模型配置提供者
 * <p>
 * 从 callfans-platform 配置中心按应用解析模型配置：
 * 1. 应用在 AI_REVIEW 场景绑定的模型标识；
 * 2. 该模型所属供应商（或默认供应商）的服务地址与 API Key。
 * 平台未配置或不可用时抛出业务异常，由调用方给出可操作提示。
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Slf4j
@Service
public class PlatformAiModelProviderImpl implements IPlatformAiModelProvider {

    private static final int PLATFORM_SUCCESS_CODE = 100000;

    private static final String AI_REVIEW_RESOLVE_ENDPOINT = "/config/model/scene/AI_REVIEW/resolve";

    @Resource
    private PlatformConfigClient platformConfigClient;

    @Override
    public ComplianceModelConfig getConfig(String appId, String platform, String domain) {
        JSONObject json = requestStrict("AI复核模型配置",
                () -> platformConfigClient.resolveAiReviewModel(
                        StrUtil.nullToEmpty(appId), StrUtil.nullToEmpty(platform)));
        JSONObject data = json.getJSONObject("data");
        if (data == null) {
            throw new BusinessException(I18nUtils.getMessage("compliance.ai.provider.none"));
        }
        String apiKey = StrUtil.trimToNull(data.getStr("apiKey"));
        String baseUrl = StrUtil.trimToNull(data.getStr("baseUrl"));
        if (StrUtil.isBlank(apiKey) || StrUtil.isBlank(baseUrl)) {
            log.warn("平台供应商配置不完整, providerId={}, apiKeyConfigured={}, baseUrlConfigured={}",
                    data.getLong("providerId"), StrUtil.isNotBlank(apiKey), StrUtil.isNotBlank(baseUrl));
            throw new BusinessException(I18nUtils.getMessage("compliance.ai.provider.incomplete"));
        }
        Integer verified = data.getInt("verified");
        if (verified != null && verified != 1) {
            log.warn("平台供应商尚未校验通过, providerId={}, verified={}",
                    data.getLong("providerId"), verified);
            throw new BusinessException(
                    I18nUtils.getMessage("compliance.ai.provider.unverified", verified));
        }
        ComplianceModelConfig config = new ComplianceModelConfig();
        // 模型标识允许为空，为空时由复核服务按规则域取默认模型
        config.setModel(StrUtil.trimToNull(data.getStr("modelName")));
        config.setToken(apiKey);
        config.setEndpoint(buildEndpoint(baseUrl));
        return config;
    }

    /**
     * 调用平台配置中心；失败时抛出带原因的业务异常，避免统一吞成 null 导致提示笼统
     */
    private JSONObject requestStrict(String scene, PlatformRequest platformRequest) {
        ForestResponse<String> response;
        try {
            response = platformRequest.get();
        } catch (Exception e) {
            log.error("调用平台配置中心获取{}失败: {}", scene, e.getMessage());
            throw new BusinessException("连接平台配置中心失败（" + scene + "）：" + e.getMessage());
        }
        if (response == null) {
            throw new BusinessException("平台配置中心无响应（" + scene + "）");
        }
        if (!response.isSuccess()) {
            Throwable cause = response.getException();
            String detail = cause == null ? "" : "，原因：" + cause.getClass().getSimpleName()
                    + ": " + cause.getMessage();
            log.error("调用平台配置中心获取{}失败, status={}, exception={}",
                    scene, response.getStatusCode(), cause == null ? "null" : cause.getMessage());
            throw new BusinessException("平台配置中心请求失败（" + scene + "，status="
                    + response.getStatusCode() + detail + "）。"
                    + I18nUtils.getMessage("compliance.ai.endpoint.unavailable", AI_REVIEW_RESOLVE_ENDPOINT));
        }
        String body = response.getContent();
        if (StrUtil.isBlank(body)) {
            throw new BusinessException("平台配置中心返回为空（" + scene + "）");
        }
        try {
            JSONObject json = JSONUtil.parseObj(body);
            if (!Objects.equals(json.getInt("code"), PLATFORM_SUCCESS_CODE)) {
                log.error("平台配置中心返回{}失败, code={}, msg={}", scene, json.getInt("code"), json.getStr("msg"));
                throw new BusinessException("平台配置中心返回失败（" + scene + "）："
                        + StrUtil.blankToDefault(json.getStr("msg"), "未知错误"));
            }
            return json;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("解析平台配置中心{}失败: {}", scene, e.getMessage());
            throw new BusinessException("解析平台配置响应失败（" + scene + "）：" + e.getMessage());
        }
    }

    /**
     * 拼接 OpenAI 兼容的 chat 接口地址
     */
    private String buildEndpoint(String baseUrl) {
        String url = StrUtil.removeSuffix(baseUrl.trim(), "/");
        return url.endsWith("/chat/completions") ? url : url + "/chat/completions";
    }

    @FunctionalInterface
    private interface PlatformRequest {
        ForestResponse<String> get();
    }
}