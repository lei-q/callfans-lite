package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.event.AiboxSlotReleasedEvent;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 派发窗口到期扫描。
 * <p>
 * {@link TaskExecutorService#submit} 把任务放进板卡队列后会开启一个短窗口，
 * 窗口内 {@link SlotDispatchListener} 不派发（见其中的 {@code isDispatchHeld} 判断），
 * 由本定时任务在窗口到期后发布 {@link AiboxSlotReleasedEvent}，交给派发侧按优先级统一出队。
 * <p>
 * 为什么用定时扫描而不是延迟事件：延迟事件一旦丢失，任务会一直躺在队列里；
 * 定时扫描自带兜底，且 {@link BoardQueueService#takeDueDispatchHolds()} 先删后返回，
 * 保证同一板卡同一窗口只会被一个实例派发。
 *
 * @author everyBody
 */
@Slf4j
@Component
public class DispatchWindowScheduler {

    @Resource
    private BoardQueueService boardQueueService;
    @Resource
    private ApplicationEventPublisher eventPublisher;

    /** 单个窗口最多补发的派发事件数，避免一次大量补发把派发线程池打满 */
    private static final int MAX_EVENTS_PER_WINDOW = 5;

    /**
     * 扫描间隔要明显小于窗口时长，否则任务实际启动延迟会接近两倍窗口。
     */
    @Scheduled(fixedDelayString = "${callfans.task.dispatch-window-scan-millis:200}")
    public void dispatchExpiredWindows() {
        try {
            for (String nodeIp : boardQueueService.takeDueDispatchHolds()) {
                long queueSize = boardQueueService.queueSize(nodeIp);
                if (queueSize <= 0) {
                    // 窗口开着但队列已被其它路径派发完：直接丢弃窗口，不产生空派发
                    continue;
                }
                // 单次释放事件最多消费 MAX_CONSUME_PER_EVENT 条，同批任务更多时要补发事件，
                // 否则第 4 条以后只能等 10 秒兜底扫描或等前面任务跑完释放槽位。
                long events = Math.min(
                        (queueSize + SlotDispatchListener.MAX_CONSUME_PER_EVENT - 1)
                                / SlotDispatchListener.MAX_CONSUME_PER_EVENT,
                        MAX_EVENTS_PER_WINDOW);
                log.info("[dispatch-window] 窗口到期, 触发派发, nodeIp={}, queueSize={}, events={}",
                        nodeIp, queueSize, events);
                for (int i = 0; i < events; i++) {
                    eventPublisher.publishEvent(new AiboxSlotReleasedEvent(this, nodeIp, null, "WINDOW_ELAPSED"));
                }
            }
        } catch (Exception e) {
            log.warn("[dispatch-window] 窗口扫描异常", e);
        }
    }
}
