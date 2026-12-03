package cn.callfans.ingest.server.service;

import cn.callfans.ingest.server.event.NotifyEventsAcceptedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 上送成功后的统计旁路入口。
 *
 * <p>只做一件事：把「已落库事件」交接给异步的 {@link AlertStatWriter}，
 * 事务提交后执行（扫描待写日志式补偿见设计文档 §8.1）。
 * fallbackExecution = true 保证无事务上下文时也能触发。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AlertStatListener {

    private final AlertStatWriter alertStatWriter;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onEventsAccepted(NotifyEventsAcceptedEvent event) {
        if (event == null || event.getEvents() == null || event.getEvents().isEmpty()) {
            return;
        }
        try {
            alertStatWriter.applyDelta(event.getDeviceId(), event.getSourceIp(), event.getEvents());
        } catch (Exception e) {
            log.warn("[AlertStatListener] device={} 统计任务投递失败: {}",
                    event.getDeviceId(), e.getMessage());
        }
    }
}
