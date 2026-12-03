package cn.callfans.social.api.config.server.impl.dispatch.strategy;

import cn.callfans.social.api.config.api.dispatch.model.content.ContentConfig;
import cn.callfans.social.api.config.api.dispatch.model.content.ContentPlan;
import cn.callfans.social.api.config.api.dispatch.model.content.TopicPoolConfig;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.service.dispatch.StrategyContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class ContentStrategyExecutor {

    private final ObjectMapper objectMapper;

    public ContentStrategyExecutor(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public void generateScript(StrategyContext context) {
        // 只有PL类型的任务才执行内容策略
        Map<String, Object> taskData = context.getEvent() != null ? context.getEvent().getTaskData() : null;
        if (taskData == null || !taskData.containsKey("dispatchContent")) {
            log.info("非PL类型任务，跳过内容策略, eventId={}",
                    context.getEvent() != null ? context.getEvent().getId() : null);
            return;
        }
        String dispatchContent = String.valueOf(taskData.get("dispatchContent"));

        Map<String, Object> rawConfig = findConfig(context, EventStrategyEnum.CONTENT_STRATEGY);
        context.setContentConfig(rawConfig);

        log.info("内容策略执行, eventId={}, config={}", context.getEvent().getId(), rawConfig);

        ContentConfig config = ContentConfig.fromMap(rawConfig);
        config.applyDefaults();

        ContentPlan plan = ContentPlan.builder()
                .config(config)
                .build();
        plan.build();

        // 从内容策略记录读取霸屏状态
        boolean screenDominance = Boolean.TRUE.equals(findIsFullScreen(context));

        // 构建详细内容执行计划（含话术分配、频率、霸屏判断）
        Map<String, Object> executionPlan = buildExecutionPlan(config, dispatchContent, plan, screenDominance);

        try {
            String planJson = objectMapper.writeValueAsString(executionPlan);
            context.setGeneratedScript(planJson);
        } catch (JsonProcessingException e) {
            log.error("内容策略序列化失败, eventId={}", context.getEvent().getId(), e);
        }

        log.info("内容策略计划生成完成, eventId={}, topics={}, warnings={}",
                context.getEvent().getId(),
                plan.getTopicPlans().size(),
                plan.getWarnings().size());

        if (!plan.getWarnings().isEmpty()) {
            for (String w : plan.getWarnings()) {
                log.warn("内容策略告警: eventId={}, detail={}", context.getEvent().getId(), w);
            }
        }

        // 从解析好的 ContentConfig 组装 RPA 变量
        Map<String, Object> contentVars = buildRpaVars(config, dispatchContent, config.getInteractionIntimacy(), screenDominance);
        Map<String, Object> existing = context.getRpaVars();
        if (existing == null) {
            context.setRpaVars(contentVars);
        } else {
            existing.putAll(contentVars);
        }

        // 如果设备数已知, 估算每个话题分配设备数
        if (taskData != null) {
            Object execCount = taskData.get("executeCount");
            if (execCount instanceof Number) {
                int total = ((Number) execCount).intValue();
                for (ContentPlan.TopicPlan tp : plan.getTopicPlans()) {
                    int estimatedDevices = Math.round(total * tp.getWeight() / 100.0f);
                    log.debug("话题 [{}] 预计分配 {} 台设备 (权重 {}%)",
                            tp.getName(), estimatedDevices, tp.getWeight());
                }
            }
        }
    }

    private Map<String, Object> findConfig(StrategyContext context, EventStrategyEnum type) {
        if (context.getStrategies() == null) {
            return null;
        }
        return context.getStrategies().stream()
                .filter(s -> type == s.getStrategyType())
                .findFirst()
                .map(EventStrategy::getContent)
                .orElse(null);
    }

    private Boolean findIsFullScreen(StrategyContext context) {
        if (context.getStrategies() == null) return false;
        return context.getStrategies().stream()
                .filter(s -> EventStrategyEnum.CONTENT_STRATEGY == s.getStrategyType())
                .findFirst()
                .map(EventStrategy::getIsFullScreen)
                .orElse(false);
    }

    /**
     * 构建详细内容执行计划: 含话术分配、发送频率、霸屏判断
     */
    private Map<String, Object> buildExecutionPlan(ContentConfig config, String dispatchContent, ContentPlan plan, boolean screenDominance) {
        Map<String, Object> planMap = new LinkedHashMap<>();
        planMap.put("scriptType", "PL");
        planMap.put("dispatchContent", dispatchContent);

        Integer intimacy = config.getInteractionIntimacy();

        planMap.put("interactionIntimacy", intimacy);
        planMap.put("screenDominance", screenDominance);

        List<Map<String, Object>> topics = new ArrayList<>();
        if (config.getTopics() != null) {
            for (TopicPoolConfig topic : config.getTopics()) {
                Map<String, Object> t = new LinkedHashMap<>();
                t.put("name", topic.getName());
                t.put("weight", topic.getWeight() != null ? topic.getWeight() : 0);
                t.put("expansionMode", topic.getExpansionMode());

                // 最终发送的话术 = topic.contentPool 或 dispatchContent
                List<String> messages = resolveTopicContent(topic, dispatchContent);
                t.put("messages", messages);

                // 该话题每分钟发送次数 = intimacy × weight%
                if (intimacy != null && intimacy > 0 && topic.getWeight() != null && topic.getWeight() > 0) {
                    int msgPerMin = (int) Math.round(intimacy * topic.getWeight() / 100.0);
                    if (msgPerMin < 1) msgPerMin = 1;
                    t.put("messagesPerMinute", msgPerMin);
                    t.put("intervalSeconds", (int) Math.ceil(60.0 / msgPerMin));
                } else {
                    t.put("messagesPerMinute", 0);
                    t.put("intervalSeconds", 0);
                }

                topics.add(t);
            }
        }
        planMap.put("topics", topics);

        return planMap;
    }

    private Map<String, Object> buildRpaVars(ContentConfig config, String dispatchContent, Integer intimacy, boolean screenDominance) {
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("scriptType", "PL");
        if (dispatchContent != null) vars.put("dispatchContent", dispatchContent);
        if (config.getInteractionMode() != null) vars.put("interactionMode", config.getInteractionMode());
        if (intimacy != null) vars.put("interactionIntimacy", intimacy);
        if (config.getTopicControl() != null) vars.put("topicControl", config.getTopicControl());
        if (config.getMatchTag() != null) vars.put("matchTag", config.getMatchTag());
        if (config.getTopicDeviceType() != null) vars.put("topicDeviceType", config.getTopicDeviceType());
        if (config.getTopicDeviceAssign() != null) vars.put("topicDeviceAssign", config.getTopicDeviceAssign());
        if (config.getTopicPoolType() != null) vars.put("topicPoolType", config.getTopicPoolType());
        if (config.getTopicPool() != null) vars.put("topicPool", config.getTopicPool());
        vars.put("screenDominance", screenDominance);

        // 话题话术分配 + 频率计算 + 扩容模式
        if (config.getTopics() != null && !config.getTopics().isEmpty()) {
            List<Map<String, Object>> topicContentList = new ArrayList<>();
            for (TopicPoolConfig topic : config.getTopics()) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("name", topic.getName());
                entry.put("weight", topic.getWeight() != null ? topic.getWeight() : 0);
                entry.put("expansionMode", topic.getExpansionMode());

                List<String> pool = resolveTopicContent(topic, dispatchContent);
                entry.put("contentPool", pool);

                // 频次推算
                if (intimacy != null && intimacy > 0 && topic.getWeight() != null && topic.getWeight() > 0) {
                    int msgPerMin = (int) Math.round(intimacy * topic.getWeight() / 100.0);
                    if (msgPerMin < 1) msgPerMin = 1;
                    entry.put("messagesPerMinute", msgPerMin);
                    entry.put("intervalSeconds", (int) Math.ceil(60.0 / msgPerMin));
                }

                topicContentList.add(entry);
            }
            vars.put("topicContents", topicContentList);
        }

        return vars;
    }

    /**
     * 解析话题话术内容: 优先取自话题的 contentPool (含 presetTopicPoolContent), 
     * 若无则用 dispatchContent 兜底
     */
    private List<String> resolveTopicContent(TopicPoolConfig topic, String dispatchContent) {
        List<String> messages = new ArrayList<>();
        if (topic.getContentPool() != null && !topic.getContentPool().isEmpty()) {
            messages.addAll(topic.getContentPool());
        } else if (dispatchContent != null) {
            messages.add(dispatchContent);
        }
        return messages;
    }
}
