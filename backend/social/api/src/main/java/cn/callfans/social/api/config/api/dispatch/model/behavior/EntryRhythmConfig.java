package cn.callfans.social.api.config.api.dispatch.model.behavior;

import cn.callfans.social.api.config.api.enums.EntryRhythmEnum;
import lombok.Data;

import java.util.Map;

@Data
public class EntryRhythmConfig {
    private EntryRhythmEnum type;
    private Integer totalDevices;
    private Integer totalDurationSeconds;
    private Double steepness;
    private Double midpoint;
    private Integer waveCount;
    private Integer waveIntervalSeconds;
    private Integer waveAmplitudeIncrement;

    public static EntryRhythmConfig fromMap(Map<String, Object> config) {
        EntryRhythmConfig cfg = new EntryRhythmConfig();
        if (config == null) return cfg;

        Object typeVal = config.get("type");
        if (typeVal instanceof String) {
            cfg.type = EntryRhythmEnum.valueOf((String) typeVal);
        }
        if (config.containsKey("totalDevices")) {
            cfg.totalDevices = ((Number) config.get("totalDevices")).intValue();
        }
        if (config.containsKey("totalDurationSeconds")) {
            cfg.totalDurationSeconds = ((Number) config.get("totalDurationSeconds")).intValue();
        }
        if (config.containsKey("steepness")) {
            cfg.steepness = ((Number) config.get("steepness")).doubleValue();
        }
        if (config.containsKey("midpoint")) {
            cfg.midpoint = ((Number) config.get("midpoint")).doubleValue();
        }
        if (config.containsKey("waveCount")) {
            cfg.waveCount = ((Number) config.get("waveCount")).intValue();
        }
        if (config.containsKey("waveIntervalSeconds")) {
            cfg.waveIntervalSeconds = ((Number) config.get("waveIntervalSeconds")).intValue();
        }
        if (config.containsKey("waveAmplitudeIncrement")) {
            cfg.waveAmplitudeIncrement = ((Number) config.get("waveAmplitudeIncrement")).intValue();
        }
        return cfg;
    }
}
