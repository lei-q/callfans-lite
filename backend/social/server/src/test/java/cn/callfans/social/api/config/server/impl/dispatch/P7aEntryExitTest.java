package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.dispatch.model.behavior.EntryRhythmConfig;
import cn.callfans.social.api.config.api.dispatch.model.behavior.OperationFrequencyConfig;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.EntryRhythmEnum;
import cn.callfans.social.api.config.api.enums.EventFailReasonEnum;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.repository.DynamicFormRepository;
import cn.callfans.social.api.config.api.repository.EventStrategyRepository;
import cn.callfans.social.api.config.server.impl.dispatch.rhythm.RhythmCalculator;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

/**
 * 第 7A 批：R2/R3（入场缺口重试与收敛）、R4（离场不漏设备）、R24（恢复窗口）。
 * 时钟与 sleep 由子类接管（sleep 只推进假时钟，不真等）。
 */
class P7aEntryExitTest {

    private final LambdaCacheSandbox lambdaCache = new LambdaCacheSandbox();

    @org.junit.jupiter.api.AfterEach
    void restoreLambdaCache() {
        lambdaCache.restore();
    }

    /** 假时钟 + 可编程的设备供给。 */
    static class TestEes extends EventExecutionService {
        long now = 1_800_000_000_000L;
        int sleeps;
        final List<Integer> askedCounts = new ArrayList<>();
        /** (本实例, 请求台数) -> 本轮给出的设备 */
        BiFunction<TestEes, Integer, List<String>> supply = (e, n) -> List.of();
        Map<String, ExitOutcome> exitOutcomes = new HashMap<>();
        final List<String> exitCalls = new ArrayList<>();

        @Override long nowMillis() { return now; }
        @Override void sleep(long millis) { now += millis; sleeps++; }
        @Override List<String> assignBatch(DispatchEvent event, DispatchProject project, int count, String extractMode,
                                           OperationFrequencyConfig operationFreq, EventTypeEnum triggerType) {
            askedCounts.add(count);
            return supply.apply(this, count);
        }
        @Override ExitOutcome doPerformDeviceExit(Long eventId, String deviceId) {
            exitCalls.add(deviceId);
            return exitOutcomes.getOrDefault(deviceId, ExitOutcome.DONE);
        }
    }

    TestEes ees;
    DispatchEvent event;
    DispatchProject project;
    IService<DispatchEvent> eventSvc;
    IService<DispatchJobTask> taskSvc;
    IService<EventStrategy> strategySvc;
    EventStrategy behavior;
    List<DispatchJobTask> tasks = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        lambdaCache.install(cn.callfans.social.api.config.api.entities.DispatchTopic.class, DispatchDevicePool.class,
                DispatchJobTask.class, DispatchEvent.class, EventStrategy.class, DynamicForm.class, DispatchProject.class,
                cn.callfans.social.api.config.api.entities.SystemTask.class);
        ees = new TestEes();
        event = new DispatchEvent();
        event.setId(7L);
        event.setProjectId(100L);
        event.setTotalDevices(6);
        event.setEventStatus(ProjectEventStatusEnum.STARTED);
        project = new DispatchProject();
        project.setId(100L);

        DispatchEventRepository er = mock(DispatchEventRepository.class);
        eventSvc = mock(IService.class);
        lenient().when(er.getService()).thenReturn(eventSvc);
        lenient().when(eventSvc.getById(any())).thenAnswer(i -> event);
        lenient().when(eventSvc.updateById(any(DispatchEvent.class))).thenReturn(true);

        DispatchJobTaskRepository tr = mock(DispatchJobTaskRepository.class);
        taskSvc = mock(IService.class);
        lenient().when(tr.getService()).thenReturn(taskSvc);
        lenient().when(taskSvc.list(any(Wrapper.class))).thenAnswer(i -> tasks);
        lenient().when(taskSvc.count(any(Wrapper.class))).thenReturn(0L);

        EventStrategyRepository sr = mock(EventStrategyRepository.class);
        strategySvc = mock(IService.class);
        behavior = new EventStrategy();
        behavior.setEventId(7L);
        behavior.setStrategyType(EventStrategyEnum.BEHAVIOR_STRATEGY);
        behavior.setContent(new HashMap<>(Map.of("totalDevices", 6)));
        lenient().when(sr.getService()).thenReturn(strategySvc);
        lenient().when(strategySvc.list(any(Wrapper.class))).thenAnswer(i -> List.of(behavior));
        lenient().when(strategySvc.updateById(any(EventStrategy.class))).thenReturn(true);

        cn.callfans.social.api.config.api.repository.DispatchTopicRepository topicRepo =
                mock(cn.callfans.social.api.config.api.repository.DispatchTopicRepository.class);
        IService<cn.callfans.social.api.config.api.entities.DispatchTopic> topicSvc = mock(IService.class);
        lenient().when(topicRepo.getService()).thenReturn(topicSvc);
        lenient().when(topicSvc.exists(any(Wrapper.class))).thenReturn(false);
        set("dispatchTopicRepository", topicRepo);
        set("dispatchEventRepository", er);
        set("jobTaskRepository", tr);
        set("eventStrategyRepository", sr);
        set("eventPublisher", mock(ApplicationEventPublisher.class));
        set("deviceStatusService", mock(DeviceStatusService.class));
    }

    private void set(String name, Object v) throws Exception {
        Field f = EventExecutionService.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(ees, v);
    }

    private static DispatchJobTask task(long deviceId, TaskStatusEnum st) {
        DispatchJobTask t = new DispatchJobTask();
        t.setEventId(7L);
        t.setDeviceId(deviceId);
        t.setTaskStatus(st);
        t.setTriggerType(EventTypeEnum.EVENT);
        return t;
    }

    @SuppressWarnings("unchecked")
    private List<String> assignWithRhythm(int total, EntryRhythmConfig rhythm, boolean resumed) throws Exception {
        Method m = EventExecutionService.class.getDeclaredMethod("assignWithRhythm", DispatchEvent.class, DispatchProject.class,
                int.class, String.class, EntryRhythmConfig.class, OperationFrequencyConfig.class, EventTypeEnum.class, boolean.class);
        m.setAccessible(true);
        return (List<String>) m.invoke(ees, event, project, total, "RANDOM_DEVICE", rhythm, null, EventTypeEnum.EVENT, resumed);
    }

    private LocalDateTime at(long millis) {
        return LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(millis), ZoneId.systemDefault());
    }

    // ---------------------------------------------------------------- R2 / R3

    @Test
    @DisplayName("R3 LINEAR：窗口到期时池里暂无设备，缺口持续重试直到设备出现（旧：超时兜底一次后 break，只补发一次）")
    void linearRetriesUntilDevicesAppear() throws Exception {
        EntryRhythmConfig r = new EntryRhythmConfig();
        r.setType(EntryRhythmEnum.LINEAR);
        r.setTotalDurationSeconds(5);
        event.setEndTime(null);
        long appear = ees.now + 40_000;
        List<String> pool = new ArrayList<>(List.of("a", "b", "c", "d", "e", "f"));
        ees.supply = (e, n) -> {
            if (e.now < appear) return List.of();
            List<String> out = new ArrayList<>();
            while (out.size() < n && !pool.isEmpty()) out.add(pool.remove(0));
            return out;
        };
        List<String> got = assignWithRhythm(6, r, false);
        assertEquals(6, got.size());
        assertTrue(ees.sleeps > 6, "窗口过后仍有 sleep 重试: " + ees.sleeps);
        assertNotNull(event.getFailReason() == null ? "" : null, "补齐后不应写失败原因");
        assertEquals(6, event.getTotalDevices());
    }

    @Test
    @DisplayName("R3 PULSE：某批为空不放弃整波，缺口补齐（旧：break 后只补一次）")
    void pulseShortfallFilledLater() throws Exception {
        EntryRhythmConfig r = new EntryRhythmConfig();
        r.setType(EntryRhythmEnum.PULSE);
        r.setWaveCount(2);
        r.setWaveIntervalSeconds(1);
        long appear = ees.now + 30_000;
        List<String> pool = new ArrayList<>(List.of("a", "b", "c", "d", "e", "f"));
        ees.supply = (e, n) -> {
            if (e.now < appear) return List.of();
            List<String> out = new ArrayList<>();
            while (out.size() < n && !pool.isEmpty()) out.add(pool.remove(0));
            return out;
        };
        assertEquals(6, assignWithRhythm(6, r, false).size());
    }

    @Test
    @DisplayName("R2 事件有 endTime：到点前持续重试、到点仍不足则 totalDevices 收敛为实际数 + failReason + 策略同步")
    void shortfallConvergesAtEndTime() throws Exception {
        EntryRhythmConfig r = new EntryRhythmConfig();
        r.setType(EntryRhythmEnum.LINEAR);
        r.setTotalDurationSeconds(5);
        event.setStartTime(at(ees.now));
        event.setEndTime(at(ees.now + 60_000));
        List<String> pool = new ArrayList<>(List.of("a", "b", "c"));
        ees.supply = (e, n) -> {
            List<String> out = new ArrayList<>();
            while (out.size() < n && !pool.isEmpty()) out.add(pool.remove(0));
            return out;
        };
        tasks.add(task(1, TaskStatusEnum.IN_EXECUTION));
        List<String> got = assignWithRhythm(6, r, false);
        assertEquals(3, got.size());
        assertTrue(ees.now >= event.getEndTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() - 1000,
                "重试持续到 endTime 附近");
        assertEquals(3, event.getTotalDevices());
        assertEquals(EventFailReasonEnum.deviceShortage(6, 3), event.getFailReason());
        assertEquals(3, behavior.getContent().get("totalDevices"));
        assertEquals("dispatch.project.event.fail.reason.device_shortage", EventFailReasonEnum.baseKey(event.getFailReason()));
        assertEquals(List.of("6", "3"), List.of(EventFailReasonEnum.args(event.getFailReason())));
    }

    @Test
    @DisplayName("R2 缺口收敛：任务已全部终态时按 EventFinalStatusPolicy 收敛事件终态（不再卡 STARTED）")
    void convergeSettlesFinalStatusWhenAllTerminal() {
        tasks.add(task(1, TaskStatusEnum.SUCCESS));
        tasks.add(task(2, TaskStatusEnum.SUCCESS));
        tasks.add(task(3, TaskStatusEnum.SUCCESS));
        ees.convergeEntryShortfall(event, 6, 3);
        assertEquals(ProjectEventStatusEnum.FINISHED, event.getEventStatus());
        assertEquals(3, event.getTotalDevices());
        assertTrue(event.getFailReason().startsWith("dispatch.project.event.fail.reason.device_shortage"));
    }

    @Test
    @DisplayName("R2 缺口收敛：仍有执行中任务时事件保持 STARTED，等任务终态后由监听收敛")
    void convergeKeepsStartedWhileTasksRunning() {
        tasks.add(task(1, TaskStatusEnum.SUCCESS));
        tasks.add(task(2, TaskStatusEnum.IN_EXECUTION));
        ees.convergeEntryShortfall(event, 6, 2);
        assertEquals(ProjectEventStatusEnum.STARTED, event.getEventStatus());
        assertEquals(2, event.getTotalDevices());
    }

    @Test
    @DisplayName("R2 fillEntryShortfall：事件被暂停后立即停止重试")
    void fillStopsWhenPaused() {
        event.setEndTime(at(ees.now + 3_600_000));
        ees.supply = (e, n) -> {
            if (e.sleeps >= 2) event.setEventStatus(ProjectEventStatusEnum.PAUSED);
            return List.of();
        };
        List<String> r = ees.fillEntryShortfall(event, project, 5, 0, "RANDOM_DEVICE", null, EventTypeEnum.EVENT);
        assertTrue(r.isEmpty());
        assertTrue(ees.sleeps <= 3, "sleeps=" + ees.sleeps);
    }

    // ---------------------------------------------------------------- R24

    @Test
    @DisplayName("R24 恢复窗口：以恢复时刻为起点，长度=endTime-恢复时刻（旧：取事件原始 startTime，elapsed 很大）")
    void resumeWindowStartsFromResumeTime() {
        long now = 1_800_000_000L;
        EntryRhythmConfig r = new EntryRhythmConfig();
        r.setType(EntryRhythmEnum.LINEAR);
        DispatchEvent e = new DispatchEvent();
        e.setStartTime(LocalDateTime.ofEpochSecond(now - 1800, 0, java.time.ZoneOffset.UTC).atZone(java.time.ZoneOffset.UTC)
                .withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime());
        e.setEndTime(LocalDateTime.ofEpochSecond(now + 600, 0, java.time.ZoneOffset.UTC).atZone(java.time.ZoneOffset.UTC)
                .withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime());
        RhythmCalculator.Window old = EventExecutionService.resolveRhythmWindow(e, r, null);
        assertEquals(2400, old.totalDurationSec());
        RhythmCalculator.Window w = EventExecutionService.resolveRhythmWindow(e, r, now);
        assertEquals(now, w.localStartEpoch());
        assertEquals(600, w.totalDurationSec());
        // 剩余不足 60s 时至少 60s
        e.setEndTime(LocalDateTime.ofEpochSecond(now + 10, 0, java.time.ZoneOffset.UTC).atZone(java.time.ZoneOffset.UTC)
                .withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime());
        assertEquals(DispatchConstants.DEFAULT_ENTRY_DURATION_SECONDS, EventExecutionService.resolveRhythmWindow(e, r, now).totalDurationSec());
    }

    @Test
    @DisplayName("R24 恢复：剩余设备按已分配数扣减后以恢复时刻为窗口，不会一次性追赶（elapsed 从 0 起）")
    void resumedLinearDoesNotBurst() throws Exception {
        EntryRhythmConfig r = new EntryRhythmConfig();
        r.setType(EntryRhythmEnum.LINEAR);
        event.setStartTime(at(ees.now - 1_800_000));
        event.setEndTime(at(ees.now + 600_000));
        List<String> pool = new ArrayList<>(List.of("a", "b", "c", "d"));
        ees.supply = (e, n) -> {
            List<String> out = new ArrayList<>();
            while (out.size() < n && !pool.isEmpty()) out.add(pool.remove(0));
            return out;
        };
        // 剩余 4 台（总 6、已分配 2），窗口 600s：第一批应只有 0 台，之后按线性逐步下发
        assignWithRhythm(4, r, true);
        assertFalse(ees.askedCounts.isEmpty());
        assertTrue(ees.askedCounts.get(0) <= 1, "首批不应追赶: " + ees.askedCounts.get(0));
    }

    // ---------------------------------------------------------------- R4

    @Test
    @DisplayName("R4 线性离场：设备仍在执行(DEFERRED)不记为已离场，延后重试，到上限后放弃并释放（旧：一开始全部记入 exited，永不重试）")
    void linearExitRetriesDeferredDevices() {
        tasks.add(task(1, TaskStatusEnum.SUCCESS));
        tasks.add(task(2, TaskStatusEnum.IN_EXECUTION));
        ees.exitOutcomes.put("2", EventExecutionService.ExitOutcome.DEFERRED);
        EventExecutionService.LinearExitState st = new EventExecutionService.LinearExitState(List.of("1", "2"));

        // tick1：1 离场完成；2 延后
        ees.linearExitTick(event, st, 2);
        assertEquals(java.util.Set.of("1"), st.exited);
        assertEquals(1, st.queue.size(), "未离场设备仍在队列");
        assertFalse(st.exited.contains("2"));

        // 设备任务结束 -> 下个 tick 离场成功
        ees.exitOutcomes.put("2", EventExecutionService.ExitOutcome.DONE);
        tasks.set(1, task(2, TaskStatusEnum.SUCCESS));
        assertThrows(RuntimeException.class, () -> ees.linearExitTick(event, st, 2), "全部完成后终止调度");
        assertEquals(java.util.Set.of("1", "2"), st.exited);
        assertEquals(List.of("1", "2", "2"), ees.exitCalls);
    }

    @Test
    @DisplayName("R4 线性离场：重试到上限仍失败 -> 放弃(gaveUp)而不是记为已离场，且调度能终止")
    void linearExitGivesUpAfterMaxAttempts() {
        tasks.add(task(2, TaskStatusEnum.IN_EXECUTION));
        ees.exitOutcomes.put("2", EventExecutionService.ExitOutcome.DEFERRED);
        EventExecutionService.LinearExitState st = new EventExecutionService.LinearExitState(List.of("2"));
        for (int i = 1; i < DispatchConstants.EXIT_RETRY_MAX_ATTEMPTS; i++) {
            ees.linearExitTick(event, st, 1);
            assertEquals(1, st.queue.size());
        }
        assertThrows(RuntimeException.class, () -> ees.linearExitTick(event, st, 1));
        assertTrue(st.exited.isEmpty());
        assertEquals(java.util.Set.of("2"), st.gaveUp);
        assertEquals(DispatchConstants.EXIT_RETRY_MAX_ATTEMPTS, ees.exitCalls.size());
    }

    @Test
    @DisplayName("R4 线性离场：LC 脚本缺失(UNAVAILABLE)不重试、不记 exited，记为放弃")
    void linearExitUnavailableNotCountedAsExited() {
        tasks.add(task(3, TaskStatusEnum.SUCCESS));
        ees.exitOutcomes.put("3", EventExecutionService.ExitOutcome.UNAVAILABLE);
        EventExecutionService.LinearExitState st = new EventExecutionService.LinearExitState(List.of("3"));
        assertThrows(RuntimeException.class, () -> ees.linearExitTick(event, st, 1));
        assertTrue(st.exited.isEmpty());
        assertEquals(java.util.Set.of("3"), st.gaveUp);
        assertEquals(1, ees.exitCalls.size());
    }

    // ---------------------------------------------------------------- R4b 熔断不取消离场任务

    @Test
    @DisplayName("R4 isExitJobTask / isExitSystemTask：LC 类目或名称含「离场」判为离场任务")
    void exitTaskDetection() {
        DispatchJobTask lc = new DispatchJobTask();
        lc.setProgramCategory(cn.callfans.social.api.config.api.enums.MobileTaskCategory.LC);
        DispatchJobTask named = new DispatchJobTask();
        named.setTaskName("项目-离场");
        DispatchJobTask normal = new DispatchJobTask();
        normal.setTaskName("项目入场");
        assertTrue(EventExecutionService.isExitJobTask(lc));
        assertTrue(EventExecutionService.isExitJobTask(named));
        assertFalse(EventExecutionService.isExitJobTask(normal));
        cn.callfans.social.api.config.api.entities.SystemTask st = new cn.callfans.social.api.config.api.entities.SystemTask();
        st.setTitle("x-离场");
        assertTrue(EventExecutionService.isExitSystemTask(st));
    }

    @Test
    @DisplayName("R4 熔断取消任务：离场(LC)SystemTask 不被 cancelTask 取消，入场/内容任务照常取消（旧：全部取消）")
    void riskCancelSkipsExitTasks() throws Exception {
        cn.callfans.social.api.config.api.repository.SystemTaskRepository str = mock(cn.callfans.social.api.config.api.repository.SystemTaskRepository.class);
        IService<cn.callfans.social.api.config.api.entities.SystemTask> sts = mock(IService.class);
        lenient().when(str.getService()).thenReturn(sts);
        cn.callfans.social.api.config.api.entities.SystemTask normal = new cn.callfans.social.api.config.api.entities.SystemTask();
        normal.setId("N1");
        normal.setTitle("项目入场");
        normal.setDeviceId("11");
        cn.callfans.social.api.config.api.entities.SystemTask exit = new cn.callfans.social.api.config.api.entities.SystemTask();
        exit.setId("E1");
        exit.setTitle("项目-离场");
        exit.setProgramCategory(cn.callfans.social.api.config.api.enums.MobileTaskCategory.LC);
        exit.setDeviceId("12");
        lenient().when(sts.list(any(Wrapper.class))).thenReturn(List.of(normal, exit));
        set("systemTaskRepository", str);
        cn.callfans.social.api.config.api.service.ISystemTaskLogService logSvc = mock(cn.callfans.social.api.config.api.service.ISystemTaskLogService.class);
        set("systemTaskLogService", logSvc);
        set("eventExecutionExecutor", mock(org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor.class));
        set("riskControlExitSupport", mock(RiskControlExitSupport.class));
        set("dispatchDevicePoolRepository", mock(DispatchDevicePoolRepository.class));
        try {
            ees.cancelTasksForRiskControl(event, 100L);
        } catch (NullPointerException ignore) {
            // 收尾的长停设备恢复步骤依赖本测试未装配的仓库；取消循环已在其之前完成
        }
        org.mockito.ArgumentCaptor<cn.callfans.social.api.config.api.dto.task.TaskCancelDTO> cap =
                org.mockito.ArgumentCaptor.forClass(cn.callfans.social.api.config.api.dto.task.TaskCancelDTO.class);
        org.mockito.Mockito.verify(logSvc, org.mockito.Mockito.times(1)).cancelTask(cap.capture(), org.mockito.ArgumentMatchers.eq(true));
        assertEquals("N1", cap.getValue().getId());
    }

    @Test
    @DisplayName("R4 doPerformDeviceExit：LC 脚本缺失 → UNAVAILABLE 且不占用「已离场」去重位（旧：静默 return 但位已占，之后永远不会再尝试）")
    void exitWithoutLcFormIsNotMarkedDone() throws Exception {
        EventExecutionService real = new EventExecutionService();
        // 复用 ees 的仓库 mock
        for (String f : new String[]{"dispatchEventRepository", "jobTaskRepository", "eventStrategyRepository", "eventPublisher"}) {
            Field src = EventExecutionService.class.getDeclaredField(f);
            src.setAccessible(true);
            src.set(real, src.get(ees));
        }
        cn.callfans.social.api.config.api.repository.DispatchProjectRepository pr = mock(cn.callfans.social.api.config.api.repository.DispatchProjectRepository.class);
        IService<DispatchProject> ps = mock(IService.class);
        lenient().when(pr.getService()).thenReturn(ps);
        lenient().when(ps.getById(any(java.io.Serializable.class))).thenReturn(project);
        cn.callfans.social.api.config.api.repository.DynamicFormRepository fr = mock(cn.callfans.social.api.config.api.repository.DynamicFormRepository.class);
        IService<DynamicForm> fs = mock(IService.class);
        lenient().when(fr.getService()).thenReturn(fs);
        lenient().when(fs.list(any(Wrapper.class))).thenReturn(List.of()); // 无 LC 表单
        for (Object[] kv : new Object[][]{{"dispatchProjectRepository", pr}, {"dynamicFormRepository", fr}}) {
            Field f = EventExecutionService.class.getDeclaredField((String) kv[0]);
            f.setAccessible(true);
            f.set(real, kv[1]);
        }
        assertEquals(EventExecutionService.ExitOutcome.UNAVAILABLE, real.doPerformDeviceExit(7L, "11"));
        // 位未被占用：第二次仍然走到「LC 缺失」而不是被当作「已离场过」直接 DONE
        assertEquals(EventExecutionService.ExitOutcome.UNAVAILABLE, real.doPerformDeviceExit(7L, "11"));
    }

    @Test
    @DisplayName("R4 doPerformDeviceExit：设备仍有 IN_EXECUTION 任务 → DEFERRED 且释放去重位，可重试")
    void exitDeferredWhenExecuting() throws Exception {
        EventExecutionService real = new EventExecutionService();
        for (String f : new String[]{"dispatchEventRepository", "jobTaskRepository"}) {
            Field src = EventExecutionService.class.getDeclaredField(f);
            src.setAccessible(true);
            src.set(real, src.get(ees));
        }
        lenient().when(taskSvc.count(any(Wrapper.class))).thenReturn(1L);
        assertEquals(EventExecutionService.ExitOutcome.DEFERRED, real.doPerformDeviceExit(7L, "11"));
        assertEquals(EventExecutionService.ExitOutcome.DEFERRED, real.doPerformDeviceExit(7L, "11"));
    }
}
