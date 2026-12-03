package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 任务维度 点赞数 + 评论数 互动指标。
 * <p>
 * 一个 {@link DispatchJobTask#id} 对应一行；多次 SUCCESS 通过 UPSERT 累加。
 * 写入入口：{@code DispatchJobTaskInteractionService.accumulateOnSuccess}（{@code SyncTaskStatusListen.checkStatus}
 * 任务 SUCCESS 时调用）。
 *
 * @author lay
 * @date 2026-08-18
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_dispatch_job_task_interaction")
public class DispatchJobTaskInteraction extends BaseProfile {

    /**
     * 记录ID（自增主键）
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 关联的 DispatchJobTask.id（1:1 唯一）
     */
    private Long jobTaskId;

    /**
     * 项目ID（冗余，便于按项目统计）
     */
    private Long projectId;

    /**
     * 事件ID（离场/水位/线索任务为 null）
     */
    private Long eventId;

    /**
     * 设备ID（冗余）
     */
    private Long deviceId;

    /**
     * 累计点赞数（所有 SUCCESS 回调的 like_count 之和）
     */
    private Long likeTotal;

    /**
     * 累计评论成功次数（program_category=PL 的 SUCCESS +1）
     */
    private Long commentCount;
}