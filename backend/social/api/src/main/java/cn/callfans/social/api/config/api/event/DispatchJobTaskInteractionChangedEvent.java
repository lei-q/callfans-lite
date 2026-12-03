package cn.callfans.social.api.config.api.event;

import lombok.Getter;

/**
 * JobTask 互动指标（点赞数 / 评论数）落库变更事件。
 * <p>
 * 由 {@code DispatchJobTaskInteractionServiceImpl.accumulateOnSuccess} 在
 * {@code social_dispatch_job_task_interaction} INSERT / UPDATE 成功后发布，
 * 通知 {@code JobTaskWebSocketHandler} 刷新项目级任务面板（{@code likeNum} 字段）。
 * <p>
 * 仅用于触发 per-project 的 WS 广播，不传递 eventId（事件级广播由
 * {@link DispatchEventChangedEvent} 负责，两者解耦）。
 *
 * @author lay
 * @date 2026-08-20
 */
@Getter
public class DispatchJobTaskInteractionChangedEvent {

    private final String projectId;

    public DispatchJobTaskInteractionChangedEvent(String projectId) {
        this.projectId = projectId;
    }
}