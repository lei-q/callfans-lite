package cn.callfans.ingest.server.job;

import cn.callfans.ingest.server.service.RetentionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * TTL 保留策略定时任务。
 * - 每日 03:30 创建 EVENT_TTL / BATCH_TTL 删除任务；
 * - 每 10 分钟兜底扫描 PENDING 任务并派发执行（进程重启后可继续未完成任务）。
 * 通过跨 Bean 调用 RetentionService，使 @DS("rx") / @Async 代理生效。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RxRetentionJob {

    /** 单轮最多派发的任务数，避免瞬时打满删除线程池 */
    private static final int DISPATCH_LIMIT = 20;

    private final RetentionService retentionService;

    /**
     * 每日生成过期删除任务。
     */
    @Scheduled(cron = "0 30 3 * * ?")
    public void scheduleDaily() {
        try {
            retentionService.scheduleEventTtlTasks();
        } catch (Exception e) {
            log.error("[RxRetentionJob] 创建 TTL 删除任务失败", e);
        }
    }

    /**
     * 兜底扫描：派发所有 PENDING 任务（启动 1 分钟后开始，之后每 10 分钟一次）。
     */
    @Scheduled(initialDelay = 60_000, fixedDelay = 600_000)
    public void drainPending() {
        try {
            List<String> taskIds = retentionService.findPendingTaskIds(DISPATCH_LIMIT);
            for (String taskId : taskIds) {
                retentionService.executeDeletionTask(taskId);
            }
        } catch (Exception e) {
            log.error("[RxRetentionJob] 派发 TTL 删除任务失败", e);
        }
    }
}
