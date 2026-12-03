package cn.callfans.social.api.config.server.event;

import cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 评论脚本派单落库事件。
 * <p>
 * 由 {@code RpaExecutionService#executeOne} 在评论（{@code programCategory=PL}）
 * send 成功路径上发布；{@code DispatchCommentRecordListener} 异步消费后追加写入
 * {@code social_dispatch_comment_record}。
 * <p>
 * 异步发布的好处：
 * <ul>
 *     <li>不阻塞 RPA 任务消息发送主链路（派单低延迟优先）</li>
 *     <li>评论上下文查询（账号/话题）有失败的容错空间</li>
 *     <li>失败时打 warn 日志，不污染外层 send 状态机</li>
 * </ul>
 *
 * @author lay
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DispatchCommentRecordEvent {

    /** 项目 ID */
    private Long projectId;

    /** 事件 ID（离场/线索脚本为 null） */
    private Long eventId;

    /**
     * 关联的 DispatchJobTask.id（触发本次 SEND/SENT 记录的调度任务）。
     * <p>
     * 仅在 jobTask save 之后才能拿到，所以本事件只能由 {@code RpaExecutionService}
     * 在 createAndDispatchTaskContent / executeOne 之后发布。
     * 老的"提前发"路径（ContentScheduleService 在 fire 时发 SEND）已删除。
     */
    private Long jobTaskId;

    /** 脚本 ID（social_dynamic_form.id） */
    private Long dynamicFormId;

    /** 脚本名称 */
    private String dynamicFormName;

    /** 设备 ID（social_device_pool.device_id → Long） */
    private Long deviceId;

    /** 设备 IP（dispatchDevicePool.deviceIp） */
    private String deviceIp;

    /** 账号 ID（social_account.id） */
    private Long accountId;

    /** 账号名（appAccount 或 nickName） */
    private String accountName;

    /** 话题 ID（social_dispatch_topic.id；当前未在 rpaVars 暴露，保留为 null） */
    private Long topicId;

    /** 话题名（取自 rpaVars.topicContents[0].name） */
    private String topicName;

    /** 评论内容（兼容 dispatchContent / dispatch_content 两个 key） */
    private String commentContent;

    /** 派单触发时间 */
    private LocalDateTime triggerTime;

    /** 状态：SEND / SENT / SUCCESS / FAIL / CANCEL */
    private CommentRecordStatusEnum status;
}