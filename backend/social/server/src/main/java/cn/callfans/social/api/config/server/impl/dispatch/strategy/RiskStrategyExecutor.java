package cn.callfans.social.api.config.server.impl.dispatch.strategy;

import cn.callfans.social.api.config.api.dispatch.model.risk.RiskConfig;
import cn.callfans.social.api.config.api.dispatch.model.risk.RiskPlan;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.service.dispatch.Strategy;
import cn.callfans.social.api.config.server.impl.dispatch.RiskPolicy;
import cn.callfans.social.api.config.api.service.dispatch.StrategyContext;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class RiskStrategyExecutor implements Strategy {

    private final ObjectMapper objectMapper;
    private final DispatchJobTaskRepository dispatchJobTaskRepository;

    public RiskStrategyExecutor(ObjectMapper objectMapper, DispatchJobTaskRepository dispatchJobTaskRepository) {
        this.objectMapper = objectMapper;
        this.dispatchJobTaskRepository = dispatchJobTaskRepository;
    }

    @Override
    public void execute(StrategyContext context) {
        Map<String, Object> rawConfig = findConfig(context, EventStrategyEnum.RISK_STRATEGY);
        context.setRiskConfig(rawConfig);

        log.info("风控策略执行, eventId={}, config={}", context.getEvent().getId(), rawConfig);

        RiskConfig config = RiskConfig.fromMap(rawConfig);
        config.applyDefaults();

        RiskPlan plan = RiskPlan.builder()
                .config(config)
                .build();
        plan.build();

        evaluateTaskRisk(context, config, plan);

        try {
            String planJson = objectMapper.writeValueAsString(plan);
            context.setGeneratedScript(planJson);
        } catch (JsonProcessingException e) {
            log.error("风控策略序列化失败, eventId={}", context.getEvent().getId(), e);
        }

        log.info("风控策略计划生成完成, eventId={}, warnings={}",
                context.getEvent().getId(), plan.getWarnings().size());
        if (!plan.getWarnings().isEmpty()) {
            log.warn("风控策略告警: eventId={}, details={}",
                    context.getEvent().getId(), plan.getWarnings());
        }
    }

    private void evaluateTaskRisk(StrategyContext context, RiskConfig config, RiskPlan plan) {
        Long projectId = context.getEvent().getProjectId();
        if (projectId == null) return;

        List<DispatchJobTask> tasks = dispatchJobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, projectId));

        if (CollUtil.isEmpty(tasks)) {
            log.info("该项目无任务记录, projectId={}", projectId);
            return;
        }

        Map<String, List<DispatchJobTask>> tasksByDevice = tasks.stream()
                .filter(t -> t.getDeviceId() != null)
                .collect(Collectors.groupingBy(t -> String.valueOf(t.getDeviceId())));

        int totalDevicesWithFailures = 0;
        int totalFailures = 0;
        int totalTimeouts = 0;

        for (Map.Entry<String, List<DispatchJobTask>> entry : tasksByDevice.entrySet()) {
            String deviceId = entry.getKey();
            List<DispatchJobTask> deviceTasks = entry.getValue();
            long failCount = deviceTasks.stream()
                    .filter(t -> t.getTaskStatus() == TaskStatusEnum.FAIL)
                    .count();
            long timeoutCount = deviceTasks.stream()
                    .filter(t -> t.getTaskStatus() == TaskStatusEnum.TIMEOUT)
                    .count();
            long combinedFailures = failCount + timeoutCount;

            if (combinedFailures > 0) {
                totalDevicesWithFailures++;
            }
            totalFailures += failCount;
            totalTimeouts += timeoutCount;

            if (config.getDeviceException() != null
                    && RiskPolicy.isDeviceFailureReached(combinedFailures,
                            config.getDeviceException().getFailureThreshold())) {
                String action = Boolean.TRUE.equals(config.getDeviceException().getExcludeEnabled())
                        ? "已从可用池排除" : "已记录冷却";
                plan.getWarnings().add(String.format(
                        "设备[%s]异常告警: 累计失败%d次(失败%d,超时%d), 阈值%d, %s",
                        deviceId, combinedFailures, failCount, timeoutCount,
                        config.getDeviceException().getFailureThreshold(), action));
            }

            if (config.getCircuitBreaker() != null
                    && config.getCircuitBreaker().getWindowMinutes() != null
                    && config.getCircuitBreaker().getFailureRateThreshold() != null) {
                LocalDateTime cutoff = LocalDateTime.now()
                        .minusMinutes(config.getCircuitBreaker().getWindowMinutes());
                List<DispatchJobTask> windowTasks = deviceTasks.stream()
                        .filter(t -> t.getTriggerTime() != null && t.getTriggerTime().isAfter(cutoff))
                        .toList();
                long windowTotal = windowTasks.size();
                if (windowTotal > 0) {
                    long windowFail = windowTasks.stream()
                            .filter(t -> t.getTaskStatus() == TaskStatusEnum.FAIL
                                    || t.getTaskStatus() == TaskStatusEnum.TIMEOUT)
                            .count();
                    double rate = (double) windowFail / windowTotal;
                    if (rate >= config.getCircuitBreaker().getFailureRateThreshold()) {
                        plan.getWarnings().add(String.format(
                                "设备[%s]熔断触发: 最近%d分钟失败率%.1f%%(%d/%d), 阈值%.0f%%",
                                deviceId,
                                config.getCircuitBreaker().getWindowMinutes(),
                                rate * 100, windowFail, windowTotal,
                                config.getCircuitBreaker().getFailureRateThreshold() * 100));
                    }
                }
            }
        }

        if (totalFailures > 0 || totalTimeouts > 0) {
            plan.getWarnings().add(String.format(
                    "项目任务执行统计: 共%d台设备异常, 失败%d次, 超时%d次",
                    totalDevicesWithFailures, totalFailures, totalTimeouts));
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
}
