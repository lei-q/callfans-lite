package cn.callfans.social.api.config.api.dispatch.model.risk;

import lombok.Data;
import java.util.Map;

@Data
public class CircuitBreakerConfig {
    /** 事件级失败率默认阈值（20%，与需求一致）；未配置 / ≤0 时由 {@link #applyDefaults()} 填充。RiskPolicy 引用本常量作为唯一来源 */
    public static final double DEFAULT_FAILURE_RATE_THRESHOLD = 0.2;
    /** 默认熔断动作：暂停事件（可恢复、风险最小）。未配置时由 {@link #applyDefaults()} 填充 */
    public static final String DEFAULT_ACTION_TYPE = "GLOBAL_PAUSE";

    private String conditionType;
    private String actionType;
    private Integer windowMinutes;
    private Double failureRateThreshold;
    private Boolean detectCaptcha;
    private Boolean detectLoginLimit;
    private Boolean detectBatchAnomaly;
    private Double groupFailureRateThreshold;

    public static CircuitBreakerConfig fromMap(Map<String, Object> config) {
        CircuitBreakerConfig cfg = new CircuitBreakerConfig();
        if (config == null) return cfg;

        if (config.containsKey("conditionType"))
            cfg.conditionType = (String) config.get("conditionType");
        if (config.containsKey("actionType"))
            cfg.actionType = (String) config.get("actionType");
        if (config.containsKey("windowMinutes"))
            cfg.windowMinutes = ((Number) config.get("windowMinutes")).intValue();
        if (config.containsKey("failureRateThreshold"))
            cfg.failureRateThreshold = ((Number) config.get("failureRateThreshold")).doubleValue();
        if (config.containsKey("detectCaptcha"))
            cfg.detectCaptcha = (Boolean) config.get("detectCaptcha");
        if (config.containsKey("detectLoginLimit"))
            cfg.detectLoginLimit = (Boolean) config.get("detectLoginLimit");
        if (config.containsKey("detectBatchAnomaly"))
            cfg.detectBatchAnomaly = (Boolean) config.get("detectBatchAnomaly");
        if (config.containsKey("groupFailureRateThreshold"))
            cfg.groupFailureRateThreshold = ((Number) config.get("groupFailureRateThreshold")).doubleValue();
        return cfg;
    }

    public void applyDefaults() {
        if (conditionType == null) conditionType = "FAILURE_RATE_AND_PLATFORM";
        if (actionType == null) actionType = DEFAULT_ACTION_TYPE;
        if (windowMinutes == null || windowMinutes <= 0) windowMinutes = 5;
        if (failureRateThreshold == null || failureRateThreshold <= 0) failureRateThreshold = DEFAULT_FAILURE_RATE_THRESHOLD;
        if (detectCaptcha == null) detectCaptcha = true;
        if (detectLoginLimit == null) detectLoginLimit = true;
        if (detectBatchAnomaly == null) detectBatchAnomaly = true;
        if (groupFailureRateThreshold == null || groupFailureRateThreshold <= 0) groupFailureRateThreshold = DEFAULT_FAILURE_RATE_THRESHOLD;
    }
}
