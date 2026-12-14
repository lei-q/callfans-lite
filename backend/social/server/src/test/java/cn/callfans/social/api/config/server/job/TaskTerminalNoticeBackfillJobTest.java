package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.api.service.ISystemTaskService;
import cn.callfans.social.api.config.server.event.task.SyncTaskStatusListen;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.ArgumentMatchers;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TaskTerminalNoticeBackfillJobTest {
    @InjectMocks private TaskTerminalNoticeBackfillJob job;
    @Mock private ISystemTaskLogService taskLogService;
    @Mock private ISystemTaskService taskService;
    @Mock private ObjectProvider<SyncTaskStatusListen> listenerProvider;
    @Mock private SyncTaskStatusListen listener;
    @Mock private RedisTemplate<String, Object> redisTemplate;
    @Mock private ValueOperations<String, Object> redisValues;

    private final SystemTask task = new SystemTask();
    private final SystemTaskLog taskLog = new SystemTaskLog();
    private final LocalDateTime endTime = LocalDateTime.of(2026, 12, 10, 9, 30);
    private final String guardKey = "notice:task:terminal:backfill:7:" + endTime;

    @BeforeEach
    void setUp() {
        taskLog.setId("7");
        taskLog.setSystemTaskId("9");
        taskLog.setCreatorId("21");
        taskLog.setEndTime(endTime);
        when(taskLogService.list(ArgumentMatchers.<Wrapper<SystemTaskLog>>any())).thenReturn(List.of(taskLog));
        when(redisTemplate.opsForValue()).thenReturn(redisValues);
        when(redisValues.setIfAbsent(guardKey, "1", Duration.ofHours(1))).thenReturn(true);
        when(taskService.getById("9")).thenReturn(task);
        when(listenerProvider.getObject()).thenReturn(listener);
    }

    @Test
    void backfillsOnlyTheNotice() {
        job.backfill();

        verify(listener).backfillFailedTaskNotice(task, taskLog, 21L);
        verifyNoMoreInteractions(listener);
    }

    @Test
    void allowsRetryWhenReportingFails() {
        doThrow(new IllegalStateException("test reporting failure"))
                .when(listener).backfillFailedTaskNotice(task, taskLog, 21L);

        job.backfill();

        verify(redisTemplate).delete(guardKey);
    }
}
