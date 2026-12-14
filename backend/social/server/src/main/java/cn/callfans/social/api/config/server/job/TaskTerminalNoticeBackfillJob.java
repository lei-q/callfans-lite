package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.api.service.ISystemTaskService;
import cn.callfans.social.api.config.server.event.task.SyncTaskStatusListen;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
public class TaskTerminalNoticeBackfillJob {
    private static final String BACKFILL_KEY = "notice:task:terminal:backfill:";
    @Resource private ISystemTaskLogService systemTaskLogService;
    @Resource private ISystemTaskService systemTaskService;
    @Resource private ObjectProvider<SyncTaskStatusListen> syncTaskStatusListenProvider;
    @Resource private RedisTemplate<String, Object> redisTemplate;

    @Scheduled(cron = "*/10 * * * * ?")
    public void backfill() {
        LocalDateTime now = LocalDateTime.now();
        List<SystemTaskLog> logs = systemTaskLogService.list(
                new LambdaQueryWrapper<SystemTaskLog>()
                        .eq(SystemTaskLog::getTaskStatus, TaskStatusEnum.FAIL)
                        .isNotNull(SystemTaskLog::getEndTime)
                        .lt(SystemTaskLog::getEndTime, now.minusSeconds(5))
                        .ge(SystemTaskLog::getEndTime, now.minusMinutes(30))
                        .orderByDesc(SystemTaskLog::getEndTime)
                        .last("LIMIT 200"));
        for (SystemTaskLog taskLog : logs) {
            String guardKey = BACKFILL_KEY + taskLog.getId() + ":" + taskLog.getEndTime();
            boolean acquired = false;
            try {
                acquired = Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(guardKey, "1", Duration.ofHours(1)));
                if (!acquired) continue;
                SystemTask task = systemTaskService.getById(taskLog.getSystemTaskId());
                if (task == null) continue;
                Long userId = parseUserId(taskLog.getCreatorId());
                syncTaskStatusListenProvider.getObject().backfillFailedTaskNotice(task, taskLog, userId);
            } catch (Exception e) {
                log.warn("补发任务失败通知异常, logId={}", taskLog.getId(), e);
                if (acquired) {
                    try {
                        redisTemplate.delete(guardKey);
                    } catch (Exception releaseError) {
                        log.warn("释放任务通知补发标记失败, logId={}", taskLog.getId(), releaseError);
                    }
                }
            }
        }
    }

    private static Long parseUserId(String creatorId) {
        if (creatorId == null || creatorId.isBlank()) return null;
        try { return Long.valueOf(creatorId); } catch (NumberFormatException ignored) { return null; }
    }
}
