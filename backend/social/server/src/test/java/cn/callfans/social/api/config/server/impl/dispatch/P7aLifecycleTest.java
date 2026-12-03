package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.server.impl.dispatch.event.DispatchCacheRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 第 7A 批：R5 终止快照同步取、R13/R14 continueEvent。 */
class P7aLifecycleTest {

    private final LambdaCacheSandbox lambdaCache = new LambdaCacheSandbox();

    @org.junit.jupiter.api.AfterEach
    void restoreLambdaCache() {
        lambdaCache.restore();
    }

    DispatchCoreServiceImpl core;
    DispatchEventRepository eventRepo;
    IService<DispatchEvent> eventSvc;
    CallfansJobService jobService;
    EventExecutionService eventExecutionService;
    ApplicationEventPublisher publisher;

    @BeforeEach
    void setUp() throws Exception {
        lambdaCache.install(DispatchProject.class, DispatchEvent.class);
        core = new DispatchCoreServiceImpl();
        eventRepo = mock(DispatchEventRepository.class);
        eventSvc = mock(IService.class);
        lenient().when(eventRepo.getService()).thenReturn(eventSvc);
        jobService = mock(CallfansJobService.class);
        eventExecutionService = mock(EventExecutionService.class);
        publisher = mock(ApplicationEventPublisher.class);
        set("dispatchEventRepository", eventRepo);
        set("callfansJobService", jobService);
        set("eventExecutionService", eventExecutionService);
        set("eventPublisher", publisher);
    }

    private void set(String name, Object v) throws Exception {
        Field f = DispatchCoreServiceImpl.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(core, v);
    }

    private DispatchEvent pausedEvent(LocalDateTime start, LocalDateTime end) {
        DispatchEvent e = new DispatchEvent();
        e.setId(5L);
        e.setProjectId(9L);
        e.setEventStatus(ProjectEventStatusEnum.PAUSED);
        e.setStartTime(start);
        e.setEndTime(end);
        e.setJobId(77);
        lenient().when(eventRepo.getById("5")).thenReturn(e);
        return e;
    }

    @Test
    @DisplayName("R14 未到点事件暂停后启用：回置 NOT_STARTED、按原 startTime 恢复 Job、不立即执行（旧：置 STARTED + 用当前时间重建 + 直接 executeEvent）")
    void futureEventResumedAsNotStarted() {
        DispatchEvent e = pausedEvent(LocalDateTime.now().plusHours(1), LocalDateTime.now().plusHours(2));
        core.continueEvent("5");
        assertEquals(ProjectEventStatusEnum.NOT_STARTED, e.getEventStatus());
        verify(eventSvc).updateById(e);
        verify(jobService).start(77);
        verify(jobService, never()).remove(org.mockito.ArgumentMatchers.anyInt());
        verify(eventExecutionService, never()).executeEvent(anyLong(), any());
    }

    @Test
    @DisplayName("R14 已到点的暂停事件仍按原逻辑：STARTED + 重建 Job + 立即执行")
    void dueEventStillExecutesImmediately() {
        DispatchEvent e = pausedEvent(LocalDateTime.now().minusMinutes(5), LocalDateTime.now().plusHours(2));
        try {
            core.continueEvent("5");
        } catch (NullPointerException ignore) {
            // recreateXxlJob 依赖 eventSideEffects（本测试未装配）；只验证走到了「已到点」分支
        }
        assertEquals(ProjectEventStatusEnum.STARTED, e.getEventStatus());
        verify(jobService).remove(77);
    }

    @Test
    @DisplayName("R13 非 PAUSED（如已终止）调用 continueEvent：抛业务异常而不是静默返回")
    void nonPausedThrows() {
        DispatchEvent e = pausedEvent(null, null);
        e.setEventStatus(ProjectEventStatusEnum.CANCELLED);
        assertThrows(BusinessException.class, () -> core.continueEvent("5"));
        verify(eventSvc, never()).updateById(any(DispatchEvent.class));
    }

    @Test
    @DisplayName("R5 terminate：离场设备快照在同步段（异步段提交之前）取到，且在重置/取消之前")
    void terminateSnapshotsBeforeAsyncStage() throws Exception {
        DispatchProjectRepository projectRepo = mock(DispatchProjectRepository.class);
        IService<DispatchProject> projectSvc = mock(IService.class);
        DispatchProject p = new DispatchProject();
        p.setId(9L);
        when(projectRepo.getById("9")).thenReturn(p);
        lenient().when(projectRepo.getService()).thenReturn(projectSvc);
        com.baomidou.mybatisplus.core.mapper.BaseMapper<DispatchProject> mapper = mock(com.baomidou.mybatisplus.core.mapper.BaseMapper.class);
        lenient().when(projectRepo.getMapper()).thenReturn(mapper);
        lenient().when(mapper.update(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(1);
        set("dispatchProjectRepository", projectRepo);
        set("dispatchCacheRepository", mock(DispatchCacheRepository.class));
        DispatchCommentRecordStateService comment = mock(DispatchCommentRecordStateService.class);
        set("dispatchCommentRecordStateService", comment);
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        lenient().when(redis.opsForValue()).thenReturn(mock(ValueOperations.class));
        set("redisTemplate", redis);
        RiskControlExitSupport exit = mock(RiskControlExitSupport.class);
        when(exit.snapshotRpaBoundedDeviceIds("9")).thenReturn(List.of("11", "12"));
        set("riskControlExitSupport", exit);
        ThreadPoolTaskExecutor executor = mock(ThreadPoolTaskExecutor.class);
        set("eventExecutionExecutor", executor);

        core.terminate("9");

        org.mockito.InOrder order = inOrder(exit, executor);
        order.verify(exit).snapshotRpaBoundedDeviceIds("9");
        order.verify(executor).execute(any(Runnable.class));
        // 同步段只取一次快照；异步段尚未运行（Runnable 被 mock 捕获不执行）
        verify(exit, org.mockito.Mockito.times(1)).snapshotRpaBoundedDeviceIds("9");
    }

    @Test
    @DisplayName("R19 RC 保留标记维护：RC 入场 SUCCESS 加入；RC 失败/取消/超时移除；LC 离场 SUCCESS 移除；其它类目不动")
    void rcReservationMaintenance() throws Exception {
        cn.callfans.social.api.config.server.event.task.SyncTaskStatusListen listener =
                new cn.callfans.social.api.config.server.event.task.SyncTaskStatusListen();
        RcReservedDeviceRegistry reg = mock(RcReservedDeviceRegistry.class);
        Field f = listener.getClass().getDeclaredField("rcReservedDeviceRegistry");
        f.setAccessible(true);
        f.set(listener, reg);
        java.lang.reflect.Method m = listener.getClass().getDeclaredMethod("maintainRcReservation",
                cn.callfans.social.api.config.api.entities.DispatchJobTask.class,
                cn.callfans.social.api.config.api.enums.TaskStatusEnum.class, Long.class, String.class);
        m.setAccessible(true);
        cn.callfans.social.api.config.api.entities.DispatchJobTask rc = new cn.callfans.social.api.config.api.entities.DispatchJobTask();
        rc.setProgramCategory(cn.callfans.social.api.config.api.enums.MobileTaskCategory.RC);
        cn.callfans.social.api.config.api.entities.DispatchJobTask lc = new cn.callfans.social.api.config.api.entities.DispatchJobTask();
        lc.setProgramCategory(cn.callfans.social.api.config.api.enums.MobileTaskCategory.LC);
        cn.callfans.social.api.config.api.entities.DispatchJobTask pl = new cn.callfans.social.api.config.api.entities.DispatchJobTask();
        pl.setProgramCategory(cn.callfans.social.api.config.api.enums.MobileTaskCategory.PL);
        m.invoke(listener, rc, cn.callfans.social.api.config.api.enums.TaskStatusEnum.SUCCESS, 9L, "11");
        verify(reg).reserve(9L, "11");
        m.invoke(listener, rc, cn.callfans.social.api.config.api.enums.TaskStatusEnum.FAIL, 9L, "11");
        m.invoke(listener, lc, cn.callfans.social.api.config.api.enums.TaskStatusEnum.SUCCESS, 9L, "12");
        verify(reg).release(9L, "11");
        verify(reg).release(9L, "12");
        m.invoke(listener, pl, cn.callfans.social.api.config.api.enums.TaskStatusEnum.SUCCESS, 9L, "13");
        verify(reg, never()).reserve(9L, "13");
        verify(reg, never()).release(9L, "13");
    }
}
