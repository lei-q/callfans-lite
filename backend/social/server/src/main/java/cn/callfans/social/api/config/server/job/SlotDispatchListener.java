package cn.callfans.social.api.config.server.job;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.task.SystemTaskMessageDTO;
import cn.callfans.social.api.config.api.event.AiboxSlotReleasedEvent;
import cn.callfans.social.api.config.server.job.SlotAdmissionService.AdmissionResult;
import jakarta.annotation.Resource;
import cn.callfans.social.api.config.server.impl.dispatch.DispatchConstants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

/**
 * 板卡槽位释放事件监听器。
 * <p>
 * 监听 {@link AiboxSlotReleasedEvent}，在板卡有空闲槽位时按 FIFO 顺序唤醒排队任务。
 * <p>
 * 每次释放事件最多消费 N 个排队任务（防止长时间占用回调线程），
 * 消费过程中若准入失败（槽位又被占满）则停止消费，剩余任务等下一次释放事件；
 * 若某个任务执行失败则移到队尾继续消费下一个，避免单台设备的故障阻塞整条队列。
 *
 * @author everyBody
 */
@Slf4j
@Component
public class SlotDispatchListener {

    /**
     * 单次释放事件最多消费的排队任务数。
     * <p>派发窗口到期时（{@link DispatchWindowScheduler}）按该值计算需要补发几个派发事件。
     */
    public static final int MAX_CONSUME_PER_EVENT = DispatchConstants.MAX_CONSUME_PER_EVENT;

    @Resource
    private BoardQueueService boardQueueService;
    @Resource
    private SlotAdmissionService slotAdmissionService;
    @Resource
    private TaskExecutorService taskExecutorService;
    @Resource
    private IMobileDeviceService mobileDeviceService;
    @Resource
    private QueueDiagnosisService queueDiagnosisService;

    @Async("listenEventThreadPool")
    @EventListener(AiboxSlotReleasedEvent.class)
    public void onSlotReleased(AiboxSlotReleasedEvent event) {
        String nodeIp = event.getNodeIp();
        if (nodeIp == null) return;
        log.info("[slot-released] nodeIp={}, deviceIp={}, source={}", nodeIp, event.getDeviceIp(), event.getSource());

        // 派发窗口未到期：说明这块板卡刚有一批任务入队，等窗口到期由 DispatchWindowScheduler
        // 统一按优先级派发。不拦住的话，"槽位先释放、高优先级任务后到"时低优先级任务会被当场放行。
        if (boardQueueService.isDispatchHeld(nodeIp)) {
            log.info("[slot-dispatch] 派发窗口未到期, 本次不派发, nodeIp={}, source={}", nodeIp, event.getSource());
            return;
        }

        for (int i = 0; i < MAX_CONSUME_PER_EVENT; i++) {
            SystemTaskMessageDTO msg = boardQueueService.poll(nodeIp);
            if (msg == null) {
                break;
            }
            MobileDevice device = msg.getDeviceId() != null
                    ? mobileDeviceService.getById(msg.getDeviceId()) : null;
            if (device == null) {
                log.warn("[slot-dispatch] 设备不存在, logId={}, deviceId={}",
                        msg.getSystemTaskLog() != null ? msg.getSystemTaskLog().getId() : null,
                        msg.getDeviceId());
                continue;
            }
            // ★ 设备级占位：板卡准入只管"这块板卡还剩几个槽位"，不管"这台设备是不是已经在跑"。
            //   同一设备此前已有一条任务在执行时（L1 task/{deviceIp} 被占），排队中的第二条
            //   绝不能在这里直接 execute，否则会出现"同设备两个任务同时执行中"。
            //   占不到就移到队尾，等该设备真正空出来（下一次释放事件）再派发。
            String deviceIp = device.getDeviceIp();
            if (!taskExecutorService.tryOccupy(deviceIp)) {
                log.info("[slot-dispatch] 设备仍在执行中, 任务移到队尾等待, deviceIp={}, logId={}",
                        deviceIp, logIdOf(msg));
                boardQueueService.requeueTail(nodeIp, msg);
                continue;
            }
            // ★ DB 兜底：L1 可能因 TTL 过期 / Redis 重启而丢失，用 SystemTaskLog 的
            //   IN_EXECUTION 判断"这台设备确实还有任务在跑"，避免仅凭 L1 放行成并行。
            if (taskExecutorService.isDeviceBusyInDb(msg.getDeviceId(),
                    msg.getSystemTaskLog() != null ? msg.getSystemTaskLog().getId() : null)) {
                log.info("[slot-dispatch] 设备仍有 IN_EXECUTION 任务(L1 不可靠), 任务移到队尾等待, deviceId={}, logId={}",
                        msg.getDeviceId(), logIdOf(msg));
                taskExecutorService.releaseOccupy(deviceIp);
                boardQueueService.requeueTail(nodeIp, msg);
                continue;
            }
            AdmissionResult result;
            try {
                result = slotAdmissionService.admit(device);
            } catch (Exception e) {
                log.warn("[slot-dispatch] 准入异常, logId={}", logIdOf(msg), e);
                taskExecutorService.releaseOccupy(deviceIp);
                boardQueueService.requeueHead(nodeIp, msg);
                break;
            }
            if (!result.isRunNow()) {
                // 槽位又满了，放回队首，等待下一次释放
                log.warn("[slot-dispatch] 准入未通过, 放回队首, logId={}, nodeIp={}, deviceId={}, deviceIp={}, reason={}, 占槽明细={}",
                        logIdOf(msg), nodeIp, device.getId(), device.getDeviceIp(), result.getReason(),
                        boardQueueService.describeInflight(nodeIp));
                // 本次派发在设备级占位上成功了，但槽位准入没过：必须释放，否则该设备
                // 会被 task/{deviceIp} 白占 1 小时，后续排队任务永远起不来。
                taskExecutorService.releaseOccupy(deviceIp);
                boardQueueService.requeueHead(nodeIp, msg);
                // 唤醒后仍拿不到槽位（全局并发满 / 槽位又被占）：把原因写进 AI 诊断日志，
                // 否则用户只能看到任务一直"队列中"，看不到为什么没起来。
                queueDiagnosisService.diagnoseQueued(nodeIp, msg, result.getReason(), null);
                break;
            }
            try {
                // 本监听器已在上方完成准入并预占槽位，execute 不能再准入一次（否则最后1个槽位永远放不进来）
                taskExecutorService.execute(msg, device, null, true);
                Long logId = logIdOf(msg);
                // execute 可能因槽位未就绪把任务重新入队（enqueue 刚写过 taskQueueMeta），
                // 只有任务真正离开队列时才清 meta，否则排队原因/盒子报错会被当场抹掉。
                if (boardQueueService.positionOf(nodeIp, logId) <= 0) {
                    boardQueueService.clearMeta(logId);
                }
            } catch (Exception e) {
                // execute 失败：释放设备占位 + 预占槽位，并移到队尾（不是队首）。
                // 放回队首会让"这台设备本身起不来"的任务一直占着队首，把同一板卡上
                // 其它可执行的任务全部饿死（每轮扫描都只消耗到它）。
                log.warn("[slot-dispatch] 执行失败, 移到队尾, logId={}, nodeIp={}, deviceIp={}, 清理前占槽明细={}",
                        logIdOf(msg), nodeIp, device.getDeviceIp(),
                        boardQueueService.describeInflight(nodeIp), e);
                taskExecutorService.releaseOccupy(deviceIp);
                if (device.getDeviceIp() != null && !device.getDeviceIp().equals(deviceIp)) {
                    taskExecutorService.releaseOccupy(device.getDeviceIp());
                }
                boardQueueService.clearInflight(nodeIp, device.getDeviceIp());
                if (!deviceIp.equals(device.getDeviceIp())) {
                    boardQueueService.clearInflight(nodeIp, deviceIp);
                }
                Long failLogId = logIdOf(msg);
                if (taskExecutorService.isLogTerminal(failLogId)) {
                    // execute 已在内部把任务落 FAIL（同步失败兜底），不能把终态任务再放回队列重放
                    boardQueueService.clearMeta(failLogId);
                } else {
                    boardQueueService.requeueTail(nodeIp, msg);
                }
            }
        }
    }

    private static Long logIdOf(SystemTaskMessageDTO msg) {
        if (msg.getSystemTaskLog() == null) {
            return null;
        }
        try {
            return Long.valueOf(msg.getSystemTaskLog().getId());
        } catch (Exception e) {
            return null;
        }
    }
}
