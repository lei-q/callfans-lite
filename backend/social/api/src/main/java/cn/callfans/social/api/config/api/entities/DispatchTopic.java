package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * 话题主表 —— 与 {@link DispatchTopicDevice} 配合使用。
 * <p>
 * 设计：{@code DispatchTopic} 一行 = 一个话题（不含设备）；{@link DispatchTopicDevice} 一行 = 一台绑设备，
 * 支持一个话题绑 N 台设备（霸屏派单场景下的话题多设备）。
 * <p>
 * 表名：{@code social_dispatch_topic}
 *
 * @see DispatchTopicDevice
 */
@Data
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@TableName("social_dispatch_topic")
public class DispatchTopic extends BaseProfile {

    /**
     * 主键 ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 关联事件 ID
     */
    private Long eventId;

    /**
     * 主题 ID（业务侧标识 — 字符串 UUID/前缀 ID）
     */
    private String topicId;

    /**
     * 主题名称
     */
    private String topicName;

    /**
     * 权重
     */
    private Integer weight;

    /**
     * 扩容模式
     */
    private String expansionMode;

    /**
     * 扩容数量
     */
    private Integer expansionCount;

    /**
     * 投放内容（按行分隔）
     */
    private String content;

    /**
     * 预置池内容
     */
    private String presetTopicPoolContent;

    /**
     * 预置池模式
     */
    private String presetTopicPoolMode;

    /**
     * 互动亲密度（每分钟互动次数）
     */
    private Integer interactionIntimacy;

    /**
     * 话题占比（百分比）
     */
    private Integer topicRatio;

    /**
     * 账号标签 ID 列表（逗号分隔字符串，如 "13,12"）。
     * <p>
     * 内容策略执行时若 {@code social_dispatch_topic_device} 中该 topic 无设备，
     * 实时按这些标签解析账号 → 设备。
     */
    private String deviceType;
}
