package cn.callfans.social.api.config.api.dispatch.model.behavior;

import lombok.Data;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Data
public class DeviceSelectionConfig {
    private String deviceSource;
    private String extractMode;
    private String returnPoolStrategy;
    private List<Long> deviceIds;

    @SuppressWarnings("unchecked")
    public static DeviceSelectionConfig fromMap(Map<String, Object> config) {
        DeviceSelectionConfig cfg = new DeviceSelectionConfig();
        if (config == null) return cfg;

        if (config.containsKey("deviceSource")) {
            cfg.deviceSource = (String) config.get("deviceSource");
        }
        if (config.containsKey("extractMode")) {
            cfg.extractMode = (String) config.get("extractMode");
        }
        if (config.containsKey("returnPoolStrategy")) {
            cfg.returnPoolStrategy = (String) config.get("returnPoolStrategy");
        }
        if (config.containsKey("deviceIds")) {
            Object ids = config.get("deviceIds");
            if (ids instanceof List) {
                cfg.deviceIds = ((List<?>) ids).stream()
                        .map(v -> v instanceof Number ? ((Number) v).longValue() : Long.valueOf(v.toString()))
                        .collect(Collectors.toList());
            }
        }
        return cfg;
    }

    public void applyDefaults() {
        if (deviceSource == null) deviceSource = "POOL_AVAILABLE";
        if (extractMode == null) extractMode = "RANDOM";
        if (returnPoolStrategy == null) returnPoolStrategy = "IMMEDIATE_RETURN";
    }
}
