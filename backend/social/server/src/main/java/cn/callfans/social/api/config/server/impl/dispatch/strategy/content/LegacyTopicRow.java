package cn.callfans.social.api.config.server.impl.dispatch.strategy.content;

import cn.callfans.social.api.config.api.entities.DispatchTopic;
import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;

/**
 * 内部 record：把 {@link DispatchTopic} 和它的一台 {@link DispatchTopicDevice}
 * 组合成"一行视图"，一对一话题 × 一台设备（话题绑 N 台 → 笛卡尔展开为 N 条）。
 * <p>
 * 一个 {@link DispatchTopic} 绑 N 台设备 → 产生 N 条 {@code LegacyTopicRow}，
 * 后续 {@code assignDevicesToTopics} / {@code pickContent} 仍按"一行 = 一台派单"处理。
 */
record LegacyTopicRow(
        DispatchTopic topic,
        DispatchTopicDevice topicDevice
) {
    public String getDeviceId() {
        return topicDevice != null ? topicDevice.getDeviceId() : null;
    }

    public String getDeviceIp() {
        return topicDevice != null ? topicDevice.getDeviceIp() : null;
    }

    public String getTopicId() {
        return topic.getTopicId();
    }

    public String getTopicName() {
        return topic.getTopicName();
    }

    public String getContent() {
        return topic.getContent();
    }

    public String getPresetTopicPoolContent() {
        return topic.getPresetTopicPoolContent();
    }

    public Integer getExpansionCount() {
        return topic.getExpansionCount();
    }

    public String getExpansionMode() {
        return topic.getExpansionMode();
    }

    public Integer getInteractionIntimacy() {
        return topic.getInteractionIntimacy();
    }

    public Integer getTopicRatio() {
        return topic.getTopicRatio();
    }

    public Integer getWeight() {
        return topic.getWeight();
    }

    /** 暴露给内部 lambda 取主键（强绑判断用） */
    public Long getTopicPkId() {
        return topic != null ? topic.getId() : null;
    }
}
