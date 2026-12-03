package cn.callfans.social.api.config.api.dispatch.model.behavior;

import cn.callfans.social.api.config.api.enums.EntryRhythmEnum;
import cn.callfans.social.api.config.api.enums.ExitRhythmEnum;
import cn.callfans.social.api.config.api.enums.OperationFrequencyEnum;
import lombok.Data;

import java.util.Map;

@Data
public class BehaviorConfig {
    private String eventMode;
    private EntryRhythmConfig entryRhythm;
    private ExitRhythmConfig exitRhythm;
    private OperationFrequencyConfig operationFrequency;
    private String entryMode;
    private String simulationBehavior;
    private String customOperationFrequency;
    private String executeCycle;
    private String customCycle;
    private String expansionMode;
    private String exitTrigger;
    private String exitMode;
    private DynamicResponseConfig dynamicResponse;
    private DeviceSelectionConfig deviceSelection;
    private EventScaleConfig eventScale;

    @SuppressWarnings("unchecked")
    public static BehaviorConfig fromMap(Map<String, Object> config) {
        if (config == null) return new BehaviorConfig();

        BehaviorConfig cfg = new BehaviorConfig();
        cfg.eventMode = (String) config.get("eventMode");
        cfg.entryMode = (String) config.get("entryMode");
        cfg.simulationBehavior = (String) config.get("simulationBehavior");
        cfg.exitTrigger = (String) config.get("exitTrigger");
        cfg.exitMode = (String) config.get("exitMode");
        cfg.customOperationFrequency = (String) config.get("customOperationFrequency");
        cfg.executeCycle = (String) config.get("executeCycle");
        cfg.customCycle = (String) config.get("customCycle");
        cfg.expansionMode = (String) config.get("expansionMode");

        if (config.containsKey("entryRhythm") && config.get("entryRhythm") instanceof Map) {
            cfg.entryRhythm = EntryRhythmConfig.fromMap((Map<String, Object>) config.get("entryRhythm"));
        } else if (config.get("entryRhythm") instanceof String) {
            EntryRhythmConfig erc = new EntryRhythmConfig();
            erc.setType(EntryRhythmEnum.valueOf((String) config.get("entryRhythm")));
            cfg.entryRhythm = erc;
        }
        if (config.containsKey("exitRhythm") && config.get("exitRhythm") instanceof Map) {
            cfg.exitRhythm = ExitRhythmConfig.fromMap((Map<String, Object>) config.get("exitRhythm"));
        } else if (config.get("exitRhythm") instanceof String) {
            ExitRhythmConfig erc = new ExitRhythmConfig();
            erc.setType(ExitRhythmEnum.valueOf((String) config.get("exitRhythm")));
            cfg.exitRhythm = erc;
        }
        if (config.containsKey("operationFrequency") && config.get("operationFrequency") instanceof Map) {
            cfg.operationFrequency = OperationFrequencyConfig.fromMap((Map<String, Object>) config.get("operationFrequency"));
        } else if (config.get("operationFrequency") instanceof String) {
            OperationFrequencyConfig ofc = new OperationFrequencyConfig();
            String opFreqStr = (String) config.get("operationFrequency");
            ofc.setType(OperationFrequencyEnum.valueOf(opFreqStr));
            if (opFreqStr.equals(OperationFrequencyEnum.CUSTOM.name())) {
                String rangeStr = cfg.customOperationFrequency;
                if (rangeStr != null && rangeStr.contains("-")) {
                    String[] parts = rangeStr.split("-");
                    int min = Integer.parseInt(parts[0].trim());
                    int max = Integer.parseInt(parts[1].trim());
                    ofc.setMinIntervalSeconds(min);
                    ofc.setJitterMin(1.0);
                    ofc.setJitterMax((double) max / min);
                }
            }
            ofc.ensureDefaults();
            cfg.operationFrequency = ofc;
        }
        if (config.containsKey("dynamicResponse") && config.get("dynamicResponse") instanceof Map) {
            cfg.dynamicResponse = DynamicResponseConfig.fromMap((Map<String, Object>) config.get("dynamicResponse"));
        }
        if (config.containsKey("deviceSelection") && config.get("deviceSelection") instanceof Map) {
            cfg.deviceSelection = DeviceSelectionConfig.fromMap((Map<String, Object>) config.get("deviceSelection"));
        } else if (config.get("extractMode") instanceof String) {
            DeviceSelectionConfig dsc = new DeviceSelectionConfig();
            dsc.setExtractMode((String) config.get("extractMode"));
            cfg.deviceSelection = dsc;
        }
        if (config.containsKey("eventScale") && config.get("eventScale") instanceof Map) {
            cfg.eventScale = EventScaleConfig.fromMap((Map<String, Object>) config.get("eventScale"));
        }

        return cfg;
    }
}
