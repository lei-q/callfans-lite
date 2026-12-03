package cn.callfans.social.api.config.api.dispatch.model.behavior;

import lombok.Data;

import java.util.Map;

@Data
public class DynamicResponseConfig {
    private String monitorMetric;
    private Integer maxDevices;
    private Integer adjustmentIntervalSeconds;

    public static DynamicResponseConfig fromMap(Map<String, Object> config) {
        DynamicResponseConfig cfg = new DynamicResponseConfig();
        if (config == null) return cfg;

        if (config.containsKey("monitorMetric")) {
            cfg.monitorMetric = (String) config.get("monitorMetric");
        }
        if (config.containsKey("maxDevices")) {
            cfg.maxDevices = ((Number) config.get("maxDevices")).intValue();
        }
        if (config.containsKey("adjustmentIntervalSeconds")) {
            cfg.adjustmentIntervalSeconds = ((Number) config.get("adjustmentIntervalSeconds")).intValue();
        }
        return cfg;
    }
}
