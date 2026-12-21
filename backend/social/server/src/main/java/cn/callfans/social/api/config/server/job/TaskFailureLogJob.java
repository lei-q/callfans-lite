package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.service.task.TaskFailure;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/** 与列表请求解耦。启动前已失败的记录默认只预览，明确启用回填后才写历史数据。 */
@Slf4j
@Component
public class TaskFailureLogJob {
    @Resource
    private ISystemTaskLogService logs;
    @Resource
    private RpaClient rpa;
    @Resource(name = "social-thread")
    private ThreadPoolTaskExecutor executor;
    @Value("${callfans.task.failure.history-mode:preview}")
    private String historyMode;
    @Value("${callfans.task.failure.lookback-days:7}")
    private int lookbackDays;

    private final LocalDateTime started = LocalDateTime.now();
    private final AtomicBoolean busy = new AtomicBoolean();
    private final Map<String, LocalDateTime> retryAfter = new LinkedHashMap<>();
    private String cursor;

    @Scheduled(initialDelay = 15000, fixedDelayString = "${callfans.task.failure.interval-ms:30000}")
    public void schedule() {
        if (!busy.compareAndSet(false, true)) return;
        try {
            executor.execute(() -> {
                try {
                    collect();
                } catch (Exception ex) {
                    log.warn("任务失败原因扫描异常", ex);
                } finally {
                    busy.set(false);
                }
            });
        } catch (RuntimeException ex) {
            busy.set(false);
            throw ex;
        }
    }

    private static final int BATCH_SIZE = 10;
    private static final int SCAN_SIZE = 40;

    void collect() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime since = now.minusDays(Math.max(1, lookbackDays));
        LocalDateTime until = now.minusSeconds(10);
        LocalDateTime liveFrom = since.isBefore(started) ? started : since;
        retryAfter.values().removeIf(expiry -> !expiry.isAfter(now));
        Map<TaskFailure.Category, Integer> preview = new EnumMap<>(TaskFailure.Category.class);
        Set<String> attempted = new HashSet<>();

        // 每轮先查最新失败，不带扫尾游标。重跑会复用旧 ID，因此按实际结束时间排序。
        if (!liveFrom.isAfter(until)) {
            var recent = logs.list(candidates(liveFrom, until)
                    .last("ORDER BY COALESCE(end_time, update_time) DESC, id DESC LIMIT " + SCAN_SIZE));
            for (SystemTaskLog row : recent) {
                process(row, now, attempted, preview);
                if (attempted.size() == BATCH_SIZE) break;
            }
        }

        // 剩余名额继续上轮扫描，覆盖历史和被冷却中的记录挤出首页的新失败。
        LocalDateTime from = "off".equalsIgnoreCase(historyMode) ? liveFrom : since;
        if (attempted.size() < BATCH_SIZE && !from.isAfter(until)) {
            var backlog = logs.list(candidates(from, until)
                    .lt(cursor != null, SystemTaskLog::getId, cursor)
                    .orderByDesc(SystemTaskLog::getId).last("LIMIT " + SCAN_SIZE));
            for (SystemTaskLog row : backlog) {
                cursor = row.getId();
                process(row, now, attempted, preview);
                if (attempted.size() == BATCH_SIZE) break;
            }
            if (attempted.size() < BATCH_SIZE && backlog.size() < SCAN_SIZE) cursor = null;
        }
        while (retryAfter.size() > 5000) retryAfter.remove(retryAfter.keySet().iterator().next());
        if (!preview.isEmpty()) log.info("历史失败原因预览（本批次，未写入）: {}", preview);
    }

    private LambdaQueryWrapper<SystemTaskLog> candidates(LocalDateTime from, LocalDateTime until) {
        return Wrappers.<SystemTaskLog>lambdaQuery()
                .select(SystemTaskLog::getId, SystemTaskLog::getTaskStatus, SystemTaskLog::getRpaTaskId,
                        SystemTaskLog::getEndTime, SystemTaskLog::getUpdateTime, SystemTaskLog::getAiLog)
                .in(SystemTaskLog::getTaskStatus, TaskStatusEnum.FAIL, TaskStatusEnum.TIMEOUT)
                .and(q -> q.between(SystemTaskLog::getEndTime, from, until)
                        .or(w -> w.isNull(SystemTaskLog::getEndTime).between(SystemTaskLog::getUpdateTime, from, until)))
                .and(q -> q.isNull(SystemTaskLog::getFailReason).or().apply("TRIM(fail_reason) = ''"));
    }

    private void process(SystemTaskLog row, LocalDateTime now, Set<String> attempted,
                         Map<TaskFailure.Category, Integer> preview) {
        LocalDateTime finished = row.getEndTime() != null ? row.getEndTime() : row.getUpdateTime();
        if (finished == null) return;
        String key = row.getId() + "/" + row.getRpaTaskId() + "/" + finished;
        if (retryAfter.containsKey(key) || !attempted.add(key)) return;
        String code = resolve(row);
        if (code == null) {
            retryAfter.put(key, now.plusMinutes(30));
        } else if (finished.isBefore(started) && !"apply".equalsIgnoreCase(historyMode)) {
            preview.merge(TaskFailure.classify(code, row.getTaskStatus()), 1, Integer::sum);
            retryAfter.put(key, now.plusDays(1));
        } else {
            persist(row, code);
        }
    }

    String resolve(SystemTaskLog row) {
        if (row.getTaskStatus() == TaskStatusEnum.TIMEOUT) return "TimeoutError";
        String id = row.getRpaTaskId();
        if (id != null && id.matches("[a-zA-Z0-9_-]{1,128}")) {
            try {
                RpaClient.TaskLogResponse result = rpa.getTaskLog(id);
                String code = result == null ? null : TaskFailure.extract(result.content());
                if (code != null) return code;
            } catch (Exception ex) {
                log.warn("RPA 运行日志暂不可用, logId={}, type={}", row.getId(), ex.getClass().getSimpleName());
                return null;
            }
        }
        return TaskFailure.extract(row.getAiLog());
    }

    // 立即执行会重用日志行。任务、轮次、状态和空原因须同时匹配，保护并发回调写入。
    boolean persist(SystemTaskLog row, String code) {
        var guard = Wrappers.<SystemTaskLog>lambdaUpdate()
                .eq(SystemTaskLog::getId, row.getId())
                .eq(SystemTaskLog::getTaskStatus, row.getTaskStatus())
                .and(q -> q.isNull(SystemTaskLog::getFailReason).or().apply("TRIM(fail_reason) = ''"))
                .set(SystemTaskLog::getFailReason, code);
        if (row.getEndTime() == null) {
            guard.isNull(SystemTaskLog::getEndTime).eq(SystemTaskLog::getUpdateTime, row.getUpdateTime());
        } else {
            guard.eq(SystemTaskLog::getEndTime, row.getEndTime());
        }
        if (row.getRpaTaskId() == null) guard.isNull(SystemTaskLog::getRpaTaskId);
        else guard.eq(SystemTaskLog::getRpaTaskId, row.getRpaTaskId());
        return logs.update(guard);
    }
}
