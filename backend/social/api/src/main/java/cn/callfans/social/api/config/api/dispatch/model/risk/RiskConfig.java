package cn.callfans.social.api.config.api.dispatch.model.risk;

import lombok.Data;
import java.util.List;
import java.util.Map;

@Data
public class RiskConfig {
    private CircuitBreakerConfig circuitBreaker;
    private DeviceExceptionConfig deviceException;
    private List<AnomalyTypeConfig> anomalyTypes;
    private List<AnomalyTypeConfig> detectionRules;
    private Double actionFailureRate;

    @SuppressWarnings("unchecked")
    public static RiskConfig fromMap(Map<String, Object> config) {
        if (config == null) return new RiskConfig();

        RiskConfig cfg = new RiskConfig();

        if (config.containsKey("circuitBreaker") && config.get("circuitBreaker") instanceof Map) {
            cfg.circuitBreaker = CircuitBreakerConfig.fromMap((Map<String, Object>) config.get("circuitBreaker"));
        }
        if (config.containsKey("deviceException") && config.get("deviceException") instanceof Map) {
            cfg.deviceException = DeviceExceptionConfig.fromMap((Map<String, Object>) config.get("deviceException"));
        }
        if (config.containsKey("anomalyTypes")) {
            cfg.anomalyTypes = AnomalyTypeConfig.fromList(config.get("anomalyTypes"));
        }
        if (config.containsKey("detectionRules")) {
            cfg.detectionRules = AnomalyTypeConfig.fromList(config.get("detectionRules"));
        }
        if (config.containsKey("actionFailureRate") && config.get("actionFailureRate") instanceof Number) {
            cfg.actionFailureRate = ((Number) config.get("actionFailureRate")).doubleValue();
        }

        applyFlatOverrides(cfg, config);

        return cfg;
    }

    @SuppressWarnings("unchecked")
    private static void applyFlatOverrides(RiskConfig cfg, Map<String, Object> config) {
        if (config == null) return;

        if (cfg.circuitBreaker == null) {
            cfg.circuitBreaker = new CircuitBreakerConfig();
        }

        // actionFailureRate 覆盖熔断阈值（数据库存百分比如 20.0，归一化为 0.2）
        if (config.containsKey("actionFailureRate") && config.get("actionFailureRate") instanceof Number) {
            double raw = ((Number) config.get("actionFailureRate")).doubleValue();
            if (raw > 1) raw = raw / 100.0;
            cfg.circuitBreaker.setFailureRateThreshold(raw);
        }

        if (config.containsKey("failureThreshold") && config.get("failureThreshold") instanceof Number) {
            double raw = ((Number) config.get("failureThreshold")).doubleValue();
            if (raw > 1) raw = raw / 100.0;
            cfg.circuitBreaker.setFailureRateThreshold(raw);
        }
        if (config.containsKey("blockStrategy") && config.get("blockStrategy") instanceof String) {
            String strategy = (String) config.get("blockStrategy");
            cfg.circuitBreaker.setActionType(switch (strategy) {
                case "GLOBAL_PAUSE" -> "GLOBAL_PAUSE";
                case "GLOBAL_EXIT" -> "GLOBAL_EXIT";
                default -> "GLOBAL_PAUSE_DECAY_EXIT";
            });
        }

        if (cfg.deviceException == null) {
            cfg.deviceException = new DeviceExceptionConfig();
        }

        if (config.containsKey("deviceExclusion") && config.get("deviceExclusion") instanceof Boolean) {
            cfg.deviceException.setExcludeEnabled((Boolean) config.get("deviceExclusion"));
        }
        if (config.containsKey("abnormalDeviceRecord") && config.get("abnormalDeviceRecord") instanceof Boolean) {
            cfg.deviceException.setRecordEnabled((Boolean) config.get("abnormalDeviceRecord"));
        }
    }

    public void applyDefaults() {
        if (circuitBreaker == null) {
            circuitBreaker = new CircuitBreakerConfig();
        }
        // 全局默认失败率阈值 20%：熔断器未设置时，先用顶层 actionFailureRate（若有），否则落到 CircuitBreakerConfig 默认值
        if (circuitBreaker.getFailureRateThreshold() == null || circuitBreaker.getFailureRateThreshold() <= 0) {
            if (actionFailureRate != null && actionFailureRate > 0) {
                double rate = actionFailureRate > 1 ? actionFailureRate / 100.0 : actionFailureRate;
                circuitBreaker.setFailureRateThreshold(rate);
            }
        }
        circuitBreaker.applyDefaults();

        if (deviceException == null) {
            deviceException = new DeviceExceptionConfig();
        }
        deviceException.applyDefaults();
    }
}
