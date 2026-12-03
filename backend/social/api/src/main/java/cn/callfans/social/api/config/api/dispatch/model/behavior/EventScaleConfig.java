package cn.callfans.social.api.config.api.dispatch.model.behavior;

import lombok.Data;
import java.util.Map;

@Data
public class EventScaleConfig {
    private Integer totalDevices;
    private String deviceScope;
    private String insufficientScaleAction;

    public static EventScaleConfig fromMap(Map<String, Object> config) {
        EventScaleConfig cfg = new EventScaleConfig();
        if (config == null) return cfg;

        if (config.containsKey("totalDevices")) {
            cfg.totalDevices = ((Number) config.get("totalDevices")).intValue();
        }
        if (config.containsKey("deviceScope")) {
            cfg.deviceScope = (String) config.get("deviceScope");
        }
        if (config.containsKey("insufficientScaleAction")) {
            cfg.insufficientScaleAction = (String) config.get("insufficientScaleAction");
        }
        return cfg;
    }

    public void applyDefaults() {
        if (totalDevices == null || totalDevices <= 0) totalDevices = 30;
        if (insufficientScaleAction == null) insufficientScaleAction = "DEGRADE";
    }
}
