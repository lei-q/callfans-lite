package cn.callfans.social.api.config.api.dispatch.model.risk;

import lombok.Data;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Data
public class AnomalyTypeConfig {
    private String type;
    private String triggerAction;
    private Boolean enabled;

    public static AnomalyTypeConfig fromMap(Map<String, Object> config) {
        AnomalyTypeConfig cfg = new AnomalyTypeConfig();
        if (config == null) return cfg;
        if (config.containsKey("type")) cfg.type = (String) config.get("type");
        if (config.containsKey("triggerAction")) cfg.triggerAction = (String) config.get("triggerAction");
        if (config.containsKey("enabled")) cfg.enabled = (Boolean) config.get("enabled");
        return cfg;
    }

    @SuppressWarnings("unchecked")
    public static List<AnomalyTypeConfig> fromList(Object listObj) {
        if (!(listObj instanceof List)) return List.of();
        return ((List<Object>) listObj).stream()
                .filter(item -> item instanceof Map)
                .map(item -> fromMap((Map<String, Object>) item))
                .collect(Collectors.toList());
    }
}
