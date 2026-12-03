package cn.callfans.social.api.config.api.dispatch.model.content;

import cn.callfans.social.api.config.api.enums.TagEnum;
import cn.callfans.social.api.config.api.enums.TopicPoolTypeEnum;
import lombok.Data;
import java.util.List;
import java.util.Map;
import java.util.ArrayList;
import java.util.stream.Collectors;

@Data
public class ContentConfig {
    private List<TopicPoolConfig> topics;
    private String weightMode;
    private String interactionMode;
    private Integer interactionIntimacy;
    private Map<String, Object> topicControl;
    private String matchTag;
    private String topicDeviceType;
    private String topicDeviceAssign;
    private String topicPoolType;
    private List<String> topicPool;

    @SuppressWarnings("unchecked")
    public static ContentConfig fromMap(Map<String, Object> config) {
        if (config == null) return new ContentConfig();

        ContentConfig cfg = new ContentConfig();

        if (config.containsKey("topics") && config.get("topics") instanceof List) {
            cfg.topics = TopicPoolConfig.fromList(config.get("topics"));
        }
        if (config.containsKey("weightMode")) {
            cfg.weightMode = (String) config.get("weightMode");
        }
        if (config.containsKey("interactionMode")) {
            cfg.interactionMode = (String) config.get("interactionMode");
        }
        if (config.containsKey("interactionIntimacy")) {
            cfg.interactionIntimacy = toInteger(config.get("interactionIntimacy"));
        }
        if (config.containsKey("topicControl") && config.get("topicControl") instanceof Map) {
            cfg.topicControl = (Map<String, Object>) config.get("topicControl");
        }
        if (config.containsKey("matchTag")) {
            cfg.matchTag = (String) config.get("matchTag");
        }
        if (config.containsKey("topicDeviceType")) {
            cfg.topicDeviceType = (String) config.get("topicDeviceType");
        }
        if (config.containsKey("topicDeviceAssign")) {
            cfg.topicDeviceAssign = (String) config.get("topicDeviceAssign");
        }
        if (config.containsKey("topicPoolType")) {
            cfg.topicPoolType = (String) config.get("topicPoolType");
        }
        if (config.containsKey("topicPool") && config.get("topicPool") instanceof List) {
            cfg.topicPool = ((List<Object>) config.get("topicPool")).stream()
                    .map(Object::toString)
                    .collect(Collectors.toList());
        }

        applyFlatOverrides(cfg, config);

        return cfg;
    }

    private static Integer toInteger(Object val) {
        return val instanceof Number ? ((Number) val).intValue() : null;
    }

    private static void applyFlatOverrides(ContentConfig cfg, Map<String, Object> config) {
        if (config == null) return;

        if (cfg.weightMode == null && config.containsKey("weightMode")) {
            cfg.weightMode = (String) config.get("weightMode");
        }

        if (cfg.topics == null || cfg.topics.isEmpty()) {
            if (config.containsKey("contentPool") && config.get("contentPool") instanceof List) {
                List<String> pool = ((List<Object>) config.get("contentPool")).stream()
                        .map(Object::toString)
                        .collect(Collectors.toList());

                TopicPoolConfig topic = new TopicPoolConfig();
                topic.setName("default");
                topic.setWeight(100);
                topic.setContentPool(pool);
                topic.setEditMode("MANUAL");
                cfg.topics = new ArrayList<>();
                cfg.topics.add(topic);
            }
        }
    }

    public void applyDefaults() {
        if (weightMode == null) weightMode = "AVERAGE";
        if (topics == null) topics = new ArrayList<>();
        for (TopicPoolConfig topic : topics) {
            topic.applyDefaults();
        }
        normalizeWeights();
    }

    public void normalizeWeights() {
        if (topics == null || topics.isEmpty()) return;

        int total = topics.stream().filter(t -> t.getWeight() != null).mapToInt(TopicPoolConfig::getWeight).sum();
        if (total == 0) {
            int equal = 100 / topics.size();
            int remainder = 100 % topics.size();
            for (int i = 0; i < topics.size(); i++) {
                topics.get(i).setWeight(equal + (i < remainder ? 1 : 0));
            }
        } else if (total != 100) {
            double factor = 100.0 / total;
            int assigned = 0;
            for (int i = 0; i < topics.size(); i++) {
                TopicPoolConfig t = topics.get(i);
                if (t.getWeight() == null) continue;
                if (i == topics.size() - 1) {
                    t.setWeight(100 - assigned);
                } else {
                    int adjusted = (int) Math.round(t.getWeight() * factor);
                    t.setWeight(adjusted);
                    assigned += adjusted;
                }
            }
        }
    }
}
