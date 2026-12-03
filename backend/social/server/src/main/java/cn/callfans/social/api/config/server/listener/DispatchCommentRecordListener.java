package cn.callfans.social.api.config.server.listener;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchCommentRecord;
import cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum;
import cn.callfans.social.api.config.server.event.DispatchCommentRecordEvent;
import cn.callfans.social.api.config.server.impl.DispatchCommentRecordServiceImpl;
import com.baomidou.dynamic.datasource.annotation.DS;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 评论脚本派单记录落库监听器。
 * <p>
 * 由 {@code RpaExecutionService#executeOne} 在评论派单 send 成功路径发布
 * {@link DispatchCommentRecordEvent}，本监听器异步消费后追加写入
 * {@code social_dispatch_comment_record}。
 * <p>
 * 异步执行（{@link Async#value} = {@code listenEventThreadPool}），
 * 与 {@code AccountCollectionSwitchListener} 同形态；落入"事件监听线程池"
 * （core=50, max=200, queue=4000）不影响主链路 send 延迟。
 * <p>
 * ★ 容错语义：try/catch 不抛出，避免污染上游派单 send 链路；
 * 落库失败仅 warn（与 {@code DispatchJobTaskWriter.appendLogSafely} 同语义）。
 *
 * @author lay
 */
@Slf4j
@Component
@DS(DB.CS)
public class DispatchCommentRecordListener {

    @Resource
    private DispatchCommentRecordServiceImpl dispatchCommentRecordService;

    /**
     * 异步消费评论派单事件，落库。
     * <p>
     * ★ 使用 {@code @Async("listenEventThreadPool")}（注意正确拼写）：
     * 第三方 jar {@code com.gy.event.DelayEventConfiguration} 注册过一个历史错别字
     * bean {@code listenEventTheadPool}（少一个 r），需避开。
     */
    @Async("listenEventThreadPool")
    @EventListener
    public void onCommentRecord(DispatchCommentRecordEvent event) {
        if (event == null || event.getProjectId() == null) {
            log.warn("DispatchCommentRecordEvent 字段缺失, 跳过落库: {}", event);
            return;
        }
        try {
            DispatchCommentRecord record = new DispatchCommentRecord();
            record.setProjectId(event.getProjectId());
            record.setEventId(event.getEventId());
            record.setJobTaskId(event.getJobTaskId());
            record.setTopicId(event.getTopicId());
            record.setTopicName(event.getTopicName());
            record.setDeviceId(event.getDeviceId());
            record.setDeviceIp(event.getDeviceIp());
            record.setAccountId(event.getAccountId());
            record.setAccountName(event.getAccountName());
            record.setCommentContent(event.getCommentContent());
            record.setTriggerTime(event.getTriggerTime() != null
                    ? event.getTriggerTime() : LocalDateTime.now());
            record.setStatus(event.getStatus() != null ? event.getStatus() : CommentRecordStatusEnum.SENT);
            dispatchCommentRecordService.save(record);
            log.debug("评论派单记录落库成功, projectId={}, deviceId={}, accountId={}, topicName={}",
                    event.getProjectId(), event.getDeviceId(),
                    event.getAccountId(), event.getTopicName());
        } catch (Exception ex) {
            // 不抛出，避免污染主链路 send 状态机
            log.warn("评论派单记录落库失败, projectId={}, deviceId={}",
                    event.getProjectId(), event.getDeviceId(), ex);
        }
    }
}