package cn.callfans.social.api.config.server.impl.compliance;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.compliance.ComplianceModelConfig;
import cn.callfans.social.api.config.api.dto.compliance.ComplianceReviewRequest;
import cn.callfans.social.api.config.api.entities.ApplicationManagement;
import cn.callfans.social.api.config.api.enums.AppAreaEnum;
import cn.callfans.social.api.config.api.service.IApplicationManagementService;
import cn.callfans.social.api.config.api.service.IComplianceAiInvoker;
import cn.callfans.social.api.config.api.service.IPlatformAiModelProvider;
import cn.callfans.social.api.config.api.vo.compliance.ComplianceHit;
import cn.callfans.social.api.config.api.vo.compliance.ComplianceReviewResponse;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * @描述：内容合规 AI 语义复核服务（第二层，按规则域分别调用模型）
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Slf4j
@Service
public class ComplianceReviewService {

    private static final String DOMAIN_DOMESTIC = "domestic";

    private static final String DOMAIN_OVERSEAS = "overseas";

    private static final String SOURCE_AI = "ai";

    private static final Set<String> AI_LEVELS = Set.of("high", "medium", "low");

    /**
     * 提示词中最多列出的词库命中数，避免超长文本把提示词撑大
     */
    private static final int MAX_PROMPT_LEXICON_HITS = 50;

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 国内域系统提示词外部文件路径；为空时使用 classpath 内置
     */
    @Value("${compliance.ai.prompt-domestic-path:}")
    private String domesticPromptPath;

    /**
     * 海外域系统提示词外部文件路径；为空时使用 classpath 内置
     */
    @Value("${compliance.ai.prompt-overseas-path:}")
    private String overseasPromptPath;

    /**
     * API 地址
     */
    @Value("${openai.api.url:https://openai.weavex.tech/v1/chat/completions}")
    private String apiUrl;

    /**
     * API 令牌：优先使用平台模型配置；平台不可用时才使用本地配置（{@code openai.api.token}
     * 或环境变量 {@code OPENAI_API_TOKEN}）。无默认值，未配置时由调用器报"AI 复核不可用"。
     */
    @Value("${openai.api.token:}")
    private String apiToken;

    @Resource
    private IComplianceAiInvoker complianceAiInvoker;

    @Resource
    private IPlatformAiModelProvider platformAiModelProvider;

    @Resource
    private IApplicationManagementService applicationManagementService;

    /**
     * AI 语义复核
     *
     * @param request 复核入参
     * @return 复核结果
     */
    public ComplianceReviewResponse review(ComplianceReviewRequest request) {
        if (request == null || StrUtil.isBlank(request.getText())) {
            throw new BusinessException("待复核文案不能为空");
        }

        String text = request.getText();
        String domain = resolveDomain(request);
        ComplianceModelConfig config = resolveModelConfig(request, domain);
        String model = config.getModel();

        String content = complianceAiInvoker.invoke(
                config,
                buildSystemPrompt(domain),
                buildUserPrompt(request, text));

        ComplianceReviewResponse result = new ComplianceReviewResponse();
        result.setReviewId(IdUtil.fastSimpleUUID());
        result.setDomain(domain);
        result.setModel(model);
        result.setReviewedAt(LocalDateTime.now().format(TIME_FORMATTER));
        result.setHits(new ArrayList<>());
        parseContent(content, text, result);
        return result;
    }

    /**
     * 解析模型配置：优先平台 AI_REVIEW 场景配置，其次请求指定的模型名；
     * 均未配置时提示到平台配置。
     * <p>只允许请求指定模型名称，endpoint 与 token 一律以服务端配置为准，
     * 避免外部传入地址或令牌造成 SSRF 与密钥外带。
     */
    private ComplianceModelConfig resolveModelConfig(ComplianceReviewRequest request, String domain) {
        ComplianceModelConfig requested = request.getModelConfig();
        String requestedModel = requested == null ? null : StrUtil.trimToNull(requested.getModel());
        ComplianceModelConfig config = null;
        String platformError = null;
        try {
            config = platformAiModelProvider.getConfig(
                    request.getAppId(), request.getPlatform(), domain);
        } catch (BusinessException e) {
            platformError = e.getMessage();
        }
        if (config == null) {
            if (StrUtil.isBlank(apiToken)) {
                throw new BusinessException("AI 复核不可用："
                        + StrUtil.blankToDefault(platformError, "平台模型配置未保存")
                        + "；本地也未配置访问令牌（openai.api.token）");
            }
            config = new ComplianceModelConfig();
        }
        if (StrUtil.isBlank(config.getModel())) {
            if (StrUtil.isNotBlank(requestedModel)) {
                config.setModel(requestedModel);
            } else if (StrUtil.isNotBlank(request.getModel())) {
                config.setModel(request.getModel());
            } else {
                throw new BusinessException("未配置 AI 复核模型：请到平台「系统设置-模型管理」为该应用配置 AI_REVIEW 场景模型"
                        + (StrUtil.isBlank(request.getAppId()) ? "" : "（appId=" + request.getAppId() + "）")
                        + "，或通过 model/modelConfig 指定模型名");
            }
        }
        if (StrUtil.isBlank(config.getEndpoint())) {
            config.setEndpoint(apiUrl);
        }
        if (StrUtil.isBlank(config.getToken())) {
            config.setToken(apiToken);
        }
        return config;
    }

    /**
     * 系统提示词：优先读取外部文件（改文件即生效，无需发版），未配置时回退 classpath 内置。
     */
    private String buildSystemPrompt(String domain) {
        boolean overseas = DOMAIN_OVERSEAS.equals(domain);
        String classpathResource = overseas
                ? "compliance/prompts/ai-review-overseas.txt"
                : "compliance/prompts/ai-review-domestic.txt";
        String externalPath = overseas ? overseasPromptPath : domesticPromptPath;
        return loadPrompt(classpathResource, externalPath);
    }

    /**
     * 加载系统提示词：优先外部文件；未配置或读取失败时回退内置。
     */
    private String loadPrompt(String classpathResource, String externalPath) {
        if (StrUtil.isNotBlank(externalPath)) {
            try {
                Path path = Path.of(externalPath);
                if (Files.exists(path)) {
                    return Files.readString(path, StandardCharsets.UTF_8);
                }
                log.warn("外部提示词文件不存在，回退内置: path={}", externalPath);
            } catch (IOException e) {
                log.warn("读取外部提示词失败，回退内置: path={}, error={}", externalPath, e.getMessage());
            }
        }
        try (InputStream in = new ClassPathResource(classpathResource).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new BusinessException("加载内置提示词失败：" + classpathResource);
        }
    }

    /**
     * 用户提示词
     */
    private String buildUserPrompt(ComplianceReviewRequest request, String text) {
        return """
                平台：%s
                语言/地区：%s
                %s待复核文案：
                %s
                """.formatted(
                StrUtil.blankToDefault(request.getPlatform(), "未指定"),
                StrUtil.blankToDefault(request.getLocale(), "未指定"),
                buildLexiconHitBlock(request.getLexiconHits(), request.getLexiconVersion(), text),
                text);
    }

    /**
     * 构造【词库已命中】区块：下标以原文为准，片段以原文切片为准，过滤越界和重复项。
     */
    private String buildLexiconHitBlock(List<ComplianceHit> hits, String lexiconVersion, String text) {
        if (hits == null || hits.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder("【词库已命中】");
        String version = StrUtil.trimToNull(lexiconVersion);
        if (version != null) {
            builder.append("（词库版本：").append(version).append("）");
        }
        builder.append("以下片段由词库确定性判定，不要重复判定同一类别，只补充其他语义风险或解释：\n");
        Set<String> seen = new HashSet<>();
        int count = 0;
        for (ComplianceHit hit : hits) {
            if (hit == null) {
                continue;
            }
            int start = hit.getStart();
            int end = hit.getEnd();
            if (start < 0 || end > text.length() || start >= end) {
                continue;
            }
            String category = StrUtil.blankToDefault(hit.getCategory(), "未分类");
            String level = StrUtil.blankToDefault(hit.getLevel(), "critical");
            if (!seen.add(start + ":" + end + ":" + category)) {
                continue;
            }
            builder.append(++count).append(". [").append(start).append(',').append(end).append(") “")
                    .append(text, start, end).append("”；类别：").append(category)
                    .append("；级别：").append(level).append('\n');
            if (count >= MAX_PROMPT_LEXICON_HITS) {
                builder.append("（仅列出前 ").append(MAX_PROMPT_LEXICON_HITS).append(" 条词库命中）\n");
                break;
            }
        }
        return count == 0 ? "" : builder.toString();
    }

    /**
     * 解析模型输出，字段缺失或脏数据均做容错
     */
    private void parseContent(String content, String text, ComplianceReviewResponse result) {
        String json = stripCodeFence(content);
        try {
            JSONObject root = new JSONObject(json);
            result.setUnableToJudge(root.optBoolean("unableToJudge", false));
            JSONArray hitArray = root.optJSONArray("hits");
            if (hitArray == null || hitArray.length() == 0) {
                return;
            }

            List<ComplianceHit> hits = new ArrayList<>(hitArray.length());
            for (int i = 0; i < hitArray.length(); i++) {
                JSONObject item = hitArray.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                int start = item.optInt("start", -1);
                int end = item.optInt("end", -1);
                String snippet = item.optString("snippet", "");
                int[] located = locate(text, start, end, snippet);
                if (located == null) {
                    log.warn("AI 复核命中无法定位已丢弃：start={}, end={}, snippet={}", start, end, snippet);
                    continue;
                }
                start = located[0];
                end = located[1];
                ComplianceHit hit = new ComplianceHit();
                hit.setStart(start);
                hit.setEnd(end);
                // snippet 一律以原文切片为准，避免模型改写
                hit.setSnippet(text.substring(start, end));
                hit.setCategory(item.optString("category", ""));
                hit.setLevel(normalizeLevel(item.optString("level", "")));
                hit.setSource(SOURCE_AI);
                hit.setReason(blankToNull(item.optString("reason", "")));
                hit.setBasis(blankToNull(item.optString("basis", "")));
                hit.setLegalRisk(blankToNull(item.optString("legalRisk", "")));
                hit.setPlatformRisk(blankToNull(item.optString("platformRisk", "")));
                hit.setReplacement(blankToNull(item.optString("replacement", "")));
                hit.setAlternatives(toAlternatives(item.optJSONArray("alternatives")));
                hit.setMissingInfo(blankToNull(item.optString("missingInfo", "")));
                hits.add(hit);
            }
            hits.sort(Comparator.comparingInt(ComplianceHit::getStart));
            result.setHits(hits);
        } catch (Exception e) {
            // 解析失败不抛异常，返回"无法判定"由前端提示
            log.error("AI 复核结果解析失败：{}", json, e);
            result.setUnableToJudge(true);
        }
    }

    /**
     * 校验并修正模型返回的下标。
     * 下标合法且切片与 snippet 一致直接采用；不一致时按 snippet 在原文中就近重新定位；
     * 定位不到返回 null，由调用方丢弃，避免高亮或替换错位。
     */
    private int[] locate(String text, int start, int end, String snippet) {
        boolean indexValid = start >= 0 && end <= text.length() && start < end;
        if (indexValid && StrUtil.isNotBlank(snippet)) {
            if (text.substring(start, end).equals(snippet)) {
                return new int[]{start, end};
            }
        } else if (indexValid && StrUtil.isBlank(snippet)) {
            // 无片段可比对，下标自身合法即采用
            return new int[]{start, end};
        }
        if (StrUtil.isBlank(snippet)) {
            return null;
        }
        int from = Math.max(0, start);
        int index = text.indexOf(snippet, from);
        if (index < 0 && from > 0) {
            index = text.indexOf(snippet);
        }
        if (index >= 0) {
            return new int[]{index, index + snippet.length()};
        }
        return null;
    }

    /**
     * 去除可能的 markdown 代码块围栏并截取 JSON 主体
     */
    private String stripCodeFence(String content) {
        String trimmed = content == null ? "" : content.trim();
        if (trimmed.startsWith("```")) {
            int lineEnd = trimmed.indexOf('\n');
            if (lineEnd >= 0) {
                trimmed = trimmed.substring(lineEnd + 1).trim();
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3).trim();
            }
        }
        int first = trimmed.indexOf('{');
        int last = trimmed.lastIndexOf('}');
        if (first >= 0 && last > first) {
            return trimmed.substring(first, last + 1);
        }
        return trimmed;
    }

    private String normalizeLevel(String level) {
        String value = level == null ? "" : level.trim().toLowerCase(Locale.ROOT);
        return AI_LEVELS.contains(value) ? value : "medium";
    }

    private List<String> toAlternatives(JSONArray array) {
        List<String> alternatives = new ArrayList<>();
        if (array == null) {
            return alternatives;
        }
        for (int i = 0; i < array.length() && alternatives.size() < 2; i++) {
            String value = array.optString(i, "");
            if (StrUtil.isNotBlank(value)) {
                alternatives.add(value);
            }
        }
        return alternatives;
    }

    private String blankToNull(String value) {
        return StrUtil.isBlank(value) ? null : value;
    }

    /**
     * 解析规则域：优先按 appId 对应应用的地区推导，应用不存在或查询失败时回退前端传值
     */
    private String resolveDomain(ComplianceReviewRequest request) {
        String appId = request.getAppId();
        String requested = normalizeDomain(request.getDomain());
        if (StrUtil.isBlank(appId)) {
            return requested;
        }
        try {
            ApplicationManagement application = applicationManagementService.getById(appId);
            if (application == null) {
                log.warn("规则域校验：应用不存在，回退前端传值, appId={}", appId);
                return requested;
            }
            String appArea = AppAreaEnum.normalize(application.getAppArea());
            String derived = AppAreaEnum.OVERSEAS.name().equals(appArea)
                    ? DOMAIN_OVERSEAS : DOMAIN_DOMESTIC;
            if (StrUtil.isNotBlank(request.getDomain()) && !derived.equals(requested)) {
                log.warn("规则域与前端传值不一致, appId={}, appArea={}, 采用={}, 前端={}",
                        appId, appArea, derived, request.getDomain());
            }
            return derived;
        } catch (Exception e) {
            log.warn("规则域校验失败，回退前端传值, appId={}, error={}", appId, e.getMessage());
            return requested;
        }
    }

    /**
     * 规则域归一化：非 overseas 一律按 domestic 处理
     */
    private String normalizeDomain(String domain) {
        return DOMAIN_OVERSEAS.equalsIgnoreCase(domain == null ? "" : domain.trim())
                ? DOMAIN_OVERSEAS : DOMAIN_DOMESTIC;
    }
}