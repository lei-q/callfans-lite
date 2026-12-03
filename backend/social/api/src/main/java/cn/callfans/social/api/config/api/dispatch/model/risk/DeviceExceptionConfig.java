package cn.callfans.social.api.config.api.dispatch.model.risk;

import lombok.Data;
import java.util.Map;

@Data
public class DeviceExceptionConfig {
    private Boolean recordEnabled;
    private Boolean excludeEnabled;
    private Integer failureThreshold;
    private Integer cooldownMinutes;

    public static DeviceExceptionConfig fromMap(Map<String, Object> config) {
        DeviceExceptionConfig cfg = new DeviceExceptionConfig();
        if (config == null) return cfg;

        if (config.containsKey("recordEnabled"))
            cfg.recordEnabled = (Boolean) config.get("recordEnabled");
        if (config.containsKey("excludeEnabled"))
            cfg.excludeEnabled = (Boolean) config.get("excludeEnabled");
        if (config.containsKey("failureThreshold"))
            cfg.failureThreshold = ((Number) config.get("failureThreshold")).intValue();
        if (config.containsKey("cooldownMinutes"))
            cfg.cooldownMinutes = ((Number) config.get("cooldownMinutes")).intValue();
        return cfg;
    }

    public void applyDefaults() {
        if (recordEnabled == null) recordEnabled = true;
        if (excludeEnabled == null) excludeEnabled = true;
        if (failureThreshold == null || failureThreshold <= 0) failureThreshold = 3;
        if (cooldownMinutes == null || cooldownMinutes <= 0) cooldownMinutes = 30;
    }
}
