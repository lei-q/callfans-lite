package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 评论脚本派单记录（追加写）。
 * <p>
 * 评论派单（{@code programCategory=PL}）时由 {@code RpaExecutionService#executeOne}
 * 在 send 成功路径上异步发布 {@code DispatchCommentRecordEvent}，
 * {@code DispatchCommentRecordListener} 消费事件后追加一行。
 * <p>
 * 用途：「项目简报」导出的"矩阵评论明细" sheet 读取本表，
 * 避免运营只看到 RPA 在跑但拿不到评论内容/话题上下文。
 *
 * @author lay
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_dispatch_comment_record")
public class DispatchCommentRecord extends BaseProfile {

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
     * 事件ID（离场/线索脚本为 null）
     */
    private Long eventId;

    /**
     * 关联的 DispatchJobTask.id（触发本次 SEND/SENT 记录的调度任务）。
     * <p>
     * 用于 {@code SyncTaskStatusListen.updateLatestCommentRecord} 按 jobTaskId
     * 精确匹配评论记录，避免多任务并发回调时按 (projectId, deviceId, eventId)
     * 误匹配到其他任务留下的 SEND/SENT 记录。
     * <p>
     * 历史记录（任务回写前已落库）留 NULL —— updateLatestCommentRecord 仍会
     * 用 (projectId, deviceId, eventId) 兜底匹配。
     */
    private Long jobTaskId;

    /**
     * 话题主表ID（social_dispatch_topic.id）
     */
    private Long topicId;

    /**
     * 话题名冗余（避免 JOIN）
     */
    private String topicName;

    /**
     * 设备ID
     */
    private Long deviceId;

    /**
     * 设备IP
     */
    private String deviceIp;

    /**
     * 账号ID（social_account.id）
     */
    private Long accountId;

    /**
     * 账号名冗余（appAccount 或 nickName）
     */
    private String accountName;

    /**
     * 评论内容（来自 dispatchContent / dispatch_content 两个兼容 key）
     */
    private String commentContent;

    /**
     * 派单触发时间
     */
    private LocalDateTime triggerTime;

    /**
     * 状态：SEND / SENT / SUCCESS / FAIL / CANCEL
     * <p>
     * MyBatis Plus 通过 {@link CommentRecordStatusEnum#getValue()}（返回 {@code name()}）写入数据库，
     * 历史 String 列值完全兼容，无需数据迁移。
     */
    private CommentRecordStatusEnum status;
}