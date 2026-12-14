package cn.callfans.social.api.config.server.impl.compliance;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.social.api.config.api.dto.compliance.ComplianceModelConfig;
import cn.callfans.social.api.config.api.service.IComplianceAiInvoker;
import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/**
 * @描述：AI 复核 HTTP 调用器（过渡实现）
 * <p>
 * 当前沿用 OpenAI 兼容接口完成调用；后续由平台独立服务实现
 * {@link IComplianceAiInvoker} 后可直接替换，不改动复核业务逻辑。
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Slf4j
@Service
public class HttpComplianceAiInvoker implements IComplianceAiInvoker {

    /**
     * 是否关闭模型思考（reasoning）。合规复核只需要结构化结论，
     * 关闭后可显著降低耗时与 token 消耗；个别不支持该参数的模型可通过配置关闭。
     */
    @Value("${openai.api.disable-thinking:true}")
    private boolean disableThinking;

    /**
     * 单次调用的输出 token 预算
     */
    @Value("${openai.api.max-tokens:8192}")
    private int maxTokens;

    /**
     * 推理型模型耗尽预算时（finish_reason=length）重试使用的上限
     */
    @Value("${openai.api.max-tokens-retry:8192}")
    private int maxTokensRetry;

    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(60, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build();

    @Override
    public String invoke(ComplianceModelConfig config, String systemPrompt, String userPrompt) {
        if (config == null || StrUtil.isBlank(config.getModel())) {
            throw new BusinessException("AI 复核模型未配置");
        }
        if (StrUtil.isBlank(config.getEndpoint())) {
            throw new BusinessException("AI 复核模型服务地址未配置");
        }
        if (StrUtil.isBlank(config.getToken())) {
            throw new BusinessException(I18nUtils.getMessage(
                    "compliance.ai.token.missing", "/config/model/scene/AI_REVIEW/resolve"));
        }
        try {
            return doInvoke(config, systemPrompt, userPrompt, maxTokens);
        } catch (EmptyContentException e) {
            // 推理型模型可能把 completion 预算全部用于 reasoning，导致正文为空；
            // 放大预算后重试一次，仍失败再抛出
            if ("length".equalsIgnoreCase(e.getFinishReason())
                    && maxTokensRetry > maxTokens) {
                log.warn("AI 复核正文为空且输出被截断（finish_reason=length, reasoningLength={}），"
                        + "以 max_tokens={} 重试", e.getReasoningLength(), maxTokensRetry);
                try {
                    return doInvoke(config, systemPrompt, userPrompt, maxTokensRetry);
                } catch (EmptyContentException retryError) {
                    // 提升预算后模型仍未产出正文，给出可操作的提示
                    throw new BusinessException("待复核内容较长，提升输出上限（max_tokens="
                            + maxTokensRetry + "）后模型仍未生成结论（model=" + config.getModel()
                            + "，推理内容长度=" + retryError.getReasoningLength() + "）。"
                            + "请减少待复核内容后重试，或在平台将当前应用的 AI 复核模型更换为"
                            + "非推理模型/输出上限更大的模型。");
                } catch (BusinessException retryError) {
                    // 网关可能不支持更大的 max_tokens，保留原始错误提示
                    log.warn("放大 max_tokens 重试失败：{}", retryError.getMessage());
                    throw e;
                }
            }
            throw e;
        }
    }

    private String doInvoke(ComplianceModelConfig config, String systemPrompt,
                            String userPrompt, int tokenBudget) {
        JSONArray messages = new JSONArray();
        messages.put(new JSONObject().put("role", "system").put("content", systemPrompt));
        messages.put(new JSONObject().put("role", "user").put("content", userPrompt));

        JSONObject body = new JSONObject();
        body.put("model", config.getModel());
        // 合规复核需要稳定结论：温度为 0 并固定 seed，减少同一文案多次复核结果漂移
        body.put("temperature", 0);
        body.put("seed", 42);
        // 推理型模型（如 deepseek-v4.x）的 reasoning 也计入 completion_tokens，
        // 不显式放大上限时可能被推理耗尽，导致 content 为空
        body.put("max_tokens", tokenBudget);
        if (disableThinking) {
            body.put("enable_thinking", false);
        }
        body.put("stream", false);
        body.put("messages", messages);

        Request httpRequest = new Request.Builder()
                .url(config.getEndpoint())
                .header("Authorization", "Bearer " + config.getToken())
                // 兼容只认 X-Api-Key 的代理网关（与 StreamAnalysisService 一致）
                .header("X-Api-Key", config.getToken())
                .header("Content-Type", "application/json")
                .post(RequestBody.create(MediaType.parse("application/json; charset=utf-8"), body.toString()))
                .build();

        try (Response response = client.newCall(httpRequest).execute()) {
            String responseBody = response.body() == null ? "" : response.body().string();
            if (!response.isSuccessful()) {
                log.error("AI 合规复核请求失败：status={}, body={}", response.code(), responseBody);
                throw new BusinessException("AI 复核服务返回异常（HTTP " + response.code() + "）");
            }
            return extractContent(responseBody, config.getModel());
        } catch (BusinessException e) {
            throw e;
        } catch (IOException e) {
            log.error("AI 合规复核请求异常", e);
            throw new BusinessException("AI 复核请求失败：" + e.getMessage());
        }
    }

    private String extractContent(String responseBody, String model) {
        JSONObject root = new JSONObject(responseBody);
        JSONArray choices = root.optJSONArray("choices");
        if (choices == null || choices.length() == 0) {
            throw new BusinessException("AI 复核未返回结果，请稍后重试；若持续失败，请更换 AI 复核模型");
        }
        JSONObject choice = choices.getJSONObject(0);
        JSONObject message = choice.optJSONObject("message");
        String content = message == null ? "" : message.optString("content", "");
        if (StrUtil.isBlank(content)) {
            String finishReason = choice.optString("finish_reason", "");
            String reasoning = message == null ? "" : message.optString("reasoning_content", "");
            log.error("AI 复核返回内容为空：model={}, finish_reason={}, reasoningLength={}, body={}",
                    model, finishReason, reasoning.length(), StrUtil.maxLength(responseBody, 500));
            if ("length".equalsIgnoreCase(finishReason)) {
                throw new EmptyContentException(finishReason, reasoning.length(),
                        "待复核内容较长，模型输出额度已被思考内容占满，未生成结论（model=" + model
                                + "，推理内容长度=" + reasoning.length() + "）。"
                                + "请减少待复核内容后重试，或在平台将当前应用的 AI 复核模型更换为"
                                + "非推理模型/输出上限更大的模型。");
            }
            throw new EmptyContentException(finishReason, reasoning.length(),
                    "模型未返回有效结论（model=" + model
                            + "，finish_reason=" + finishReason + "）。"
                            + "请稍后重试；若持续失败，请在平台更换 AI 复核模型。");
        }
        return content;
    }

    /**
     * 模型只输出推理内容、正文为空时抛出，携带 finish_reason 以便按需重试
     */
    private static class EmptyContentException extends BusinessException {

        private final String finishReason;

        private final int reasoningLength;

        EmptyContentException(String finishReason, int reasoningLength, String message) {
            super(message);
            this.finishReason = finishReason;
            this.reasoningLength = reasoningLength;
        }

        String getFinishReason() {
            return finishReason;
        }

        int getReasoningLength() {
            return reasoningLength;
        }
    }
}