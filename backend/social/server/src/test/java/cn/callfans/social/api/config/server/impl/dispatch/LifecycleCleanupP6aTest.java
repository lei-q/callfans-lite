package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.CronUtils;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventAddDTO;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventBatchUpdateDTO;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventDelDTO;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventUpdateDTO;
import cn.callfans.social.api.config.api.dto.dispatch.ProjectAllocateDTO;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.ValueOperations;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P6a（第一批）：事件 / 项目生命周期与清理的行为测试（B1 B2 B3 B5 B9 B10 B14 B15 B17）。
 * 用 {@link EventEditHarness} 的内存假库 + Mockito；XXL-Job 用 mock 校验 add/start/stop/remove 调用。
 */
@SuppressWarnings({"unchecked", "rawtypes"})
class LifecycleCleanupP6aTest {

    private EventEditHarness h;
    private LocalDateTime now;

    @BeforeEach
    void setUp() throws Exception {
        h = new EventEditHarness();
        now = LocalDateTime.now();
        // project repo（Core 里 start/continue/allocate 走 repo.getById）
        DispatchProjectRepository projectRepo = (DispatchProjectRepository) field("dispatchProjectRepository");
        when(projectRepo.getById(any(java.io.Serializable.class))).thenAnswer(inv -> h.project);
        // 事件 repo 的 list（start / pauseProjectAsync / continueProjectAsync 用 repo.list(wrapper)）
        when(h.eventRepo.list(any(Wrapper.class))).thenAnswer(inv -> new ArrayList<>(h.events.values()));
        // 缓存 repo（setLastActive）
        ValueOperations<String, Object> valueOps = mock(ValueOperations.class);
        when(h.redis.opsForValue()).thenReturn(valueOps);
    }

    private Object field(String name) throws Exception {
        Field f = DispatchCoreServiceImpl.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(h.core);
    }

    private <T> T mockField(String name, Class<T> type) throws Exception {
        return type.cast(field(name));
    }

    private static DispatchEventUpdateDTO upd(long id) {
        DispatchEventUpdateDTO d = new DispatchEventUpdateDTO();
        d.setEventId(String.valueOf(id));
        return d;
    }

    private DispatchEvent ev(long id, ProjectEventStatusEnum st, LocalDateTime start, Integer jobId) {
        return h.addEvent(id, st, start, start.plusHours(1), jobId, 3);
    }

    // ================================================================ B1

    @Test
    @DisplayName("B1·项目开始：CONFIGURING 期间新增的『开始时间在未来』事件 Job 被启动；已过期事件不启动；无 Job 的未来事件按 startTime 重建")
    void startStartsFutureEventJobs() {
        h.project.setProjectStatus(ProjectStatusEnum.CONFIGURING);
        ev(1, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(2), 55);
        ev(2, ProjectEventStatusEnum.NOT_STARTED, now.minusHours(5), 56).setEndTime(now.minusHours(4));
        ev(3, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(3), null);

        h.core.start("100");

        assertEquals(ProjectStatusEnum.EXECUTING, h.project.getProjectStatus());
        assertTrue(h.jobStarts.contains(55), "未来事件的旧 Job 必须启动（旧行为：continue 跳过，Job 永远停着）");
        assertTrue(!h.jobStarts.contains(56), "已过期事件不启动");
        assertEquals(1, h.jobAdds.size(), "无 Job 的未来事件按 startTime 重建");
        assertEquals(CronUtils.toCronExpression(now.plusHours(3)), h.jobAdds.get(0).getScheduleConf());
    }

    @Test
    @DisplayName("B1·开始时间已到且未过期的事件：维持原行为，启动 Job")
    void startStillStartsDueEventJobs() {
        h.project.setProjectStatus(ProjectStatusEnum.CONFIGURING);
        ev(1, ProjectEventStatusEnum.NOT_STARTED, now.minusMinutes(5), 55);
        h.core.start("100");
        assertEquals(List.of(55), h.jobStarts);
    }

    // ================================================================ B14

    @Test
    @DisplayName("B14·start 状态守卫：EXECUTING 重复调用幂等（不重置开始时间、不启动 Job）；PAUSED / FINISHED 抛业务异常；CONFIGURING 正常")
    void startStateGuard() {
        ev(1, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(2), 55);

        LocalDateTime t0 = now.minusMinutes(30);
        h.project.setProjectStatus(ProjectStatusEnum.EXECUTING);
        h.project.setExecutionStartTime(t0);
        h.core.start("100");
        assertEquals(t0, h.project.getExecutionStartTime());
        assertTrue(h.jobStarts.isEmpty());
        verify(h.projectSvc, never()).updateById(any());

        h.project.setProjectStatus(ProjectStatusEnum.PAUSED);
        BusinessException e1 = assertThrows(BusinessException.class, () -> h.core.start("100"));
        assertTrue(e1.getMessage().contains("start.paused.use.continue"));
        h.project.setProjectStatus(ProjectStatusEnum.FINISHED);
        BusinessException e2 = assertThrows(BusinessException.class, () -> h.core.start("100"));
        assertTrue(e2.getMessage().contains("start.finished"));
        assertTrue(h.jobStarts.isEmpty());

        h.project.setProjectStatus(ProjectStatusEnum.CONFIGURING);
        h.core.start("100");
        assertEquals(ProjectStatusEnum.EXECUTING, h.project.getProjectStatus());
        assertNotNull(h.project.getExecutionStartTime());
        assertEquals(List.of(55), h.jobStarts);
    }

    // ================================================================ B2

    @Test
    @DisplayName("B2·暂停后继续：未到点事件（PAUSED→NOT_STARTED）的 Job 被重新 start；Job 缺失则按 startTime 重建；不立即派单")
    void continueRestartsFutureEventJobs() throws Exception {
        ev(1, ProjectEventStatusEnum.PAUSED, now.plusHours(2), 55);
        ev(2, ProjectEventStatusEnum.PAUSED, now.plusHours(3), null);
        ev(3, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(4), 57);

        h.invokePrivate("continueProjectAsync", new Class<?>[]{String.class, LocalDateTime.class}, "100", now);

        assertEquals(ProjectEventStatusEnum.NOT_STARTED, h.events.get(1L).getEventStatus());
        assertEquals(ProjectEventStatusEnum.NOT_STARTED, h.events.get(2L).getEventStatus());
        assertTrue(h.jobStarts.contains(55));
        assertTrue(h.jobStarts.contains(57));
        assertEquals(1, h.jobAdds.size());
        assertEquals(CronUtils.toCronExpression(now.plusHours(3)), h.jobAdds.get(0).getScheduleConf());
        assertTrue(h.executedEvents.isEmpty(), "未到点事件不得立即派单");
    }

    // ================================================================ B3

    @Test
    @DisplayName("B3·updateEvent 改开始时间：库里 startTime = dto+2min，XXL-Job cron 与库里 startTime 同值（到点 executeEvent 不会因『startTime 在未来』被拒）")
    void updateCronMatchesStoredStartTime() {
        DispatchEvent e = ev(1, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(1), 55);
        DispatchEventUpdateDTO d = upd(1);
        LocalDateTime t = now.plusHours(3);
        d.setStartTime(t);
        h.core.updateEvent(d);
        assertEquals(t.plusMinutes(2), e.getStartTime());
        assertEquals(1, h.jobUpdates.size());
        assertEquals(CronUtils.toCronExpression(e.getStartTime()), h.jobUpdates.get(0).getScheduleConf());
    }

    @Test
    @DisplayName("B3·addEvent：事件 startTime 与 Job cron 一致（无 +2 分钟）")
    void addEventCronMatchesStartTime() {
        DispatchEventAddDTO a = new DispatchEventAddDTO();
        a.setProjectId("100");
        a.setEventName("new");
        a.setProgramId("prog-1");
        a.setStartTime(now.plusHours(1));
        a.setEndTime(now.plusHours(2));
        a.setExecuteCount(1);
        h.core.addEvent(a);
        DispatchEvent e = h.events.values().iterator().next();
        assertEquals(a.getStartTime(), e.getStartTime());
        assertEquals(CronUtils.toCronExpression(e.getStartTime()), h.jobAdds.get(0).getScheduleConf());
    }

    // ================================================================ B4 见 DeviceAssignmentDecisionsTest

    // ================================================================ B5

    @Test
    @DisplayName("B5·deleteEvent（执行中事件）：任务经批量取消（含 RPA）、评论记录 CANCEL、内容节奏计划取消、Job 先 stop 后 remove、话题表清理，再删除事件")
    void deleteEventFullCleanup() throws Exception {
        DispatchEvent e = ev(1, ProjectEventStatusEnum.STARTED, now.minusMinutes(5), 55);
        DispatchJobTask t1 = h.addTask(1, 11, "t1");
        t1.setId(901L);
        t1.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
        t1.setRpaJobId("rpa-1");
        DispatchJobTask t2 = h.addTask(1, 12, "t2");
        t2.setId(902L);
        t2.setTaskStatus(TaskStatusEnum.IN_QUEUE);

        DispatchEventDelDTO dto = new DispatchEventDelDTO();
        dto.setEventId("1");
        h.core.deleteEvent(dto);

        DispatchJobTaskWriter writer = mockField("jobTaskWriter", DispatchJobTaskWriter.class);
        ArgumentCaptor<List<Long>> ids = ArgumentCaptor.forClass(List.class);
        verify(writer).batchCancelByIds(ids.capture(), any(LocalDateTime.class));
        assertTrue(ids.getValue().containsAll(List.of(901L, 902L)));
        EventTaskShutdownHelper shut = mockField("eventTaskShutdownHelper", EventTaskShutdownHelper.class);
        verify(shut).cancelRpaJobsByIdsThrottled(anyList(), any(), eq("100"), eq("事件删除"));
        verify(mockField("dispatchCommentRecordStateService",
                DispatchCommentRecordStateService.class))
                .flushEvent(1L, CommentRecordStatusEnum.CANCEL);
        verify(h.contentScheduleService).cancelForEvent(1L);
        assertEquals(List.of(55), h.jobStops);
        verify(h.jobService).remove(55);
        assertTrue(h.removes.stream().anyMatch(r -> r.startsWith("topic|")));
        assertTrue(h.removes.stream().anyMatch(r -> r.startsWith("topicDevice|")));
        assertTrue(h.removes.stream().anyMatch(r -> r.startsWith("binding|")));
        verify(h.eventSvc).removeById(e);
    }

    @Test
    @DisplayName("B5·deleteEvent（已完成事件）：不重复走任务收尾 / 评论记录刷 CANCEL，但仍取消内容计划、remove Job、删除")
    void deleteFinishedEventSkipsShutdown() throws Exception {
        ev(1, ProjectEventStatusEnum.FINISHED, now.minusHours(2), 55);
        DispatchEventDelDTO dto = new DispatchEventDelDTO();
        dto.setEventId("1");
        h.core.deleteEvent(dto);
        verify(mockField("jobTaskWriter", DispatchJobTaskWriter.class), never()).batchCancelByIds(any(), any());
        verify(mockField("dispatchCommentRecordStateService",
                DispatchCommentRecordStateService.class), never())
                .flushEvent(any(), any());
        verify(h.contentScheduleService).cancelForEvent(1L);
        verify(h.jobService).remove(55);
    }

    @Test
    @DisplayName("B5·clearEvent：对每个事件执行收尾；单个事件收尾失败不影响其余，全部事件仍被删除")
    void clearEventRunsPerEventAndToleratesFailure() throws Exception {
        ev(1, ProjectEventStatusEnum.STARTED, now.minusMinutes(5), 55);
        ev(2, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(1), 56);
        var comment = mockField("dispatchCommentRecordStateService",
                DispatchCommentRecordStateService.class);
        doThrow(new IllegalStateException("boom")).when(comment).flushEvent(eq(1L), any());

        h.core.clearEvent("100");

        verify(h.contentScheduleService).cancelForEvent(1L);
        verify(h.contentScheduleService).cancelForEvent(2L);
        verify(h.jobService).remove(55);
        verify(h.jobService).remove(56);
        ArgumentCaptor<Collection> removed = ArgumentCaptor.forClass(Collection.class);
        verify(h.eventSvc).removeBatchByIds(removed.capture());
        assertEquals(2, removed.getValue().size());
        assertTrue(h.removes.stream().anyMatch(r -> r.startsWith("topic|")));
    }

    // ================================================================ B9

    @Test
    @DisplayName("B9·allocate 去重：已在项目设备池里的设备不再重复插入；入参内重复也只插一次")
    void allocateDedupes() throws Exception {
        h.poolDeviceIds.add("21");   // 21 已在池里
        IMobileDeviceService mobile = mockField("mobileDeviceService", IMobileDeviceService.class);
        List<MobileDevice> devices = new ArrayList<>();
        for (long id : new long[]{22, 23}) {
            MobileDevice m = new MobileDevice();
            m.setId(id);
            m.setDeviceIp("1.1.1." + id);
            devices.add(m);
        }
        when(mobile.listByDeviceIds(anyList())).thenReturn(devices);

        ProjectAllocateDTO dto = new ProjectAllocateDTO();
        dto.setProjectId("100");
        dto.setDeviceIds(List.of("21", "22", "22", "23"));
        h.core.allocate(dto);

        ArgumentCaptor<List<String>> asked = ArgumentCaptor.forClass(List.class);
        verify(mobile).listByDeviceIds(asked.capture());
        assertEquals(List.of("22", "23"), asked.getValue());
        ArgumentCaptor<Collection> saved = ArgumentCaptor.forClass(Collection.class);
        verify(h.poolSvc).saveBatch(saved.capture());
        List<String> savedIds = ((Collection<DispatchDevicePool>) saved.getValue()).stream()
                .map(DispatchDevicePool::getDeviceId).toList();
        assertEquals(List.of("22", "23"), savedIds);
    }

    @Test
    @DisplayName("B9·allocate 全部已存在：不查设备、不插入")
    void allocateAllExisting() throws Exception {
        h.poolDeviceIds.addAll(List.of("21", "22"));
        IMobileDeviceService mobile = mockField("mobileDeviceService", IMobileDeviceService.class);
        ProjectAllocateDTO dto = new ProjectAllocateDTO();
        dto.setProjectId("100");
        dto.setDeviceIds(List.of("21", "22"));
        h.core.allocate(dto);
        verify(mobile, never()).listByDeviceIds(any());
        verify(h.poolSvc, never()).saveBatch(any(Collection.class));
    }

    // ================================================================ B10

    @Test
    @DisplayName("B10·TerminationEvent 终态事件幂等：FINISHED / CANCELLED / FAILED 不被改写，不停 Job、不取消任务")
    void terminationIdempotentOnTerminalEvents() throws Exception {
        for (ProjectEventStatusEnum st : List.of(ProjectEventStatusEnum.FINISHED, ProjectEventStatusEnum.CANCELLED,
                ProjectEventStatusEnum.FAILED)) {
            setUp();
            DispatchEvent e = ev(1, st, now.minusHours(2), 55);
            h.core.TerminationEvent("1");
            assertEquals(st, e.getEventStatus());
            assertTrue(h.jobStops.isEmpty());
            verify(h.eventSvc, never()).updateById(any(DispatchEvent.class));
            verify(mockField("jobTaskWriter", DispatchJobTaskWriter.class), never()).batchCancelByIds(any(), any());
        }
    }

    @Test
    @DisplayName("B10·TerminationEvent 进行中事件：置 CANCELLED；取消范围含 IN_QUEUE；停 Job；RPA 取消；评论记录 CANCEL；取消内容计划；触发离场（异步提交）")
    void terminationFullShutdown() throws Exception {
        DispatchEvent e = ev(1, ProjectEventStatusEnum.STARTED, now.minusMinutes(5), 55);
        DispatchJobTask q = h.addTask(1, 11, "queued");
        q.setId(910L);
        q.setTaskStatus(TaskStatusEnum.IN_QUEUE);
        q.setRpaJobId("rpa-q");

        h.core.TerminationEvent("1");

        assertEquals(ProjectEventStatusEnum.CANCELLED, e.getEventStatus());
        DispatchJobTaskWriter writer = mockField("jobTaskWriter", DispatchJobTaskWriter.class);
        ArgumentCaptor<List<Long>> ids = ArgumentCaptor.forClass(List.class);
        verify(writer).batchCancelByIds(ids.capture(), any(LocalDateTime.class));
        assertTrue(ids.getValue().contains(910L), "IN_QUEUE 任务也要被取消");
        assertEquals(List.of(55), h.jobStops);
        verify(mockField("eventTaskShutdownHelper", EventTaskShutdownHelper.class))
                .cancelRpaJobsByIdsThrottled(anyList(), any(), eq("100"), eq("事件终止"));
        verify(mockField("dispatchCommentRecordStateService",
                DispatchCommentRecordStateService.class))
                .flushEvent(1L, CommentRecordStatusEnum.CANCEL);
        verify(h.contentScheduleService).cancelForEvent(1L);
        verify(mockField("eventExecutionExecutor",
                org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor.class)).execute(any(Runnable.class));
        assertEquals(1, h.changedEvents().size());
    }

    // ================================================================ B15

    @Test
    @DisplayName("B15·batchUpdateEvent 对 STARTED / PAUSED 事件放行（走 updateEvent 语义，已执行设备时拆分）；终态事件跳过并在返回消息里列出 id")
    void batchAllowsRunningAndReportsTerminal() {
        DispatchEvent started = ev(1, ProjectEventStatusEnum.STARTED, now.minusMinutes(10), 55);
        h.addBinding(1, 11);
        h.addBinding(1, 12);
        h.addTask(1, 11, "t1");
        DispatchEvent paused = ev(2, ProjectEventStatusEnum.PAUSED, now.plusHours(1), 56);
        DispatchEvent finished = ev(3, ProjectEventStatusEnum.FINISHED, now.minusHours(3), 57);
        DispatchEvent notStarted = ev(4, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(1), 58);

        DispatchEventUpdateDTO d1 = upd(1);
        d1.setEventName("A");
        d1.setTotalDevices(5);   // 已执行设备 1 台 → 触发 shrinkAndSplit
        DispatchEventUpdateDTO d2 = upd(2);
        d2.setEventName("B");
        DispatchEventUpdateDTO d3 = upd(3);
        d3.setEventName("C");
        DispatchEventUpdateDTO d4 = upd(4);
        d4.setEventName("D");
        DispatchEventBatchUpdateDTO b = new DispatchEventBatchUpdateDTO();
        b.setProjectId("100");
        b.setEvents(new ArrayList<>(List.of(d1, d2, d3, d4)));

        String msg = h.core.batchUpdateEvent(b);

        assertEquals("A", started.getEventName());
        assertEquals("B", paused.getEventName());
        assertEquals("evt-3", finished.getEventName());
        assertEquals("D", notStarted.getEventName());
        assertNotNull(msg);
        assertTrue(msg.contains("3"));
        // STARTED 事件已有已执行设备：沿用 updateEvent 的拆分语义（原事件收缩 + remove Job + 新增拆分事件）
        assertEquals(1, started.getTotalDevices());
        assertNull(started.getJobId());
        verify(h.jobService).remove(55);
        assertEquals(5, h.events.size());   // 4 + 1 拆分事件
    }

    @Test
    @DisplayName("B15·batchUpdateEvent 无终态被跳过时返回 null")
    void batchNoSkipReturnsNull() {
        ev(4, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(1), 58);
        DispatchEventUpdateDTO d = upd(4);
        d.setEventName("D");
        DispatchEventBatchUpdateDTO b = new DispatchEventBatchUpdateDTO();
        b.setProjectId("100");
        b.setEvents(new ArrayList<>(List.of(d)));
        assertNull(h.core.batchUpdateEvent(b));
    }

    // ================================================================ B17

    @Test
    @DisplayName("B17·executeEvent 项目非 EXECUTING 不派单（EventExecutionService）")
    void executeEventSkipsWhenProjectNotExecuting() throws Exception {
        var svc = new EventExecutionService();
        var eventRepo = mock(cn.callfans.social.api.config.api.repository.DispatchEventRepository.class);
        var projectRepo = mock(DispatchProjectRepository.class);
        var eventSvc = mock(com.baomidou.mybatisplus.extension.service.IService.class);
        var projectSvc = mock(com.baomidou.mybatisplus.extension.service.IService.class);
        when(eventRepo.getService()).thenReturn(eventSvc);
        when(projectRepo.getService()).thenReturn(projectSvc);
        DispatchEvent e = new DispatchEvent();
        e.setId(1L);
        e.setProjectId(100L);
        e.setEventStatus(ProjectEventStatusEnum.NOT_STARTED);
        e.setStartTime(now.minusMinutes(1));
        e.setProgramId("1");
        when(eventSvc.getById(any(java.io.Serializable.class))).thenReturn(e);
        h.project.setProjectStatus(ProjectStatusEnum.PAUSED);
        when(projectSvc.getById(any(java.io.Serializable.class))).thenReturn(h.project);
        Field f1 = EventExecutionService.class.getDeclaredField("dispatchEventRepository");
        f1.setAccessible(true);
        f1.set(svc, eventRepo);
        Field f2 = EventExecutionService.class.getDeclaredField("dispatchProjectRepository");
        f2.setAccessible(true);
        f2.set(svc, projectRepo);

        svc.executeEvent(1L, cn.callfans.social.api.config.api.enums.EventTypeEnum.EVENT);

        assertEquals(ProjectEventStatusEnum.NOT_STARTED, e.getEventStatus());
        verify(eventSvc, never()).updateById(any());
    }

    @Test
    @DisplayName("B17·refreshRunCount：设备池行批量查询（不再每设备一次 getOne）")
    void refreshRunCountBatchQuery() throws Exception {
        h.poolDeviceIds.addAll(List.of("11", "12"));
        DispatchJobTask t1 = h.addTask(1, 11, "a");
        t1.setProjectId(100L);
        DispatchJobTask t2 = h.addTask(1, 11, "b");
        t2.setProjectId(100L);
        DispatchJobTask t3 = h.addTask(1, 12, "c");
        t3.setProjectId(100L);
        // harness 的 taskSvc.list 按 eventId 命中；这里项目维度查询直接返回全部任务
        when(h.taskSvc.list(any(Wrapper.class))).thenAnswer(inv -> new ArrayList<>(h.tasks));

        var dto = new cn.callfans.social.api.config.api.dto.dispatch.ProjectRefreshDTO();
        dto.setProjectId("100");
        String total = h.core.refreshRunCount(dto);

        assertEquals("3", total);
        verify(h.poolSvc, never()).getOne(any(Wrapper.class));
        verify(h.poolSvc, times(2)).updateById(any(DispatchDevicePool.class));
    }
}
