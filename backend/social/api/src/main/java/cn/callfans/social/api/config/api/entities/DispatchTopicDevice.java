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
 * 话题设备关联表 —— 一个话题绑定一台设备。
 * <p>
 * 替代 {@code social_dispatch_topic_pool.device_id} 字段：
 * <ul>
 *     <li>老模型：一行 topic_pool = 话题 + 1 台设备（绑死）</li>
 *     <li>新模型：话题 {@link DispatchTopic} 与设备 {@link DispatchTopicDevice} 解耦，
 *         一个话题可绑定 N 台设备</li>
 * </ul>
 * <p>
 * 表名：{@code social_dispatch_topic_device}
 *
 * @see DispatchTopic
 */
@Data
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@TableName("social_dispatch_topic_device")
public class DispatchTopicDevice extends BaseProfile {

    /**
     * 主键 ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 关联话题主键 (social_dispatch_topic.id)
     */
    private Long topicPkId;

    /**
     * 关联主题业务 ID（冗余存储便于查询）
     */
    private String topicId;

    /**
     * 关联事件 ID（冗余存储便于清理）
     */
    private Long eventId;

    /**
     * 设备 ID
     */
    private String deviceId;

    /**
     * 设备 IP
     */
    private String deviceIp;

    /**
     * 账号名称
     */
    private String accountName;

    /**
     * 账号标签 ID
     */
    private Long tagId;
}
