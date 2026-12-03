package cn.callfans.social.api.config.api.dispatch.model.behavior;

import cn.callfans.social.api.config.api.enums.OperationFrequencyEnum;
import lombok.Data;

import java.util.Map;

@Data
public class OperationFrequencyConfig {
    private OperationFrequencyEnum type;
    private Integer minIntervalSeconds;
    private Double jitterMin;
    private Double jitterMax;

    public static OperationFrequencyConfig fromMap(Map<String, Object> config) {
        OperationFrequencyConfig cfg = new OperationFrequencyConfig();
        if (config == null) return cfg;

        Object typeVal = config.get("type");
        if (typeVal instanceof String) {
            cfg.type = OperationFrequencyEnum.valueOf((String) typeVal);
        }
        if (config.containsKey("minIntervalSeconds")) {
            cfg.minIntervalSeconds = ((Number) config.get("minIntervalSeconds")).intValue();
        }
        if (config.containsKey("jitterMin")) {
            cfg.jitterMin = ((Number) config.get("jitterMin")).doubleValue();
        }
        if (config.containsKey("jitterMax")) {
            cfg.jitterMax = ((Number) config.get("jitterMax")).doubleValue();
        }

        if (cfg.type != null) {
            applyDefaults(cfg);
        }

        return cfg;
    }

    private static void applyDefaults(OperationFrequencyConfig cfg) {
        switch (cfg.type) {
            case HIGH_FREQ:
                cfg.minIntervalSeconds = 5;
                cfg.jitterMin = 0.7;
                cfg.jitterMax = 1.3;
                break;
            case MED_FREQ:
                if (cfg.minIntervalSeconds == null) cfg.minIntervalSeconds = 10;
                if (cfg.jitterMin == null) cfg.jitterMin = 0.7;
                if (cfg.jitterMax == null) cfg.jitterMax = 1.3;
                break;
            case LOW_FREQ:
                cfg.minIntervalSeconds = 180;
                cfg.jitterMin = 0.7;
                cfg.jitterMax = 1.3;
                break;
        }
    }

    public void ensureDefaults() {
        if (type != null) {
            applyDefaults(this);
        }
    }

    public int computeActualInterval(long seed) {
        if (minIntervalSeconds == null) return 1000;
        double jitter = jitterMin != null && jitterMax != null
                ? jitterMin + (jitterMax - jitterMin) * ((seed % 100) / 100.0)
                : 1.0;
        return (int) Math.round(minIntervalSeconds * jitter);
    }
}
