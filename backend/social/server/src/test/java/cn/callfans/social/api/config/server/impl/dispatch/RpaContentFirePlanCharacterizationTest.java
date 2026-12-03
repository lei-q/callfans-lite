package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.dto.dispatch.FirePlan;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchEventDevice;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.CommentRecordStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventDeviceRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskLogRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.DispatchTopicRepository;
import cn.callfans.social.api.config.api.repository.EventStrategyRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskLogRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskRepository;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.callfans.social.api.config.server.event.DispatchCommentRecordEvent;
import cn.callfans.social.api.config.server.producer.SystemTaskProducer;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import java.io.Serializable;
import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * RpaExecutionService.executeContentFirePlan 关键分支特征测试（第 3 阶段改动前基线）：
 * 风控拦截 / 设备优先级 / permit 失败回滚 / 发送失败 / 孤儿任务重建 / 成功后的事件发布。
 */
class RpaContentFirePlanCharacterizationTest {

    static {
        org.apache.ibatis.builder.MapperBuilderAssistant a = new org.apache.ibatis.builder.MapperBuilderAssistant(
                new com.baomidou.mybatisplus.core.MybatisConfiguration(), "fake-fire");
        for (Class<?> c : new Class<?>[]{DispatchDevicePool.class, DispatchJobTask.class,
                DispatchEventDevice.class, EventStrategy.class, cn.callfans.social.api.config.api.entities.DispatchTopic.class}) {
            if (com.baomidou.mybatisplus.core.metadata.TableInfoHelper.getTableInfo(c) == null) {
                com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(a, c);
            }
        }
    }

    private RpaExecutionService rpa;
    private DispatchJobTaskRepository jobRepo;
    private IService<DispatchJobTask> jobSvc;
    private IService<DispatchDevicePool> poolSvc;
    private IService<EventStrategy> strategySvc;
    private IService<DispatchEventDevice> eventDeviceSvc;
    private SystemTaskProducer producer;
    private DeviceStatusService deviceStatusService;
    private ApplicationEventPublisher publisher;
    private IDynamicFormService formService;
    private SystemTaskRepository stRepo;
    private SystemTaskLogRepository stLogRepo;
    private final List<DispatchJobTask> saved = new ArrayList<>();
    private final List<DispatchDevicePool> pools = new ArrayList<>();

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() throws Exception {
        rpa = new RpaExecutionService();
        jobRepo = mock(DispatchJobTaskRepository.class);
        DispatchJobTaskWriter writer = new DispatchJobTaskWriter();
        set(writer, "dispatchJobTaskRepository", jobRepo);
        set(writer, "dispatchJobTaskLogRepository", mock(DispatchJobTaskLogRepository.class));

        DispatchDevicePoolRepository poolRepo = mock(DispatchDevicePoolRepository.class);
        EventStrategyRepository strategyRepo = mock(EventStrategyRepository.class);
        DispatchEventDeviceRepository eventDeviceRepo = mock(DispatchEventDeviceRepository.class);
        DispatchTopicRepository topicRepo = mock(DispatchTopicRepository.class);
        producer = mock(SystemTaskProducer.class);
        deviceStatusService = mock(DeviceStatusService.class);
        publisher = mock(ApplicationEventPublisher.class);
        formService = mock(IDynamicFormService.class);

        stRepo = mock(SystemTaskRepository.class);
        stLogRepo = mock(SystemTaskLogRepository.class);
        SystemTaskDispatchWriter stWriter = new SystemTaskDispatchWriter();
        set(stWriter, "systemTaskRepository", stRepo);
        set(stWriter, "systemTaskLogRepository", stLogRepo);
        lenient().doAnswer(inv -> {
            cn.callfans.social.api.config.api.entities.SystemTask t = inv.getArgument(0);
            if (t.getId() == null) t.setId(Long.toString(System.nanoTime()));
            return 1;
        }).when(stRepo).save(any());
        lenient().doAnswer(inv -> {
            cn.callfans.social.api.config.api.entities.SystemTaskLog l = inv.getArgument(0);
            if (l.getId() == null) l.setId(Long.toString(System.nanoTime()));
            return 1;
        }).when(stLogRepo).save(any());

        jobSvc = mock(IService.class);
        poolSvc = mock(IService.class);
        strategySvc = mock(IService.class);
        eventDeviceSvc = mock(IService.class);
        IService<Object> topicSvc = mock(IService.class);
        lenient().when(jobRepo.getService()).thenReturn(jobSvc);
        lenient().when(poolRepo.getService()).thenReturn(poolSvc);
        lenient().when(strategyRepo.getService()).thenReturn(strategySvc);
        lenient().when(eventDeviceRepo.getService()).thenReturn(eventDeviceSvc);
        lenient().when(topicRepo.getService()).thenReturn((IService) topicSvc);
        lenient().when(topicSvc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        lenient().when(eventDeviceSvc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        lenient().when(strategySvc.getOne(any(Wrapper.class))).thenReturn(null);
        lenient().when(jobSvc.getOne(any(Wrapper.class))).thenReturn(null);
        lenient().when(poolSvc.update(any(Wrapper.class))).thenReturn(true);
        lenient().when(poolSvc.list(any(Wrapper.class))).thenAnswer(inv -> new ArrayList<>(pools));
        // 按 wrapper 参数里出现的设备 id 返回对应设备池行（模拟 eq(deviceId, x)）
        lenient().when(poolSvc.getOne(any(Wrapper.class))).thenAnswer(inv -> {
            AbstractWrapper<?, ?, ?> w = inv.getArgument(0);
            w.getSqlSegment(); // 参数是惰性登记的，先渲染 SQL 片段
            Map<String, Object> params = w.getParamNameValuePairs();
            return pools.stream()
                    .filter(p -> params.values().stream().anyMatch(v -> p.getDeviceId().equals(String.valueOf(v))))
                    .findFirst().orElse(null);
        });
        lenient().when(jobRepo.save(any())).thenAnswer(inv -> {
            DispatchJobTask t = inv.getArgument(0);
            if (t.getId() == null) t.setId(1000L + saved.size());
            saved.add(t);
            return 1;
        });
        lenient().when(jobSvc.getById(any(Serializable.class))).thenAnswer(inv ->
                saved.stream().filter(t -> t.getId().equals(inv.getArgument(0))).findFirst().orElse(null));

        DynamicForm form = new DynamicForm();
        form.setId(100L);
        form.setScriptId("script-1");
        form.setProgramName("p");
        lenient().when(formService.getById(any())).thenReturn(form);

        set(rpa, "dispatchJobTaskRepository", jobRepo);
        set(rpa, "jobTaskWriter", writer);
        set(rpa, "dispatchDevicePoolRepository", poolRepo);
        set(rpa, "dispatchTopicRepository", topicRepo);
        set(rpa, "dispatchEventDeviceRepository", eventDeviceRepo);
        set(rpa, "eventStrategyRepository", strategyRepo);
        set(rpa, "systemTaskProducer", producer);
        set(rpa, "systemTaskWriter", stWriter);
        set(rpa, "dynamicFormService", formService);
        set(rpa, "objectMapper", new ObjectMapper());
        set(rpa, "eventPublisher", publisher);
        set(rpa, "deviceStatusService", deviceStatusService);
        set(rpa, "cloudDeviceRpaAddressResolver",
                mock(cn.callfans.mobile.server.impl.device.cloud.CloudDeviceRpaAddressResolver.class));
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private void addPool(String deviceId) {
        DispatchDevicePool p = new DispatchDevicePool();
        p.setProjectId(100L);
        p.setDeviceId(deviceId);
        p.setDeviceIp("10.0.0." + deviceId);
        p.setAccountId("55");
        p.setAccountName("acc-" + deviceId);
        pools.add(p);
    }

    private DispatchEvent event() {
        DispatchEvent e = new DispatchEvent();
        e.setId(10L);
        e.setProjectId(100L);
        e.setProgramId("100");
        e.setEventName("evt");
        e.setTotalDevices(2);
        return e;
    }

    private DispatchProject project() {
        DispatchProject p = new DispatchProject();
        p.setId(100L);
        p.setAppId("1");
        p.setAppName("app");
        p.setProjectName("proj");
        return p;
    }

    private FirePlan plan(String deviceId) {
        return FirePlan.builder().deviceId(deviceId).deviceIp("1.1.1.1").topicId("tp").topicName("话题A")
                .dispatchContent("hello").delaySeconds(0).build();
    }

    private String sentDeviceId() {
        ArgumentCaptor<String> dev = ArgumentCaptor.forClass(String.class);
        verify(producer, times(1)).sendTaskMessage(any(), any(), any(), dev.capture(), any(), any(), any(), any());
        return dev.getValue();
    }

    // ----------------------------------------------------------------------

    @Test
    @DisplayName("入参为空 / RPA 流程 ID 为空：直接返回 null，不建任务")
    void nullArgsAndBlankScript() {
        assertNull(rpa.executeContentFirePlan(null, project(), plan("1")));
        assertNull(rpa.executeContentFirePlan(event(), null, plan("1")));
        assertNull(rpa.executeContentFirePlan(event(), project(), null));
        DynamicForm blank = new DynamicForm();
        blank.setId(100L);
        lenient().when(formService.getById(any())).thenReturn(blank);
        addPool("1");
        assertNull(rpa.executeContentFirePlan(event(), project(), plan("1")));
        verify(jobRepo, never()).save(any());
        verify(producer, never()).sendTaskMessage(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("风控拦截：失败数/期望数 达到阈值 -> 返回 null，不建任务、不发消息")
    void riskBlocked() {
        addPool("1");
        EventStrategy risk = new EventStrategy();
        risk.setEventId(10L);
        risk.setFailureCount(2);   // 分母 = totalDevices(2) -> 100%
        risk.setContent(new java.util.HashMap<>());
        lenient().when(strategySvc.getOne(any(Wrapper.class))).thenReturn(risk);
        assertNull(rpa.executeContentFirePlan(event(), project(), plan("1")));
        verify(jobRepo, never()).save(any());
        verify(producer, never()).sendTaskMessage(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("成功：建 IN_EXECUTION 任务、发消息、operation_num+1、发布 SEND 评论记录事件(带 jobTaskId) 与事件变更事件")
    void happyPath() {
        addPool("1");
        Long id = rpa.executeContentFirePlan(event(), project(), plan("1"));
        assertNotNull(id);
        assertEquals(1, saved.size());
        DispatchJobTask t = saved.get(0);
        assertEquals(TaskStatusEnum.IN_EXECUTION, t.getTaskStatus());
        assertEquals(Long.valueOf(1L), t.getDeviceId());
        assertEquals(Long.valueOf(10L), t.getEventId());
        assertEquals("1", sentDeviceId());
        verify(poolSvc, times(1)).update(any(Wrapper.class));

        ArgumentCaptor<Object> published = ArgumentCaptor.forClass(Object.class);
        verify(publisher, times(2)).publishEvent(published.capture());
        DispatchCommentRecordEvent rec = published.getAllValues().stream()
                .filter(DispatchCommentRecordEvent.class::isInstance).map(DispatchCommentRecordEvent.class::cast)
                .findFirst().orElseThrow();
        assertEquals(CommentRecordStatusEnum.SEND, rec.getStatus());
        assertEquals(id, rec.getJobTaskId());
        assertEquals("hello", rec.getCommentContent());
        assertEquals("话题A", rec.getTopicName());
        assertEquals(Long.valueOf(1L), rec.getDeviceId());
        assertEquals(Long.valueOf(55L), rec.getAccountId());
        assertTrue(published.getAllValues().stream().anyMatch(DispatchEventChangedEvent.class::isInstance));
    }

    @Test
    @DisplayName("设备优先级 1：firePlan 指定设备存在于项目池 -> 用该设备")
    void devicePriorityFirePlan() {
        addPool("1");
        addPool("2");
        rpa.executeContentFirePlan(event(), project(), plan("2"));
        assertEquals("2", sentDeviceId());
    }

    @Test
    @DisplayName("设备优先级 2：指定设备不在池里 -> 事件绑定表里的设备")
    void devicePriorityEventBinding() {
        addPool("1");
        addPool("3");
        DispatchEventDevice b = new DispatchEventDevice();
        b.setEventId(10L);
        b.setProjectId(100L);
        b.setDeviceId(3L);
        lenient().when(eventDeviceSvc.list(any(Wrapper.class))).thenReturn(List.of(b));
        rpa.executeContentFirePlan(event(), project(), plan("9"));
        assertEquals("3", sentDeviceId());
    }

    @Test
    @DisplayName("设备优先级 3：都没命中 -> 项目设备池随机（单设备时确定）；池为空 -> 返回 null 不发")
    void devicePriorityProjectPool() {
        addPool("7");
        rpa.executeContentFirePlan(event(), project(), plan("9"));
        assertEquals("7", sentDeviceId());
    }

    @Test
    @DisplayName("找不到任何设备：返回 null，不建任务")
    void noDeviceAvailable() {
        assertNull(rpa.executeContentFirePlan(event(), project(), plan("9")));
        verify(jobRepo, never()).save(any());
        verify(producer, never()).sendTaskMessage(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("permit 拿不到：删除刚建的任务行、释放设备回 IDLE（settleAfterTask）、不发消息、不加 operation_num、返回 null")
    void permitFailureRollsBack() throws Exception {
        addPool("1");
        Field f = RpaExecutionService.class.getDeclaredField("dispatchPermits");
        f.setAccessible(true);
        ((java.util.concurrent.Semaphore) f.get(rpa)).acquireUninterruptibly(80);

        assertNull(rpa.executeContentFirePlan(event(), project(), plan("1")));

        verify(jobRepo, times(1)).delById(saved.get(0).getId());
        verify(deviceStatusService, times(1)).settleAfterTask(eq(100L), eq("1"), anyLong(), anyBoolean(), any());
        verify(producer, never()).sendTaskMessage(any(), any(), any(), any(), any(), any(), any(), any());
        verify(poolSvc, never()).update(any(Wrapper.class));
    }

    // ★ 有意修改（第 3 阶段 bug 1）：
    //   旧期望：发送抛异常 -> 任务行不删、设备不释放、SystemTaskLog 不动（卡死）
    //   新期望：发送抛异常 -> 与 permit 失败同一套回滚（删任务行 + 释放设备 + 日志标 FAIL 带原因），返回 null
    //   原因：用户确认「发送异常不回滚」是缺陷，会让 DispatchJobTask 永久 IN_EXECUTION、设备卡 ACTIVE。
    @Test
    @DisplayName("发送抛异常：回滚——删任务行、释放设备、SystemTask/Log 标 FAIL 并写原因、不加 operation_num、不发布评论记录、返回 null、permit 已归还")
    void sendFailureRollsBack() throws Exception {
        addPool("1");
        lenient().doThrow(new RuntimeException("boom")).when(producer)
                .sendTaskMessage(any(), any(), any(), any(), any(), any(), any(), any());
        assertNull(rpa.executeContentFirePlan(event(), project(), plan("1")));

        verify(jobRepo, times(1)).delById(saved.get(0).getId());
        verify(deviceStatusService, times(1)).settleAfterTask(eq(100L), eq("1"), anyLong(), anyBoolean(), any());
        verify(poolSvc, never()).update(any(Wrapper.class));
        // SystemTaskLog -> FAIL + fail_reason + endTime
        ArgumentCaptor<cn.callfans.social.api.config.api.entities.SystemTaskLog> logCap =
                ArgumentCaptor.forClass(cn.callfans.social.api.config.api.entities.SystemTaskLog.class);
        verify(stLogRepo, times(1)).updateById(logCap.capture());
        assertEquals(TaskStatusEnum.FAIL, logCap.getValue().getTaskStatus());
        assertEquals("内容策略下发消息失败", logCap.getValue().getFailReason());
        assertNotNull(logCap.getValue().getEndTime());
        // SystemTask -> FAIL
        ArgumentCaptor<cn.callfans.social.api.config.api.entities.SystemTask> taskCap =
                ArgumentCaptor.forClass(cn.callfans.social.api.config.api.entities.SystemTask.class);
        verify(stRepo, times(1)).updateById(taskCap.capture());
        assertEquals(TaskStatusEnum.FAIL, taskCap.getValue().getTaskStatus());
        // SEND 评论记录在成功返回后才发布，失败时不应发布
        verify(publisher, never()).publishEvent(any(DispatchCommentRecordEvent.class));
        // permit 已归还
        assertEquals(80, permits().availablePermits());
    }

    @Test
    @DisplayName("发送抛异常且回滚过程自身也抛异常：不外抛，各步骤独立执行，permit 仍归还")
    void sendFailureRollbackItselfThrows() throws Exception {
        addPool("1");
        lenient().doThrow(new RuntimeException("boom")).when(producer)
                .sendTaskMessage(any(), any(), any(), any(), any(), any(), any(), any());
        lenient().doThrow(new RuntimeException("db down")).when(jobRepo).delById(any(Long.class));
        lenient().doThrow(new RuntimeException("db down")).when(deviceStatusService)
                .settleAfterTask(any(), any(), anyLong(), anyBoolean(), any());
        lenient().doThrow(new RuntimeException("db down")).when(stLogRepo)
                .updateById(any(cn.callfans.social.api.config.api.entities.SystemTaskLog.class));

        assertNull(rpa.executeContentFirePlan(event(), project(), plan("1")));

        // 前一步失败不阻断后一步
        verify(deviceStatusService, times(1)).settleAfterTask(eq(100L), eq("1"), anyLong(), anyBoolean(), any());
        verify(stLogRepo, times(1)).updateById(any(cn.callfans.social.api.config.api.entities.SystemTaskLog.class));
        assertEquals(80, permits().availablePermits());
    }

    @Test
    @DisplayName("permit 拿不到：沿用原行为，不动 SystemTask/Log（消息未发出）")
    void permitFailureLeavesSystemTaskUntouched() throws Exception {
        addPool("1");
        permits().acquireUninterruptibly(80);
        assertNull(rpa.executeContentFirePlan(event(), project(), plan("1")));
        verify(stLogRepo, never()).updateById(any(cn.callfans.social.api.config.api.entities.SystemTaskLog.class));
        verify(stRepo, never()).updateById(any(cn.callfans.social.api.config.api.entities.SystemTask.class));
    }

    private java.util.concurrent.Semaphore permits() throws Exception {
        Field f = RpaExecutionService.class.getDeclaredField("dispatchPermits");
        f.setAccessible(true);
        return (java.util.concurrent.Semaphore) f.get(rpa);
    }

    @Test
    @DisplayName("陈旧孤儿任务：查到的 IN_EXECUTION 旧任务被置 CANCEL(带 finishTime) 后另建一条新任务")
    void staleOrphanRebuilt() {
        addPool("1");
        DispatchJobTask stale = new DispatchJobTask();
        stale.setId(77L);
        stale.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
        stale.setTriggerTime(LocalDateTime.now().minusMinutes(30));
        lenient().when(jobSvc.getOne(any(Wrapper.class))).thenReturn(stale);

        Long id = rpa.executeContentFirePlan(event(), project(), plan("1"));

        assertNotNull(id);
        assertTrue(!id.equals(77L));
        assertEquals(TaskStatusEnum.CANCEL, stale.getTaskStatus());
        assertNotNull(stale.getFinishTime());
        verify(jobRepo, times(1)).updateById(stale);
        assertEquals(1, saved.size());
        assertEquals(TaskStatusEnum.IN_EXECUTION, saved.get(0).getTaskStatus());
    }

    @Test
    @DisplayName("孤儿查询只看超过 5 分钟前触发的 IN_EXECUTION 任务（常量 5 分钟）")
    void staleThresholdConstant() {
        assertEquals(5L, DispatchConstants.STALE_ORPHAN_THRESHOLD_MINUTES);
    }
}
