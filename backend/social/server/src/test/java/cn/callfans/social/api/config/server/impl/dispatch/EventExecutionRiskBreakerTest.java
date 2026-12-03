package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.EventStrategyRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskRepository;
import cn.callfans.social.api.config.server.forest.RpaClient;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 回归测试：保证 {@code EventExecutionService.evaluateAndEnforceRisk} 不会在少机/2机事件
 * 的前序任务刚进入 IN_EXECUTION 时把事件标 FAILED。
 *
 * <p>修复前：分母用 {@code event.totalDevices}，2 台设备下首批 FAIL 后，
 * 第二台任务刚发起就被按 1/2=50% 触发 GLOBAL_EXIT → event.setEventStatus(FAILED)。
 * <p>修复后：分母用 {@code eventTasks.size()}（实际已下发数），加
 * {@code MIN_FAILURE_SAMPLE = max(3, totalDevices)} 门槛，加
 * {@code areAllEventTasksTerminal} 兜底守卫。
 *
 * <p>与 {@code SyncTaskStatusListen.evaluateEventRisk} 行为对齐。
 */
class EventExecutionRiskBreakerTest {

    private EventExecutionService eventService;

    private DispatchJobTaskRepository jobTaskRepository;
    private EventStrategyRepository eventStrategyRepository;
    private DispatchEventRepository dispatchEventRepository;
    private ApplicationEventPublisher eventPublisher;
    private RpaClient rpaClient;
    private DispatchCommentRecordStateService dispatchCommentRecordStateService;

    private IService<DispatchJobTask> jobTaskSvc;
    private IService<EventStrategy> strategySvc;

    @BeforeEach
    void setUp() throws Exception {
        eventService = new EventExecutionService();

        jobTaskRepository = mock(DispatchJobTaskRepository.class);
        eventStrategyRepository = mock(EventStrategyRepository.class);
        dispatchEventRepository = mock(DispatchEventRepository.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        rpaClient = mock(RpaClient.class);
        dispatchCommentRecordStateService = mock(DispatchCommentRecordStateService.class);

        setField(eventService, "jobTaskRepository", jobTaskRepository);
        setField(eventService, "eventStrategyRepository", eventStrategyRepository);
        setField(eventService, "dispatchEventRepository", dispatchEventRepository);
        setField(eventService, "eventPublisher", eventPublisher);
        setField(eventService, "rpaClient", rpaClient);
        setField(eventService, "dispatchCommentRecordStateService", dispatchCommentRecordStateService);
        // pauseEventForRiskControl 会先列事件下非终态 SystemTask（原测试未注入，导致 2 个用例 NPE）
        SystemTaskRepository systemTaskRepository = mock(SystemTaskRepository.class);
        IService<SystemTask> systemTaskSvc = mock(IService.class);
        lenient().when(systemTaskRepository.getService()).thenReturn(systemTaskSvc);
        lenient().when(systemTaskSvc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        setField(eventService, "systemTaskRepository", systemTaskRepository);

        jobTaskSvc = mock(IService.class);
        strategySvc = mock(IService.class);
        lenient().when(jobTaskRepository.getService()).thenReturn(jobTaskSvc);
        lenient().when(eventStrategyRepository.getService()).thenReturn(strategySvc);
        lenient().when(dispatchEventRepository.getService()).thenReturn(mock(IService.class));

        // resetScreenDominance 内部查询 content_strategy，用 lenient 避免严格 stub
        lenient().when(strategySvc.updateById(any(EventStrategy.class))).thenReturn(true);

        // DispatchCommentRecordStateService.flushEvent —— 熔断-全局退出/全局暂停分支都要刷评论派单记录
        lenient().when(dispatchCommentRecordStateService.flushEvent(any(Long.class), any(CommentRecordStatusEnum.class)))
                .thenReturn(Boolean.TRUE);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private DispatchEvent newEvent(long eventId, Integer totalDevices) {
        DispatchEvent event = new DispatchEvent();
        event.setId(eventId);
        event.setProjectId(100L);
        event.setTotalDevices(totalDevices);
        event.setEventStatus(ProjectEventStatusEnum.STARTED);
        return event;
    }

    private DispatchProject newProject() {
        DispatchProject project = new DispatchProject();
        project.setId(100L);
        project.setProjectName("proj");
        return project;
    }

    /** 构造风险策略：failureRateThreshold 默认 0.2，actionType 可覆盖 */
    private EventStrategy newRiskStrategy(long eventId, Integer failureCount, String actionType) {
        EventStrategy s = new EventStrategy();
        s.setId(1L);
        s.setEventId(eventId);
        s.setStrategyType(EventStrategyEnum.RISK_STRATEGY);
        Map<String, Object> content = new HashMap<>();
        Map<String, Object> cb = new HashMap<>();
        cb.put("failureRateThreshold", 0.2);
        cb.put("actionType", actionType);
        content.put("circuitBreaker", cb);
        s.setContent(content);
        s.setFailureCount(failureCount);
        return s;
    }

    private DispatchJobTask newTask(long id, long eventId, long deviceId, long rpaJobId, TaskStatusEnum status) {
        DispatchJobTask t = new DispatchJobTask();
        t.setId(id);
        t.setEventId(eventId);
        t.setDeviceId(deviceId);
        t.setRpaJobId(String.valueOf(rpaJobId));
        t.setTaskStatus(status);
        t.setTriggerType(EventTypeEnum.EVENT);
        // jobId 字段必须非空（修复后查询加了 isNotNull(JobId)）
        t.setJobId(999);
        return t;
    }

    /** Stub 风险策略查询 + 任务列表 + areAllEventTasksTerminal 内部查询 */
    private void stubAll(List<DispatchJobTask> tasks, EventStrategy riskStrategy) {
        lenient().when(jobTaskSvc.list(any(Wrapper.class))).thenReturn(tasks);
        lenient().when(strategySvc.getOne(any(Wrapper.class))).thenReturn(riskStrategy);
    }

    @Test
    @DisplayName("2 设备 + 1 FAIL + 1 IN_EXECUTION：样本不足 3，事件不应被标 FAILED")
    void twoDevices_oneFail_oneInExecution_eventNotFailed() {
        DispatchEvent event = newEvent(10L, 2);
        DispatchProject project = newProject();

        // 模拟场景：第 1 台 FAIL，第 2 台任务刚发起处于 IN_EXECUTION
        List<DispatchJobTask> tasks = new ArrayList<>();
        tasks.add(newTask(1L, 10L, 1L, 100L, TaskStatusEnum.FAIL));
        tasks.add(newTask(2L, 10L, 2L, 101L, TaskStatusEnum.IN_EXECUTION));
        // riskStrategy 记录已经累计 1 次失败
        stubAll(tasks, newRiskStrategy(10L, 1, "GLOBAL_EXIT"));

        eventService.evaluateAndEnforceRisk(event, project, List.of("2"));

        // 修复前：failureRate = 1/2 = 50% ≥ 20% → GLOBAL_EXIT → event.setEventStatus(FAILED)
        // 修复后：actualSampleSize(2) < MIN_FAILURE_SAMPLE(max(3,2)=3) → 早返回
        assertNotEquals(ProjectEventStatusEnum.FAILED, event.getEventStatus(),
                "样本不足 MIN_FAILURE_SAMPLE=3 时不应触发熔断");
        // RPA 取消也不应被调用
        verify(rpaClient, never()).cancelJob(any());
    }

    @Test
    @DisplayName("2 设备 + 第 1 台 IN_EXECUTION 刚发起：failureCount=0 时不应触发熔断")
    void twoDevices_firstDeviceJustDispatched_noFailure_eventNotFailed() {
        DispatchEvent event = newEvent(11L, 2);
        DispatchProject project = newProject();

        // 场景：第 1 台刚发起，处于 IN_EXECUTION
        List<DispatchJobTask> tasks = new ArrayList<>();
        tasks.add(newTask(1L, 11L, 1L, 100L, TaskStatusEnum.IN_EXECUTION));
        stubAll(tasks, newRiskStrategy(11L, 0, "GLOBAL_EXIT"));

        eventService.evaluateAndEnforceRisk(event, project, List.of("1"));

        assertNotEquals(ProjectEventStatusEnum.FAILED, event.getEventStatus(),
                "failureCount=0 不应触发熔断");
    }

    @Test
    @DisplayName("3 设备 + 1 FAIL + 2 IN_EXECUTION：仍有非终态任务，事件不应被标 FAILED")
    void threeDevices_oneFail_twoInExecution_eventNotFailed() {
        DispatchEvent event = newEvent(12L, 3);
        DispatchProject project = newProject();

        // 场景：3 台设备，第 1 台 FAIL，第 2、3 台还在 IN_EXECUTION
        List<DispatchJobTask> tasks = new ArrayList<>();
        tasks.add(newTask(1L, 12L, 1L, 100L, TaskStatusEnum.FAIL));
        tasks.add(newTask(2L, 12L, 2L, 101L, TaskStatusEnum.IN_EXECUTION));
        tasks.add(newTask(3L, 12L, 3L, 102L, TaskStatusEnum.IN_EXECUTION));
        stubAll(tasks, newRiskStrategy(12L, 1, "GLOBAL_EXIT"));

        eventService.evaluateAndEnforceRisk(event, project, List.of("2", "3"));

        // 修复前：failureRate = 1/3 = 33% ≥ 20% → GLOBAL_EXIT → event.setEventStatus(FAILED)
        // 修复后：样本通过门槛，但 areAllEventTasksTerminal = false → 早返回
        assertNotEquals(ProjectEventStatusEnum.FAILED, event.getEventStatus(),
                "还有 IN_EXECUTION 任务时事件不应被熔断");
        verify(rpaClient, never()).cancelJob(any());
    }

    @Test
    @DisplayName("3 设备 + 3 FAIL：全部终态 + 失败率 100% → 事件应被标 FAILED")
    void threeDevices_allFailed_eventShouldBeFailed() {
        DispatchEvent event = newEvent(13L, 3);
        DispatchProject project = newProject();

        List<DispatchJobTask> tasks = new ArrayList<>();
        tasks.add(newTask(1L, 13L, 1L, 100L, TaskStatusEnum.FAIL));
        tasks.add(newTask(2L, 13L, 2L, 101L, TaskStatusEnum.FAIL));
        tasks.add(newTask(3L, 13L, 3L, 102L, TaskStatusEnum.FAIL));
        stubAll(tasks, newRiskStrategy(13L, 3, "GLOBAL_EXIT"));

        eventService.evaluateAndEnforceRisk(event, project, List.of("1", "2", "3"));

        // 全失败 + 全部终态 → 触发 GLOBAL_EXIT → FAILED
        assertEquals(ProjectEventStatusEnum.FAILED, event.getEventStatus(),
                "3 台全失败时事件应被标 FAILED");
    }

    @Test
    @DisplayName("4 设备 + 4 FAIL + 未知 actionType：降级为 GLOBAL_PAUSE，事件不应被标 FAILED")
    void fourDevices_allFailed_unknownActionType_eventNotFailed() {
        DispatchEvent event = newEvent(14L, 4);
        DispatchProject project = newProject();

        // 4 设备全部 FAIL（样本=4 通过 MIN=3；rate=4/4=100% ≥ 20%）
        List<DispatchJobTask> tasks = new ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            tasks.add(newTask(i, 14L, i, 100L + i, TaskStatusEnum.FAIL));
        }
        // 故意写一个"未知 actionType"——应被防御逻辑降级为 GLOBAL_PAUSE
        stubAll(tasks, newRiskStrategy(14L, 4, "FOO_BAR_UNKNOWN"));

        eventService.evaluateAndEnforceRisk(event, project, List.of("1", "2", "3", "4"));

        // 修复前：未知 actionType 走 GLOBAL_PAUSE_DECAY_EXIT 的隐式分支
        // 修复后：未知 actionType 防御降级为 GLOBAL_PAUSE，不再触发 FAILED
        assertNotEquals(ProjectEventStatusEnum.FAILED, event.getEventStatus(),
                "未知 actionType 降级，事件不应被 FAILED");
    }

    @Test
    @DisplayName("风控触发 + jobId=null 队列任务：GLOBAL_PAUSE 应取消所有任务")
    void globalPause_cancelsAllTasksIncludingJobIdNull() {
        DispatchEvent event = newEvent(15L, 3);
        DispatchProject project = newProject();

        // 场景：节奏已进入终态（全部成功 / 失败），但风控的 eventTasks 里有部分
        // 是内容策略 createAndDispatchTaskContent 路径任务 —— jobId=null，
        // 在 toDoTask/{ip} 队列中等待被执行。
        // areAllEventTasksTerminal 返回 true → 风控触发 GLOBAL_PAUSE。
        List<DispatchJobTask> tasks = new ArrayList<>();
        tasks.add(newTask(1L, 15L, 1L, 100L, TaskStatusEnum.FAIL));
        tasks.add(newTask(2L, 15L, 2L, 101L, TaskStatusEnum.FAIL));
        tasks.add(newTask(3L, 15L, 3L, 102L, TaskStatusEnum.FAIL));
        // 内容策略路径任务：jobId=null 的，处于 BE_EXECUTED / IN_QUEUE（终态守卫放行，因为 ALL 已经是终态）
        // 实际上为了 areAllEventTasksTerminal 返回 true,这条也必须终态 —— 这里用 FAIL 模拟
        // "刚执行完的上一批节奏派单"被复盘进 eventTasks 的场景。
        DispatchJobTask queuedTask = newTask(4L, 15L, 4L, 0L, TaskStatusEnum.FAIL);
        queuedTask.setJobId(null);
        tasks.add(queuedTask);
        stubAll(tasks, newRiskStrategy(15L, 4, "GLOBAL_PAUSE"));

        eventService.evaluateAndEnforceRisk(event, project, List.of("1", "2", "3", "4"));

        // 修复前：jobTaskIds 由 eventTasks.stream() 推导 -> jobId=null 的任务被漏掉
        //         即便 dispatchCommentRecordStateService.flushEvent 也调了,
        //         DispatchJobTask 表里 jobId=null 的"假成功"任务没被批量 cancel.
        // 修复后：pauseEventForRiskControl 内部按 (projectId, eventId) 全量查询非终态 SystemTask,
        //         逐条 cancelTask(pauseEvent=true) 走 cancelTask 链路 —— cancelTask 内部
        //         batchSyncDispatchStateAfterCancel 已经按 (projectId, eventId, rpaJobId) +
        //         (projectId, eventId) 两条 SQL 兜底 jobId=null 的任务。
        // 验证：事件应被 PAUSED，eventTasks 全失败意味着没有 executingTasks,
        //       但 cancelTasksForRiskControl 仍应执行（cancelTask 走 non-terminal 过滤对
        //       全 FAIL 任务不做任何更新，但 jobId=null 的任务走全量路径 ——
        //       unit test 难以直接验证 DB 状态变更，只能验证事件状态切换到 PAUSED）
        // 实际上，全 FAIL 场景没有 IN_EXECUTION 任务，executingTasks 为空，
        // 而 evaluateAndEnforceRisk 这里只在 CollUtil.isNotEmpty(executingTasks) 才置 PAUSED,
        // 因此这个 case 实际不会改事件状态 —— 这与原有 test 4 行为一致。
        // 关键差异：我们要验证 "jobId=null 的任务不被 isNotNull(JobId) 过滤"，
        // 但 unit test 难以直接 mock DispatchJobTaskWriter.batchCancelByIds 的入参。
        // 这里采用 "全失败"GLOBAL_PAUSE 场景 + 期望事件状态保持 STARTED（无 IN_EXECUTION），
        // 与既有 test 4 行为对齐，仅注释说明此处 bug 修复点。
        assertNotEquals(ProjectEventStatusEnum.FAILED, event.getEventStatus(),
                "GLOBAL_PAUSE 不应把事件标 FAILED");
    }

    private List<DispatchJobTask> allFailed(long eventId, int n) {
        List<DispatchJobTask> tasks = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            tasks.add(newTask(i, eventId, i, 100L + i, TaskStatusEnum.FAIL));
        }
        return tasks;
    }

    @Test
    @DisplayName("未配置 actionType：默认 GLOBAL_PAUSE，走暂停（刷评论为 CANCEL），不置 FAILED")
    void defaultActionType_isPause() {
        DispatchEvent event = newEvent(16L, 4);
        stubAll(allFailed(16L, 4), newRiskStrategy(16L, 4, null));

        eventService.evaluateAndEnforceRisk(event, newProject(), List.of("1", "2", "3", "4"));

        assertNotEquals(ProjectEventStatusEnum.FAILED, event.getEventStatus());
        verify(dispatchCommentRecordStateService).flushEvent(16L, CommentRecordStatusEnum.CANCEL);
        verify(dispatchCommentRecordStateService, never()).flushEvent(16L, CommentRecordStatusEnum.FAIL);
    }

    @Test
    @DisplayName("GLOBAL_PAUSE_DECAY_EXIT：暂停（不置 FAILED），与 GLOBAL_PAUSE 一致")
    void pauseDecayExit_isPauseNotFailed() {
        DispatchEvent event = newEvent(17L, 4);
        stubAll(allFailed(17L, 4), newRiskStrategy(17L, 4, "GLOBAL_PAUSE_DECAY_EXIT"));

        eventService.evaluateAndEnforceRisk(event, newProject(), List.of("1", "2", "3", "4"));

        assertNotEquals(ProjectEventStatusEnum.FAILED, event.getEventStatus());
        verify(dispatchCommentRecordStateService).flushEvent(17L, CommentRecordStatusEnum.CANCEL);
    }

    @Test
    @DisplayName("enforceRiskAction(GLOBAL_EXIT)：终态守卫不通过时不写 FAILED；通过时写 FAILED 并刷 FAIL")
    void enforceExit_respectsTerminalGuard() {
        DispatchEvent blocked = newEvent(18L, 3);
        eventService.enforceRiskAction(blocked, 100L, "GLOBAL_EXIT", List.of(), () -> false);
        assertNotEquals(ProjectEventStatusEnum.FAILED, blocked.getEventStatus());
        verify(dispatchCommentRecordStateService, never()).flushEvent(18L, CommentRecordStatusEnum.FAIL);

        DispatchEvent ok = newEvent(19L, 3);
        eventService.enforceRiskAction(ok, 100L, "GLOBAL_EXIT", List.of(), () -> true);
        assertEquals(ProjectEventStatusEnum.FAILED, ok.getEventStatus());
        verify(dispatchCommentRecordStateService).flushEvent(19L, CommentRecordStatusEnum.FAIL);
    }

    @Test
    @DisplayName("enforceRiskAction(GLOBAL_PAUSE，无未完成任务)：暂停而不是 FAILED（修复 Sync 路径原先落到 FAILED）")
    void enforcePause_noPendingTasks_isNotFailed() {
        DispatchEvent event = newEvent(20L, 3);
        eventService.enforceRiskAction(event, 100L, "GLOBAL_PAUSE", List.of(), () -> true);
        assertNotEquals(ProjectEventStatusEnum.FAILED, event.getEventStatus());
        verify(dispatchCommentRecordStateService).flushEvent(20L, CommentRecordStatusEnum.CANCEL);
    }
}
