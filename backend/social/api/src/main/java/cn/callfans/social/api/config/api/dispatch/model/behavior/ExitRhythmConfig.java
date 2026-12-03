package cn.callfans.social.api.config.api.dispatch.model.behavior;

import cn.callfans.social.api.config.api.enums.ExitRhythmEnum;
import lombok.Data;

import java.util.Map;

@Data
public class ExitRhythmConfig {
    private ExitRhythmEnum type;
    private Integer minDelaySeconds;
    private Integer maxDelaySeconds;
    private Integer releaseIntervalSeconds;
    private Integer releaseCount;

    public static ExitRhythmConfig fromMap(Map<String, Object> config) {
        ExitRhythmConfig cfg = new ExitRhythmConfig();
        if (config == null) return cfg;

        Object typeVal = config.get("type");
        if (typeVal instanceof String) {
            cfg.type = ExitRhythmEnum.valueOf((String) typeVal);
        }
        if (config.containsKey("minDelaySeconds")) {
            cfg.minDelaySeconds = ((Number) config.get("minDelaySeconds")).intValue();
        }
        if (config.containsKey("maxDelaySeconds")) {
            cfg.maxDelaySeconds = ((Number) config.get("maxDelaySeconds")).intValue();
        }
        if (config.containsKey("releaseIntervalSeconds")) {
            cfg.releaseIntervalSeconds = ((Number) config.get("releaseIntervalSeconds")).intValue();
        }
        if (config.containsKey("releaseCount")) {
            cfg.releaseCount = ((Number) config.get("releaseCount")).intValue();
        }
        return cfg;
    }
}
