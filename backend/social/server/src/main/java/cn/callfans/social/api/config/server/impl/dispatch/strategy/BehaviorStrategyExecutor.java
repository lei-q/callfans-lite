package cn.callfans.social.api.config.server.impl.dispatch.strategy;

import cn.callfans.social.api.config.api.dispatch.model.behavior.BehaviorConfig;
import cn.callfans.social.api.config.api.dispatch.model.behavior.BehaviorPlan;
import cn.callfans.social.api.config.api.dispatch.model.behavior.DeviceSelectionConfig;
import cn.callfans.social.api.config.api.dispatch.model.behavior.EntryRhythmConfig;
import cn.callfans.social.api.config.api.dispatch.model.behavior.EventScaleConfig;
import cn.callfans.social.api.config.api.dispatch.model.behavior.ExitRhythmConfig;
import cn.callfans.social.api.config.api.dispatch.model.behavior.OperationFrequencyConfig;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.EntryRhythmEnum;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.ExitRhythmEnum;
import cn.callfans.social.api.config.api.enums.OperationFrequencyEnum;
import cn.callfans.social.api.config.api.service.dispatch.Strategy;
import cn.callfans.social.api.config.api.service.dispatch.StrategyContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class BehaviorStrategyExecutor implements Strategy {

    private final ObjectMapper objectMapper;

    public BehaviorStrategyExecutor(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void execute(StrategyContext context) {
        Map<String, Object> rawConfig = findConfig(context, EventStrategyEnum.BEHAVIOR_STRATEGY);
        context.setBehaviorConfig(rawConfig);

        log.info("行为策略执行, eventId={}, config={}", context.getEvent().getId(), rawConfig);

        BehaviorConfig config = BehaviorConfig.fromMap(rawConfig);

        applyFlatDefaults(config, rawConfig, context);

        BehaviorPlan plan = BehaviorPlan.builder()
                .config(config)
                .build();

        plan.validate();
        plan.buildDeviceSelectionPlan();
        plan.computeEntryTimeline();
        plan.computeExitTimeline();

        try {
            String planJson = objectMapper.writeValueAsString(plan);
            context.setGeneratedScript(planJson);
        } catch (JsonProcessingException e) {
            log.error("行为策略序列化失败, eventId={}", context.getEvent().getId(), e);
        }

        log.info("行为策略计划生成完成, eventId={}, entryEvents={}, exitEvents={}",
                context.getEvent().getId(),
                plan.getEntrySchedule().size(),
                plan.getExitSchedule().size());

        // 从解析好的 BehaviorConfig 组装 RPA 变量
        Map<String, Object> rpaVars = buildRpaVars(config);
        context.setRpaVars(rpaVars);
        log.info("行为策略RPA变量组装完成, eventId={}, vars={}", context.getEvent().getId(), rpaVars);
    }

    private Map<String, Object> buildRpaVars(BehaviorConfig config) {
        Map<String, Object> vars = new LinkedHashMap<>();
        if (config.getEventMode() != null) vars.put("eventMode", config.getEventMode());
        if (config.getEntryMode() != null) vars.put("entryMode", config.getEntryMode());
        if (config.getSimulationBehavior() != null) vars.put("simulationBehavior", config.getSimulationBehavior());
        return vars;
    }

    private void applyFlatDefaults(BehaviorConfig config, Map<String, Object> rawConfig, StrategyContext context) {
        if (rawConfig == null) return;

        if (config.getEntryRhythm() == null) {
            EntryRhythmConfig erc = new EntryRhythmConfig();
            Object entryRhythmVal = rawConfig.get("entryRhythm");
            if (entryRhythmVal instanceof String) {
                try {
                    erc.setType(EntryRhythmEnum.valueOf((String) entryRhythmVal));
                } catch (IllegalArgumentException e) {
                    erc.setType(EntryRhythmEnum.S_SHAPE);
                }
            } else {
                erc.setType(EntryRhythmEnum.S_SHAPE);
            }
            config.setEntryRhythm(erc);
        }

        if (config.getExitRhythm() == null) {
            ExitRhythmConfig erc = new ExitRhythmConfig();
            Object exitRhythmVal = rawConfig.get("exitRhythm");
            if (exitRhythmVal instanceof String) {
                try {
                    erc.setType(ExitRhythmEnum.valueOf((String) exitRhythmVal));
                } catch (IllegalArgumentException e) {
                    erc.setType(ExitRhythmEnum.NATURAL_DECAY);
                }
            } else {
                erc.setType(ExitRhythmEnum.NATURAL_DECAY);
            }
            config.setExitRhythm(erc);
        }

        if (config.getOperationFrequency() == null) {
            OperationFrequencyConfig ofc = new OperationFrequencyConfig();
            Object freqVal = rawConfig.get("operationFrequency");
            if (freqVal instanceof String) {
                try {
                    ofc.setType(OperationFrequencyEnum.valueOf((String) freqVal));
                } catch (IllegalArgumentException e) {
                    ofc.setType(OperationFrequencyEnum.MED_FREQ);
                }
            } else {
                ofc.setType(OperationFrequencyEnum.MED_FREQ);
            }
            config.setOperationFrequency(ofc);
        }

        if (config.getEventMode() == null) {
            config.setEventMode((String) rawConfig.get("eventMode"));
        }
        if (config.getEntryMode() == null) {
            config.setEntryMode((String) rawConfig.get("entryMode"));
        }
        if (config.getSimulationBehavior() == null) {
            config.setSimulationBehavior((String) rawConfig.get("simulationBehavior"));
        }

        if (config.getEntryRhythm().getTotalDevices() == null && context.getEvent() != null) {
            Map<String, Object> taskData = context.getEvent().getTaskData();
            if (taskData != null && taskData.containsKey("executeCount")) {
                config.getEntryRhythm().setTotalDevices(((Number) taskData.get("executeCount")).intValue());
            }
        }

        if (config.getEntryRhythm().getTotalDurationSeconds() == null && context.getEvent() != null
                && context.getEvent().getStartTime() != null && context.getEvent().getEndTime() != null) {
            long duration = java.time.Duration.between(
                    context.getEvent().getStartTime(), context.getEvent().getEndTime()).getSeconds();
            config.getEntryRhythm().setTotalDurationSeconds((int) Math.max(duration, 60));
        }

        if (config.getDeviceSelection() == null) {
            config.setDeviceSelection(new DeviceSelectionConfig());
        }
        config.getDeviceSelection().applyDefaults();

        if (config.getEventScale() == null) {
            EventScaleConfig esc = new EventScaleConfig();
            Object totalDevicesVal = rawConfig.get("totalDevices");
            if (totalDevicesVal instanceof Number) {
                esc.setTotalDevices(((Number) totalDevicesVal).intValue());
            }
            Object deviceScopeVal = rawConfig.get("deviceScope");
            if (deviceScopeVal instanceof String) {
                esc.setDeviceScope((String) deviceScopeVal);
            }
            config.setEventScale(esc);
        }
        config.getEventScale().applyDefaults();

        if (config.getEntryRhythm().getTotalDevices() == null && config.getEventScale().getTotalDevices() != null) {
            config.getEntryRhythm().setTotalDevices(config.getEventScale().getTotalDevices());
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
