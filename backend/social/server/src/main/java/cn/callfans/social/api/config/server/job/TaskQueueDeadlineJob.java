package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 排队兜底超时任务：每分钟扫描 {@code taskQueueMeta:*}，
 * 超过 {@code latestStart} 仍未开始执行的排队任务置 FAIL。
 * <p>
 * 替代原 10 分钟硬超时，统一为 60 分钟兜底（可配置）。
 *
 * @author everyBody
 */
@Slf4j
@Component
public class TaskQueueDeadlineJob {

    @Resource
    private RedisTemplate<String, Object> redisTemplate;
    @Resource
    private TaskExecutorService taskExecutorService;
    @Resource
    private ISystemTaskLogService systemTaskLogService;

    /** 排队兜底超时时长（分钟），与 {@link BoardQueueService} 写入 meta 的口径保持一致 */
    @Value("${callfans.task.queue.deadline-minutes:60}")
    private int deadlineMinutes;

    /** DB 兜底单轮最多处理条数，避免历史脏数据一次全量改写 */
    private static final int DB_SCAN_LIMIT = 200;

    /** DB 兜底回溯窗口（天），更早的历史脏数据不在本任务范围内 */
    private static final int DB_SCAN_DAYS = 7;

    /**
     * 每分钟扫描一次排队超期任务。
     */
    @Scheduled(cron = "0 * * * * ?")
    public void scanQueueDeadline() {
        ScanOptions scanOptions = ScanOptions.scanOptions()
                .match(BoardQueueService.TASK_QUEUE_META_KEY_PREFIX + "*").build();
        try (Cursor<String> cursor = redisTemplate.scan(scanOptions)) {
            long now = System.currentTimeMillis();
            int expired = 0;
            while (cursor.hasNext()) {
                String key = cursor.next();
                Object latestStartObj = redisTemplate.opsForHash().get(key, "latestStart");
                if (latestStartObj == null) continue;
                long latestStart;
                try {
                    latestStart = Long.parseLong(latestStartObj.toString());
                } catch (Exception e) {
                    continue;
                }
                if (now >= latestStart) {
                    String logIdStr = key.substring(BoardQueueService.TASK_QUEUE_META_KEY_PREFIX.length());
                    try {
                        Long logId = Long.parseLong(logIdStr);
                        taskExecutorService.markQueueTimeoutFailed(logId);
                        expired++;
                    } catch (Exception e) {
                        log.warn("[queue-deadline] 处理超期任务异常, logId={}", logIdStr, e);
                    }
                }
            }
            if (expired > 0) {
                log.info("[queue-deadline] 本轮处理 {} 个超期排队任务", expired);
            }
        } catch (Exception e) {
            log.error("[queue-deadline] 扫描异常", e);
        }
    }

    /**
     * DB 兜底：扫描 {@code social_system_task_log} 中仍为 IN_QUEUE 且已超过兜底时长的明细并置 FAIL。
     * <p>
     * Redis 的 {@code taskQueueMeta:*} 只能覆盖"成功写入队列元信息"的任务，以下场景会永久停在"队列中"：
     * 入队前抛异常、出队后执行抛异常（消息已弹出无法回队）、设备已删除、旧 toDoTask 通道异常等，
     * 这些任务既没有 meta 也不会被再次扫描到，只能由 DB 兜底捞出，避免任务无限期停在队列中。
     * <p>
     * 回溯窗口限制为最近 {@link #DB_SCAN_DAYS} 天、单轮最多 {@link #DB_SCAN_LIMIT} 条，
     * 避免历史脏数据一次性被改写。
     */
    @Scheduled(cron = "30 * * * * ?")
    public void scanDbStalledQueue() {
        LocalDateTime now = LocalDateTime.now();
        List<SystemTaskLog> stalled;
        try {
            stalled = systemTaskLogService.list(new LambdaQueryWrapper<SystemTaskLog>()
                    .eq(SystemTaskLog::getTaskStatus, TaskStatusEnum.IN_QUEUE)
                    .lt(SystemTaskLog::getUpdateTime, now.minusMinutes(deadlineMinutes))
                    .gt(SystemTaskLog::getCreateTime, now.minusDays(DB_SCAN_DAYS))
                    .orderByAsc(SystemTaskLog::getUpdateTime)
                    .last("LIMIT " + DB_SCAN_LIMIT));
        } catch (Exception e) {
            log.error("[queue-deadline] DB 扫描排队超期任务异常", e);
            return;
        }
        if (CollUtil.isEmpty(stalled)) {
            return;
        }
        int expired = 0;
        for (SystemTaskLog systemTaskLog : stalled) {
            try {
                taskExecutorService.markQueueTimeoutFailed(Long.valueOf(systemTaskLog.getId()));
                expired++;
            } catch (Exception e) {
                log.warn("[queue-deadline] DB 兜底处理排队超期任务异常, logId={}",
                        systemTaskLog.getId(), e);
            }
        }
        log.info("[queue-deadline] DB 兜底本轮处理 {} 个排队超期任务", expired);
    }
}
