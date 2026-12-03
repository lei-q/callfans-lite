package cn.callfans.social.api.config.api.dispatch.model.content;

import lombok.Data;
import lombok.Builder;
import lombok.NoArgsConstructor;
import lombok.AllArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ContentPlan {
    private ContentConfig config;
    @Builder.Default
    private List<String> warnings = new ArrayList<>();

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TopicPlan {
        private String name;
        private int weight;
        private int poolSize;
        private String editMode;
        private double estimatedRepeatRate;
        private String repeatWarning;
    }

    @Builder.Default
    private List<TopicPlan> topicPlans = new ArrayList<>();

    public void build() {
        if (config == null || config.getTopics() == null) {
            warnings.add("内容策略配置为空");
            return;
        }

        for (TopicPoolConfig topic : config.getTopics()) {
            int size = topic.getContentPool() != null ? topic.getContentPool().size() : 0;
            double repeatRate = size > 0 ? Math.max(0, 1.0 - 1.0 / size) : 1.0;

            String repeatWarning = null;
            if (size <= 2) {
                repeatWarning = "当前话术量预计重复率 " + Math.round(repeatRate * 100) + "%，建议补充";
                warnings.add("话题 [" + topic.getName() + "] " + repeatWarning);
            }

            topicPlans.add(TopicPlan.builder()
                    .name(topic.getName())
                    .weight(topic.getWeight() != null ? topic.getWeight() : 0)
                    .poolSize(size)
                    .editMode(topic.getEditMode() != null ? topic.getEditMode() : "MANUAL")
                    .estimatedRepeatRate(repeatRate)
                    .repeatWarning(repeatWarning)
                    .build());
        }
    }
}
