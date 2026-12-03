package cn.callfans.ingest.server.service;

import cn.callfans.ingest.server.config.IngestProperties;
import cn.callfans.ingest.server.dao.entity.RxDeletionTaskDO;
import cn.callfans.ingest.server.dao.mapper.RxBatchMapper;
import cn.callfans.ingest.server.dao.mapper.RxDeletionTaskMapper;
import cn.callfans.ingest.server.dao.mapper.RxEventMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static cn.callfans.ingest.server.config.IngestAsyncConfig.RETENTION_EXECUTOR;

/**
 * TTL 保留策略 Service — 每日定时扫描过期数据，切分成删除任务入队并分批删除。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RetentionService {

    /** 单次物理删除条数，避免大事务锁表 */
    private static final int DELETE_CHUNK = 1000;

    private static final String TASK_EVENT_TTL = "EVENT_TTL";
    private static final String TASK_BATCH_TTL = "BATCH_TTL";

    private final RxEventMapper eventMapper;
    private final RxBatchMapper batchMapper;
    private final RxDeletionTaskMapper deletionTaskMapper;
    private final IngestProperties properties;

    /**
     * 每日触发：创建 EVENT_TTL / BATCH_TTL 删除任务。
     * 具体删除由 {@code RxRetentionJob} 扫描 taskStatus=PENDING 的任务逐个执行。
     */
    @DS("rx")
    public void scheduleEventTtlTasks() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        LocalDateTime eventCutoff = now.minusDays(properties.getRetention().getEventTtlDays());
        LocalDateTime batchCutoff = now.minusDays(properties.getRetention().getBatchTtlDays());

        createTask(TASK_EVENT_TTL, eventCutoff, eventMapper.countExpired(eventCutoff));
        createTask(TASK_BATCH_TTL, batchCutoff, batchMapper.countExpired(batchCutoff));
    }

    /**
     * 取待执行任务 ID，供定时任务逐个派发（跨 Bean 调用以命中 @Async / @DS 代理）。
     */
    @DS("rx")
    public List<String> findPendingTaskIds(int limit) {
        List<RxDeletionTaskDO> tasks = deletionTaskMapper.findPending(limit);
        List<String> ids = new ArrayList<>(tasks.size());
        for (RxDeletionTaskDO task : tasks) {
            ids.add(task.getTaskId());
        }
        return ids;
    }

    /**
     * 执行单个删除任务（异步、分批物理删除）。
     */
    @Async(RETENTION_EXECUTOR)
    @DS("rx")
    public void executeDeletionTask(String taskId) {
        RxDeletionTaskDO task = deletionTaskMapper.selectById(taskId);
        if (task == null || !"PENDING".equals(task.getTaskStatus())) {
            return;
        }
        task.setTaskStatus("RUNNING");
        deletionTaskMapper.updateById(task);

        long deleted = 0L;
        try {
            boolean batchTask = TASK_BATCH_TTL.equals(task.getTaskType());
            while (true) {
                int affected = batchTask
                        ? batchMapper.deleteExpired(task.getCutoffTime(), DELETE_CHUNK)
                        : eventMapper.deleteExpired(task.getCutoffTime(), DELETE_CHUNK);
                if (affected <= 0) {
                    break;
                }
                deleted += affected;
            }
            task.setDeletedCount(deleted);
            task.setTaskStatus("DONE");
            task.setFinishedAt(LocalDateTime.now(ZoneOffset.UTC));
            deletionTaskMapper.updateById(task);
            log.info("[RetentionService] 任务完成：taskId={} type={} cutoff={} deleted={}",
                    taskId, task.getTaskType(), task.getCutoffTime(), deleted);
        } catch (Exception e) {
            task.setDeletedCount(deleted);
            task.setTaskStatus("FAILED");
            task.setErrorMessage(e.getMessage());
            task.setFinishedAt(LocalDateTime.now(ZoneOffset.UTC));
            deletionTaskMapper.updateById(task);
            log.error("[RetentionService] 任务失败：taskId={} deleted={}", taskId, deleted, e);
        }
    }

    private void createTask(String taskType, LocalDateTime cutoff, long estimatedCount) {
        RxDeletionTaskDO task = new RxDeletionTaskDO();
        task.setTaskId(UUID.randomUUID().toString().replace("-", ""));
        task.setTaskType(taskType);
        task.setCutoffTime(cutoff);
        task.setEstimatedCount(estimatedCount);
        task.setDeletedCount(0L);
        task.setTaskStatus("PENDING");
        task.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
        deletionTaskMapper.insert(task);
        log.info("[RetentionService] 创建 {} 任务：cutoff={} estimated={}", taskType, cutoff, estimatedCount);
    }
}
