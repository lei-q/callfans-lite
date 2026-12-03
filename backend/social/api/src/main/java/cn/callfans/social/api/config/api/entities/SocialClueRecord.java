package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 线索转化持久化记录。
 * <p>
 * 数据源：Redis 两个 per-channel key
 * <ul>
 *     <li>{@code dispatch:clue:convert:online_user:{projectId}} —— List，元素 JSON 含
 *     {@code channel=online_user, unique_id, display_name, timestamp}</li>
 *     <li>{@code dispatch:clue:convert:live_comment:{projectId}} —— Set，元素 JSON 含
 *     {@code channel=live_comment, unique_id, display_name, comment, timestamp}</li>
 * </ul>
 * <p>
 * 写入策略：{@code CluePersistenceService#snapshotAll} 每 60s 把 Redis 当前全部元素
 * upsert 到本表（按 (project_id, channel, unique_id, timestamp_ms) 复合唯一键去重）。
 * <p>
 * 读取策略：{@code CluePersistenceService#loadOnlineUserClues / loadLiveCommentClues}
 * 读穿透 —— 先查 Redis，miss 时按 (project_id, channel) 拉本表，再回写 Redis。
 * <p>
 * 项目结束清理：{@code DispatchCoreServiceImpl} 删 Redis key 时同步删除本表行。
 *
 * @author lay
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@TableName("social_clue_record")
public class SocialClueRecord extends BaseProfile {

    /**
     * 记录ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 项目ID
     */
    private Long projectId;

    /**
     * 线索渠道：online_user=观众查询；live_comment=互动评论
     */
    private String channel;

    /**
     * 观众/评论用户唯一标识（Redis JSON: unique_id）
     */
    private String uniqueId;

    /**
     * 用户名（Redis JSON: display_name，无则回退 unique_id）
     */
    private String displayName;

    /**
     * 评论内容（仅 live_comment 渠道，online_user 为空）
     */
    private String comment;

    /**
     * 事件时间戳（ms；空则用 create_time 兜底）
     */
    private Long timestampMs;
}
