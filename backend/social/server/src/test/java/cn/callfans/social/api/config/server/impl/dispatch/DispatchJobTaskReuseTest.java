package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventDeviceRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskLogRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.repository.DispatchTopicRepository;
import cn.callfans.social.api.config.api.repository.EventStrategyRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskLogRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskRepository;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.content.ContentScheduleService;
import cn.callfans.social.api.config.server.producer.SystemTaskProducer;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 回归测试：保证 EVENT 主派发路径每个 (eventId, deviceId) 只产生一条 DispatchJobTask 行。
 * <p>
 * 修复前：EventExecutionService.allocateOnlyBatch 入库 1 行 IN_EXECUTION；随后
 * RpaExecutionService.executeRpaForEvent 把它 CANCEL 并新建 1 行，最终 saveBatch 入 1 行。
 * 同台设备留下 2 条记录，第二条丢 jobId。
 * <p>
 * 修复后：allocateOnlyBatch 入库的行直接复用；executeRpaForEvent 不再 saveBatch、不再 updateById CANCEL。
 */
class DispatchJobTaskReuseTest {

    private EventExecutionService eventService;
    private RpaExecutionService rpaService;

    private DispatchJobTaskRepository dispatchJobTaskRepository;
    private DispatchJobTaskLogRepository dispatchJobTaskLogRepository;
    private DispatchJobTaskWriter jobTaskWriter;
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;
    private DispatchTopicRepository dispatchTopicRepository;
    private EventStrategyRepository eventStrategyRepository;
    private DispatchEventDeviceRepository dispatchEventDeviceRepository;
    private SystemTaskProducer systemTaskProducer;
    private SystemTaskRepository systemTaskRepository;
    private SystemTaskLogRepository systemTaskLogRepository;
    private SystemTaskDispatchWriter systemTaskWriter;
    private ApplicationEventPublisher eventPublisher;
    private IDynamicFormService dynamicFormService;

    private IService<DispatchDevicePool> poolSvc;

    @BeforeEach
    void setUp() throws Exception {
        eventService = new EventExecutionService();
        rpaService = new RpaExecutionService();
        injectMocks();
    }

    private void injectMocks() throws Exception {
        dispatchJobTaskRepository = mock(DispatchJobTaskRepository.class);
        dispatchJobTaskLogRepository = mock(DispatchJobTaskLogRepository.class);
        // 写入门面：单元测试里只关心它的写入路径透传到 dispatchJobTaskRepository，
        // 因此把它的内部 repository 字段指向同一个 mock。
        jobTaskWriter = new DispatchJobTaskWriter();
        setField(jobTaskWriter, "dispatchJobTaskRepository", dispatchJobTaskRepository);
        setField(jobTaskWriter, "dispatchJobTaskLogRepository", dispatchJobTaskLogRepository);
        dispatchDevicePoolRepository = mock(DispatchDevicePoolRepository.class);
        dispatchTopicRepository = mock(DispatchTopicRepository.class);
        eventStrategyRepository = mock(EventStrategyRepository.class);
        dispatchEventDeviceRepository = mock(DispatchEventDeviceRepository.class);
        systemTaskProducer = mock(SystemTaskProducer.class);
        // SystemTask 写入门面：构造真实 SystemTaskDispatchWriter，把 mock 的 repository 注入其中。
        // 注意：不能 mock 整个 SystemTaskDispatchWriter —— 它返回的 SystemTaskLog 会原封传给 sendTaskMessage，
        // mock 默认返回 null 会让 SystemTaskMessageDTO 静默腐烂、断言被悄悄瓦解。
        systemTaskRepository = mock(SystemTaskRepository.class);
        systemTaskLogRepository = mock(SystemTaskLogRepository.class);
        systemTaskWriter = new SystemTaskDispatchWriter();
        setField(systemTaskWriter, "systemTaskRepository", systemTaskRepository);
        setField(systemTaskWriter, "systemTaskLogRepository", systemTaskLogRepository);
        eventPublisher = mock(ApplicationEventPublisher.class);
        dynamicFormService = mock(IDynamicFormService.class);

        // EventExecutionService 字段名是 jobTaskRepository
        setField(eventService, "jobTaskRepository", dispatchJobTaskRepository);
        // 重构后所有写入都走 DispatchJobTaskWriter —— 必须注入
        setField(eventService, "jobTaskWriter", jobTaskWriter);
        setField(eventService, "dispatchDevicePoolRepository", dispatchDevicePoolRepository);
        setField(eventService, "dispatchTopicRepository", dispatchTopicRepository);
        setField(eventService, "eventPublisher", eventPublisher);
        setField(eventService, "deviceAssignmentService", mock(DeviceAssignmentService.class));
        setField(eventService, "rpaExecutionService", rpaService);
        setField(eventService, "contentScheduleService", mock(ContentScheduleService.class));
        setField(eventService, "dispatchEventRepository", mock(DispatchEventRepository.class));
        setField(eventService, "dispatchProjectRepository", mock(DispatchProjectRepository.class));
        setField(eventService, "eventStrategyRepository", eventStrategyRepository);
        setField(eventService, "dispatchEventDeviceRepository", dispatchEventDeviceRepository);
        setField(eventService, "rpaClient", mock(RpaClient.class));

        // RpaExecutionService 字段名是 dispatchJobTaskRepository
        setField(rpaService, "dispatchJobTaskRepository", dispatchJobTaskRepository);
        // RpaExecutionService 同样要注入写入门面
        setField(rpaService, "jobTaskWriter", jobTaskWriter);
        setField(rpaService, "dispatchDevicePoolRepository", dispatchDevicePoolRepository);
        setField(rpaService, "dispatchTopicRepository", dispatchTopicRepository);
        setField(rpaService, "systemTaskProducer", systemTaskProducer);
        setField(rpaService, "systemTaskWriter", systemTaskWriter);
        setField(rpaService, "dynamicFormService", dynamicFormService);
        setField(rpaService, "eventStrategyRepository", eventStrategyRepository);
        setField(rpaService, "objectMapper", new ObjectMapper());
        setField(rpaService, "dispatchEventDeviceRepository", dispatchEventDeviceRepository);
        setField(rpaService, "eventPublisher", eventPublisher);
        // 云机地址解析器：mock 返回 null => 走普通设备 deviceIp:PORT 回落分支（与云机支持上线前行为一致）
        setField(rpaService, "cloudDeviceRpaAddressResolver",
                mock(cn.callfans.mobile.server.impl.device.cloud.CloudDeviceRpaAddressResolver.class));

        // repository.getService() stubbing
        IService<DispatchJobTask> jobTaskSvc = mock(IService.class);
        poolSvc = mock(IService.class);
        IService topicSvc = mock(IService.class);
        IService strategySvc = mock(IService.class);
        IService eventDeviceSvc = mock(IService.class);
        lenient().when(dispatchJobTaskRepository.getService()).thenReturn(jobTaskSvc);
        lenient().when(dispatchDevicePoolRepository.getService()).thenReturn(poolSvc);
        lenient().when(dispatchTopicRepository.getService()).thenReturn(topicSvc);
        lenient().when(eventStrategyRepository.getService()).thenReturn(strategySvc);
        lenient().when(dispatchEventDeviceRepository.getService()).thenReturn(eventDeviceSvc);

        // list → 空
        lenient().when(poolSvc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        lenient().when(jobTaskSvc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        lenient().when(topicSvc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        lenient().when(strategySvc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        lenient().when(eventDeviceSvc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        lenient().when(jobTaskSvc.getOne(any(Wrapper.class))).thenReturn(null);
        lenient().when(strategySvc.getOne(any(Wrapper.class))).thenReturn(null);
        lenient().when(strategySvc.exists(any(Wrapper.class))).thenReturn(false);

        // saveBatch 自动分配 id（生产代码直接调 dispatchJobTaskRepository.saveBatch，不走 getService）
        lenient().doAnswer(inv -> {
            List<DispatchJobTask> tasks = inv.getArgument(0);
            long base = System.nanoTime();
            for (int i = 0; i < tasks.size(); i++) {
                tasks.get(i).setId(base + i);
            }
            return true;
        }).when(dispatchJobTaskRepository).saveBatch(anyList());
        lenient().when(dispatchJobTaskRepository.save(any())).thenAnswer(inv -> {
            DispatchJobTask t = inv.getArgument(0);
            if (t.getId() == null) t.setId(System.nanoTime());
            return 1;
        });

        // SystemTask.id / SystemTaskLog.id 都是 String，用时间戳字符串。
        // BaseRepository.save 返回 int（MyBatis-Plus 受影响行数），所以这里是 return 1。
        lenient().doAnswer(inv -> {
            cn.callfans.social.api.config.api.entities.SystemTask t = inv.getArgument(0);
            if (t.getId() == null) t.setId(Long.toString(System.nanoTime()));
            return 1;
        }).when(systemTaskRepository).save(any());
        lenient().doAnswer(inv -> {
            cn.callfans.social.api.config.api.entities.SystemTaskLog l = inv.getArgument(0);
            if (l.getId() == null) l.setId(Long.toString(System.nanoTime()));
            return 1;
        }).when(systemTaskLogRepository).save(any());

        lenient().when(poolSvc.update(any(Wrapper.class))).thenReturn(true);

        DynamicForm form = new DynamicForm();
        form.setId(100L);
        form.setScriptId("script-1");
        form.setProgramName("p");
        lenient().when(dynamicFormService.getById(any())).thenReturn(form);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private DispatchEvent newEvent() {
        DispatchEvent event = new DispatchEvent();
        event.setId(10L);
        event.setProjectId(100L);
        event.setJobId(999);
        event.setProgramId("100");
        event.setEventName("evt");
        return event;
    }

    private DispatchProject newProject() {
        DispatchProject project = new DispatchProject();
        project.setId(100L);
        project.setAppId("1");
        project.setAppName("app");
        project.setProjectName("proj");
        return project;
    }

    private void stubPools(List<String> deviceIds) {
        List<DispatchDevicePool> list = new ArrayList<>();
        for (String id : deviceIds) {
            DispatchDevicePool pool = new DispatchDevicePool();
            pool.setProjectId(100L);
            pool.setDeviceId(id);
            pool.setDeviceIp("10.0.0." + id);
            list.add(pool);
        }
        lenient().when(poolSvc.list(any(Wrapper.class))).thenReturn(list);
        lenient().when(poolSvc.getOne(any(Wrapper.class))).thenAnswer(inv -> list.isEmpty() ? null : list.get(0));
    }

    @Test
    void normalDispatch_shouldPersistExactlyOneRowPerDevice_andReuseItForSend() {
        DispatchEvent event = newEvent();
        DispatchProject project = newProject();
        List<String> deviceIds = List.of("1", "2", "3");
        stubPools(deviceIds);

        Map<String, DispatchJobTask> allocated = eventService.allocateOnlyBatch(event, project, deviceIds, EventTypeEnum.EVENT);
        assertEquals(3, allocated.size());

        ArgumentCaptor<List<DispatchJobTask>> allocateCaptor = ArgumentCaptor.forClass(List.class);
        verify(dispatchJobTaskRepository, times(1)).saveBatch(allocateCaptor.capture());
        assertEquals(3, allocateCaptor.getValue().size());
        for (DispatchJobTask t : allocateCaptor.getValue()) {
            assertEquals(TaskStatusEnum.IN_EXECUTION, t.getTaskStatus());
            assertEquals(Integer.valueOf(999), t.getJobId());
        }

        rpaService.executeRpaForEvent(event, project, allocated, new HashMap<>());

        // 总 saveBatch 仍是 allocateOnlyBatch 那一次
        verify(dispatchJobTaskRepository, times(1)).saveBatch(anyList());
        // 修复前会有的"先 CANCEL" updateById 必须不存在
        verify(dispatchJobTaskRepository.getService(), never()).updateById(any());
        // 没有孤儿删除
        verify(dispatchJobTaskRepository.getService(), never()).removeById(any(Long.class));

        // producer.send 收到的是同一引用（同一 task 对象）
        ArgumentCaptor<DispatchJobTask> sentCaptor = ArgumentCaptor.forClass(DispatchJobTask.class);
        verify(systemTaskProducer, times(3)).sendTaskMessage(any(), any(), any(), any(), any(), any(), any(), sentCaptor.capture());
        List<DispatchJobTask> sent = sentCaptor.getAllValues();
        assertEquals(3, sent.size());
        for (DispatchJobTask sentTask : sent) {
            assertNotNull(sentTask.getId());
            boolean found = allocated.values().stream().anyMatch(t -> t.getId().equals(sentTask.getId()));
            assertEquals(Boolean.TRUE, Boolean.valueOf(found), "send 必须复用预建行，不能是新对象");
        }

        // 池子 operation_num +1 仍然写一次
        verify(poolSvc, atLeastOnce()).update(any(Wrapper.class));
    }

    @Test
    void sendFailure_shouldRemovePreinsertedRow_andNotIncrementPoolCounter() {
        DispatchEvent event = newEvent();
        DispatchProject project = newProject();
        List<String> deviceIds = List.of("1");
        stubPools(deviceIds);

        Map<String, DispatchJobTask> allocated = eventService.allocateOnlyBatch(event, project, deviceIds, EventTypeEnum.EVENT);
        Long preinsertedId = allocated.get("1").getId();
        assertNotNull(preinsertedId);

        lenient().doThrow(new RuntimeException("send boom"))
                .when(systemTaskProducer).sendTaskMessage(any(), any(), any(), any(), any(), any(), any(), any());

        rpaService.executeRpaForEvent(event, project, allocated, new HashMap<>());

        // 确认 send 真的被调过
        verify(systemTaskProducer, times(1)).sendTaskMessage(any(), any(), any(), any(), any(), any(), any(), any());
        verify(dispatchJobTaskRepository, times(1)).saveBatch(anyList());
        verify(dispatchJobTaskRepository.getService(), never()).updateById(any());
        // 重构后删除走 DispatchJobTaskWriter.removeById → dispatchJobTaskRepository.delById
        verify(dispatchJobTaskRepository, times(1)).delById(preinsertedId);
        verify(poolSvc, never()).update(any(Wrapper.class));
    }

    @Test
    void permitUnavailable_shouldRemovePreinsertedRow() throws Exception {
        DispatchEvent event = newEvent();
        DispatchProject project = newProject();
        List<String> deviceIds = List.of("1", "2");
        stubPools(deviceIds);

        Map<String, DispatchJobTask> allocated = eventService.allocateOnlyBatch(event, project, deviceIds, EventTypeEnum.EVENT);

        Field permitsField = RpaExecutionService.class.getDeclaredField("dispatchPermits");
        permitsField.setAccessible(true);
        java.util.concurrent.Semaphore permits = (java.util.concurrent.Semaphore) permitsField.get(rpaService);
        permits.acquireUninterruptibly(80);

        rpaService.executeRpaForEvent(event, project, allocated, new HashMap<>());

        verify(dispatchJobTaskRepository, times(2)).delById(any(Long.class));
        verify(dispatchJobTaskRepository.getService(), never()).updateById(any());
        verify(systemTaskProducer, never()).sendTaskMessage(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void exitPath_singleDeviceStillCreatesNewRow() {
        DispatchEvent event = newEvent();
        DispatchProject project = newProject();
        DynamicForm form = new DynamicForm();
        form.setId(100L);
        form.setScriptId("script-1");
        form.setProgramName("p");

        DispatchDevicePool pool = new DispatchDevicePool();
        pool.setProjectId(100L);
        pool.setDeviceId("1");
        pool.setDeviceIp("10.0.0.1");
        lenient().when(poolSvc.getOne(any(Wrapper.class))).thenReturn(pool);

        rpaService.executeScript(project, pool, form, EventTypeEnum.EVENT, event);

        verify(dispatchJobTaskRepository, times(1)).save(any());
        verify(dispatchJobTaskRepository, never()).saveBatch(anyList());
    }
}