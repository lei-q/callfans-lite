package cn.callfans.social.api.config.api.dispatch.model.content;

import lombok.Data;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.stream.Collectors;

@Data
public class TopicPoolConfig {
    private String name;
    private Integer weight;
    private List<String> contentPool;
    private String editMode;
    private String presetTopicPoolContent;
    private String expansionMode;

    @SuppressWarnings("unchecked")
    public static TopicPoolConfig fromMap(Map<String, Object> config) {
        TopicPoolConfig cfg = new TopicPoolConfig();
        if (config == null) return cfg;
        if (config.containsKey("name")) cfg.name = (String) config.get("name");
        if (config.containsKey("weight")) cfg.weight = ((Number) config.get("weight")).intValue();
        else if (config.containsKey("percentage")) cfg.weight = ((Number) config.get("percentage")).intValue();
        if (config.containsKey("editMode")) cfg.editMode = (String) config.get("editMode");
        else if (config.containsKey("presetTopicPoolMode")) cfg.editMode = (String) config.get("presetTopicPoolMode");
        if (config.containsKey("presetTopicPoolContent")) cfg.presetTopicPoolContent = (String) config.get("presetTopicPoolContent");
        if (config.containsKey("contentPool") && config.get("contentPool") instanceof List) {
            cfg.contentPool = ((List<Object>) config.get("contentPool")).stream()
                    .map(Object::toString)
                    .collect(Collectors.toList());
        }
        cfg.expansionMode = resolveExpansionMode(config);
        return cfg;
    }

    private static String resolveExpansionMode(Map<String, Object> config) {
        if (config == null || !config.containsKey("expansionMode")) return null;
        String raw = String.valueOf(config.get("expansionMode"));
        if (raw == null) return null;
        return switch (raw.toUpperCase()) {
            case "MAXLOOP", "MAX_CYCLE" -> "MAX_CYCLE";
            case "CONTINUOUSRANDOM", "CONTINUOUS_RANDOM", "RANDOM" -> "CONTINUOUS_RANDOM";
            default -> raw;
        };
    }

    @SuppressWarnings("unchecked")
    public static List<TopicPoolConfig> fromList(Object listObj) {
        if (!(listObj instanceof List)) return new ArrayList<>();
        return ((List<Object>) listObj).stream()
                .filter(item -> item instanceof Map)
                .map(item -> fromMap((Map<String, Object>) item))
                .collect(Collectors.toList());
    }

    public void applyDefaults() {
        if (editMode == null) editMode = "MANUAL";
        if (contentPool == null) contentPool = new ArrayList<>();
        if (presetTopicPoolContent != null && !presetTopicPoolContent.isEmpty()) {
            if (!contentPool.contains(presetTopicPoolContent)) {
                contentPool.add(presetTopicPoolContent);
            }
        }
    }
}
