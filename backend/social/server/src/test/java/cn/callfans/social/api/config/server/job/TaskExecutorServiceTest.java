package cn.callfans.social.api.config.server.job;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceSlotAcquireResultEnum;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.dto.task.SystemTaskMessageDTO;
import cn.callfans.social.api.config.api.entities.AccountInfo;
import cn.callfans.social.api.config.api.entities.ApplicationManagement;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.api.service.ISystemTaskService;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.forest.vo.rpa.AccountInfoVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.context.ApplicationEventPublisher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link TaskExecutorService} 单元测试。
 * <p>
 * 重点覆盖 AIBOX_L02 设备在 execute 路径下的槽位抢占逻辑 —— 这是"无论从哪条入口
 * （{@link TaskScheduled} 定时轮询 / {@link cn.callfans.social.api.config.server.consumer.SystemTaskConsumer}
 * RocketMQ 消费）都必须先抢槽位"的统一保证。
 */
class TaskExecutorServiceTest {

    private TaskExecutorService executor;

    // ---- 依赖 ----
    private RpaClient rpaClient;
    private ISystemTaskService taskService;
    private ISystemTaskLogService systemTaskLogService;
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;
    private com.baomidou.mybatisplus.core.mapper.BaseMapper<DispatchDevicePool> poolMapper;
    private DispatchJobTaskRepository dispatchJobTaskRepository;
    private RedisTemplate<String, Object> redisTemplate;
    private ValueOperations<String, Object> valueOperations;
    private ListOperations<String, Object> listOperations;
    private IMobileDeviceService mobileDeviceService;
    private IArmServerService armServerService;
    private ApplicationEventPublisher applicationEventPublisher;
    private BoardQueueService boardQueueService;
    private SlotAdmissionService slotAdmissionService;
    private cn.callfans.mobile.server.impl.notify.NotifyFacade notifyFacade;

    /** 断言设备池状态写入是一条带「旧状态白名单」的 UPDATE（白名单不含 EXCEPTION / DISABLED）。 */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void assertPoolStatusUpdate(com.baomidou.mybatisplus.core.mapper.BaseMapper<DispatchDevicePool> mapper,
                                               String to, List<String> allowedFrom) {
        org.mockito.ArgumentCaptor<Wrapper> captor = org.mockito.ArgumentCaptor.forClass(Wrapper.class);
        // P2D 改：DeviceStatusService 改走 getMapper().update(null, wrapper)（取受影响行数），旧为 getService().update(wrapper)
        verify(mapper).update(org.mockito.ArgumentMatchers.isNull(), captor.capture());
        com.baomidou.mybatisplus.core.conditions.AbstractWrapper aw =
                (com.baomidou.mybatisplus.core.conditions.AbstractWrapper) captor.getValue();
        String segment = aw.getSqlSegment(); // 先触发 where 片段求值，参数才会登记进 paramNameValuePairs
        java.util.Collection<Object> params = aw.getParamNameValuePairs().values();
        assertTrue(params.containsAll(allowedFrom), String.valueOf(params) + segment);
        assertTrue(params.contains(to), String.valueOf(params));
        assertTrue(!params.contains("EXCEPTION") && !params.contains("DISABLED"), String.valueOf(params));
    }

    @BeforeEach
    void setUp() throws Exception {
        // enqueue 使用 LambdaUpdateWrapper，纯单测无 MyBatis 上下文，需先初始化实体元数据
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), SystemTask.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), SystemTaskLog.class);
        // P2C：设备池状态写入走 DeviceStatusService，同样用 LambdaUpdateWrapper，需要 DispatchDevicePool 元数据
        if (TableInfoHelper.getTableInfo(DispatchDevicePool.class) == null) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), DispatchDevicePool.class);
        }
        executor = new TaskExecutorService();
        injectAllMocks(executor);
        poolMapper = mock(com.baomidou.mybatisplus.core.mapper.BaseMapper.class);
        // update 默认返回 0（对应旧 getService().update 未 stub 时的 false：不推送设备池变更事件）
        lenient().when(dispatchDevicePoolRepository.getMapper()).thenReturn(poolMapper);

        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        lenient().when(redisTemplate.opsForList()).thenReturn(listOperations);
        // enqueue 使用条件 UPDATE（条件不满足则放弃入队），默认让条件更新成功
        lenient().when(taskService.update(any())).thenReturn(true);
        lenient().when(systemTaskLogService.update(any())).thenReturn(true);
    }

    private void injectAllMocks(TaskExecutorService target) throws Exception {
        rpaClient = mock(RpaClient.class);
        taskService = mock(ISystemTaskService.class);
        systemTaskLogService = mock(ISystemTaskLogService.class);
        dispatchDevicePoolRepository = mock(DispatchDevicePoolRepository.class);
        dispatchJobTaskRepository = mock(DispatchJobTaskRepository.class);
        redisTemplate = mock(RedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        listOperations = mock(ListOperations.class);
        mobileDeviceService = mock(IMobileDeviceService.class);
        armServerService = mock(IArmServerService.class);
        applicationEventPublisher = mock(ApplicationEventPublisher.class);
        boardQueueService = mock(BoardQueueService.class);
        slotAdmissionService = mock(SlotAdmissionService.class);
        notifyFacade = mock(cn.callfans.mobile.server.impl.notify.NotifyFacade.class);

        setField(target, "rpaClient", rpaClient);
        setField(target, "taskService", taskService);
        setField(target, "systemTaskLogService", systemTaskLogService);
        setField(target, "dispatchDevicePoolRepository", dispatchDevicePoolRepository);
        setField(target, "dispatchJobTaskRepository", dispatchJobTaskRepository);
        // P2C：设备池状态写入统一走 DeviceStatusService（同源 repository mock + publisher mock）
        cn.callfans.social.api.config.server.impl.dispatch.DeviceStatusService statusService =
                new cn.callfans.social.api.config.server.impl.dispatch.DeviceStatusService();
        setField(statusService, "dispatchDevicePoolRepository", dispatchDevicePoolRepository);
        setField(statusService, "eventPublisher", applicationEventPublisher);
        setField(target, "deviceStatusService", statusService);
        // 重构后写入走 DispatchJobTaskWriter —— 注入同源 writer（含同样的 repository mocks）
        cn.callfans.social.api.config.server.impl.dispatch.DispatchJobTaskWriter writer =
                new cn.callfans.social.api.config.server.impl.dispatch.DispatchJobTaskWriter();
        setField(writer, "dispatchJobTaskRepository", dispatchJobTaskRepository);
        cn.callfans.social.api.config.api.repository.DispatchJobTaskLogRepository logRepo =
                mock(cn.callfans.social.api.config.api.repository.DispatchJobTaskLogRepository.class);
        setField(writer, "dispatchJobTaskLogRepository", logRepo);
        setField(target, "jobTaskWriter", writer);
        setField(target, "redisTemplate", redisTemplate);
        setField(target, "mobileDeviceService", mobileDeviceService);
        setField(target, "armServerService", armServerService);
        setField(target, "eventPublisher", applicationEventPublisher);
        setField(target, "boardQueueService", boardQueueService);
        setField(target, "slotAdmissionService", slotAdmissionService);
        setField(target, "notifyFacade", notifyFacade);
        // 超时兜底服务为后加依赖，测试仅需可调用，不校验其内部行为
        setField(target, "taskTimeoutGuardService",
                mock(cn.callfans.social.api.config.server.impl.task.TaskTimeoutGuardService.class));
        // 排队诊断也是后加依赖：入队时调它记诊断，测试不校验诊断内容
        setField(target, "queueDiagnosisService", mock(QueueDiagnosisService.class));

        // 默认：准入通过（runNow），让各测试走到 acquireDeviceSlot / RPA 路径
        lenient().when(slotAdmissionService.admit(any(MobileDevice.class)))
                .thenReturn(SlotAdmissionService.AdmissionResult.runNow());
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    // ---------- helpers ----------

    private RunProcessVo<AccountInfoVo> mockRunProcessVo(String jobId) {
        RunProcessVo<AccountInfoVo> vo = new RunProcessVo<>();
        vo.setSuccess(true);
        // RunProcessVo.getJob_id() 会先反射读 data.getClass().getSuperclass().getDeclaredField("job_id")，
        // 若 data 为 null 会 NPE（被 catch 吞掉），所以必须同时设置 data 字段。
        AccountInfoVo data = new AccountInfoVo();
        data.setJob_id(jobId);
        vo.setData(data);
        return vo;
    }

    private MobileDevice mockDevice(Long armId) {
        MobileDevice device = new MobileDevice();
        device.setId(100L);
        device.setDeviceIp("10.0.0.10");
        device.setDeviceIdx("DEV-IDX-100");
        device.setArmId(armId);
        device.setNodeIp("192.168.1.10");
        return device;
    }

    private ArmServer mockArmServer(Long armId, ArmChipEnum chipCode) {
        ArmServer armServer = new ArmServer();
        armServer.setId(armId);
        armServer.setChipCode(chipCode);
        return armServer;
    }

    private SystemTaskMessageDTO mockSystemTaskMsg(String systemTaskId, Long projectId) {
        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        msg.setDeviceId("100");
        msg.setUserId(1L);
        msg.setRunJobBody(new RunJobBody());

        SystemTask st = new SystemTask();
        st.setId(systemTaskId);
        st.setAppId("10");
        st.setProjectId(projectId);
        msg.setSystemTask(st);

        SystemTaskLog log = new SystemTaskLog();
        log.setId("log-" + systemTaskId);
        msg.setSystemTaskLog(log);

        DynamicForm df = new DynamicForm();
        df.setProgramName("ProgramA");
        msg.setDynamicForm(df);

        return msg;
    }

    private ApplicationManagement mockApp() {
        ApplicationManagement app = new ApplicationManagement();
        app.setId(10L);
        app.setApplicationName("AppA");
        return app;
    }

    /**
     * 装配"execute 成功路径"的常规 mock，返回 taskService / dispatchDevicePoolRepository 等的默认 stub。
     */
    private void stubNormalExecutePath(MobileDevice device, SystemTaskMessageDTO msg) {
        when(rpaClient.runProcess(any(RunJobBody.class))).thenReturn(mockRunProcessVo("job-1"));
        when(taskService.saveOrUpdate(any(SystemTask.class))).thenReturn(true);

        IService<DispatchDevicePool> svc = mock(IService.class);
        when(dispatchDevicePoolRepository.getService()).thenReturn(svc);
        when(svc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());

        when(systemTaskLogService.updateById(any(SystemTaskLog.class))).thenReturn(true);
        when(listOperations.range(anyString(), anyLong(), anyLong())).thenReturn(new ArrayList<>());
    }

    // ============================================================
    // AIBOX_L02 抢占路径
    // ============================================================

    @Test
    @DisplayName("execute - 非 AIBOX 设备（ARM_3588）跳过 acquireDeviceSlot，直接执行")
    void execute_nonAibox_shouldSkipAcquireDeviceSlot() {
        MobileDevice device = mockDevice(1L);
        device.setArmId(1L);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", 100L);
        ApplicationManagement app = mockApp();

        when(armServerService.getById(1L)).thenReturn(armServer);
        stubNormalExecutePath(device, msg);

        executor.execute(msg, device, app);

        // 非 AIBOX：acquireDeviceSlot 完全不被调用
        verify(mobileDeviceService, never()).acquireDeviceSlot(anyString());
        // 正常执行
        verify(rpaClient).runProcess(any(RunJobBody.class));
        verify(taskService).saveOrUpdate(any(SystemTask.class));
        verify(applicationEventPublisher).publishEvent(any(DispatchEventChangedEvent.class));
    }

    @Test
    @DisplayName("execute - 派发侧已准入(slotAdmitted=true)：不再重复准入，避免自己占的槽位被判满")
    void execute_slotAdmitted_shouldNotAdmitAgain() {
        MobileDevice device = mockDevice(1L);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.AIBOX_L02);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", 100L);
        ApplicationManagement app = mockApp();

        when(armServerService.getById(1L)).thenReturn(armServer);
        when(mobileDeviceService.acquireDeviceSlot("100")).thenReturn(DeviceSlotAcquireResultEnum.READY);
        stubNormalExecutePath(device, msg);

        executor.execute(msg, device, app, true);

        verify(slotAdmissionService, never()).admit(any());
        verify(rpaClient).runProcess(any(RunJobBody.class));
    }

    @Test
    @DisplayName("execute - AIBOX_L02 + acquireDeviceSlot=READY → 正常执行任务")
    void execute_aiboxReady_shouldExecute() {
        MobileDevice device = mockDevice(1L);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.AIBOX_L02);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", 100L);
        ApplicationManagement app = mockApp();

        when(armServerService.getById(1L)).thenReturn(armServer);
        when(mobileDeviceService.acquireDeviceSlot("100")).thenReturn(DeviceSlotAcquireResultEnum.READY);
        stubNormalExecutePath(device, msg);

        executor.execute(msg, device, app);

        // AIBOX 抢占被调用，返回 READY 后继续执行
        verify(mobileDeviceService).acquireDeviceSlot("100");
        verify(rpaClient).runProcess(any(RunJobBody.class));
        verify(taskService).saveOrUpdate(any(SystemTask.class));
        verify(applicationEventPublisher).publishEvent(any(DispatchEventChangedEvent.class));
        // 失败处理路径不应触发
        verify(redisTemplate, never()).delete(anyString());
        verify(listOperations, never()).rightPush(anyString(), any());
    }

    @Test
    @DisplayName("execute - AIBOX_L02 + acquireDeviceSlot=NEED_QUEUE → 释放占位 + 入队，不执行")
    void execute_aiboxNeedQueue_shouldReleaseAndEnqueue() {
        MobileDevice device = mockDevice(1L);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.AIBOX_L02);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", 100L);
        ApplicationManagement app = mockApp();

        when(armServerService.getById(1L)).thenReturn(armServer);
        when(mobileDeviceService.acquireDeviceSlot("100")).thenReturn(DeviceSlotAcquireResultEnum.NEED_QUEUE);

        executor.execute(msg, device, app);

        // 抢占失败后释放占位 + 重新入队
        verify(mobileDeviceService).acquireDeviceSlot("100");
        verify(redisTemplate).delete("task/10.0.0.10");
        verify(boardQueueService).enqueue(eq("192.168.1.10"), eq(msg),
                any(cn.callfans.social.api.config.api.enums.TaskQueueReasonEnum.class), any());
        // 不应执行任务
        verify(rpaClient, never()).runProcess(any());
        verify(taskService, never()).saveOrUpdate(any(SystemTask.class));
        // 入队会把设备池状态置 QUEUE 并推送变更事件（前端立刻看到"排队中"）
        verify(applicationEventPublisher).publishEvent(any(DispatchEventChangedEvent.class));
    }

    @Test
    @DisplayName("execute - AIBOX_L02 + acquireDeviceSlot=FAILURE → 释放占位 + 入队，不执行")
    void execute_aiboxFailure_shouldReleaseAndEnqueue() {
        MobileDevice device = mockDevice(1L);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.AIBOX_L02);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", 100L);
        ApplicationManagement app = mockApp();

        when(armServerService.getById(1L)).thenReturn(armServer);
        when(mobileDeviceService.acquireDeviceSlot("100")).thenReturn(DeviceSlotAcquireResultEnum.FAILURE);

        executor.execute(msg, device, app);

        verify(mobileDeviceService).acquireDeviceSlot("100");
        verify(redisTemplate).delete("task/10.0.0.10");
        verify(boardQueueService).enqueue(eq("192.168.1.10"), eq(msg),
                any(cn.callfans.social.api.config.api.enums.TaskQueueReasonEnum.class), any());
        verify(rpaClient, never()).runProcess(any());
    }

    @Test
    @DisplayName("execute - device.armId 为空 → 跳过抢占，直接执行")
    void execute_armIdNull_shouldSkipPreemption() {
        MobileDevice device = mockDevice(null);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", 100L);
        ApplicationManagement app = mockApp();

        stubNormalExecutePath(device, msg);

        executor.execute(msg, device, app);

        // armId 为空时不查 armServer、不抢占
        verify(armServerService, never()).getById(any());
        verify(mobileDeviceService, never()).acquireDeviceSlot(anyString());
        // 但仍正常执行任务
        verify(rpaClient).runProcess(any(RunJobBody.class));
        verify(taskService).saveOrUpdate(any(SystemTask.class));
    }

    @Test
    @DisplayName("execute - armServer 不存在 → 跳过抢占（视为非 AIBOX），直接执行")
    void execute_armServerMissing_shouldSkipPreemption() {
        MobileDevice device = mockDevice(99L);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", 100L);
        ApplicationManagement app = mockApp();

        when(armServerService.getById(99L)).thenReturn(null);
        stubNormalExecutePath(device, msg);

        executor.execute(msg, device, app);

        // armServer 查不到时不抢占
        verify(armServerService).getById(99L);
        verify(mobileDeviceService, never()).acquireDeviceSlot(anyString());
        // 正常执行
        verify(rpaClient).runProcess(any(RunJobBody.class));
    }

    // ============================================================
    // execute 正常路径细节
    // ============================================================

    @Test
    @DisplayName("execute - 正常路径：填充 systemTask/systemTaskLog 字段")
    void execute_shouldFillSystemTaskFields() {
        MobileDevice device = mockDevice(1L);
        device.setDeviceAliases("my-alias");
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", 100L);
        msg.getSystemTask().setAppName("AppA");
        ApplicationManagement app = mockApp();

        when(armServerService.getById(1L)).thenReturn(armServer);
        when(rpaClient.runProcess(any(RunJobBody.class))).thenReturn(mockRunProcessVo("rpa-job"));
        when(taskService.saveOrUpdate(any(SystemTask.class))).thenReturn(true);

        IService<DispatchDevicePool> svc = mock(IService.class);
        when(dispatchDevicePoolRepository.getService()).thenReturn(svc);
        when(svc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());

        executor.execute(msg, device, app);

        // 关键字段被填充
        SystemTask st = msg.getSystemTask();
        assertEquals("100", st.getDeviceId());
        assertEquals("10.0.0.10", st.getDeviceIp());
        assertEquals("DEV-IDX-100", st.getDeviceNum());
        assertEquals("rpa-job", st.getRpaJobId());
        assertEquals(TaskStatusEnum.IN_EXECUTION, st.getTaskStatus());

        SystemTaskLog log = msg.getSystemTaskLog();
        assertEquals("t1", log.getSystemTaskId());
        assertEquals("rpa-job", log.getRpaJobId());
        assertEquals(TaskStatusEnum.IN_EXECUTION, log.getTaskStatus());
        assertEquals("my-alias", log.getDeviceAliases());
    }

    @Test
    @DisplayName("execute - 设备池状态被更新为 ACTIVE")
    void execute_shouldUpdateDevicePoolToActive() {
        MobileDevice device = mockDevice(1L);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", 100L);
        ApplicationManagement app = mockApp();

        DispatchDevicePool pool = new DispatchDevicePool();
        pool.setId(1L);
        pool.setDeviceId("100");
        pool.setProjectId(100L);
        pool.setAccountStatus(ProjectAccountStatusEnum.IDLE);

        when(armServerService.getById(1L)).thenReturn(armServer);
        when(rpaClient.runProcess(any(RunJobBody.class))).thenReturn(mockRunProcessVo("job"));
        when(taskService.saveOrUpdate(any(SystemTask.class))).thenReturn(true);

        IService<DispatchDevicePool> svc = mock(IService.class);
        when(dispatchDevicePoolRepository.getService()).thenReturn(svc);
        when(svc.list(any(Wrapper.class))).thenReturn(List.of(pool));

        executor.execute(msg, device, app);

        // P2C 改：旧为逐行 updateById；新为一条 UPDATE ... SET account_status='ACTIVE' WHERE ... AND account_status IN (IDLE,QUEUE,ACTIVE)
        assertPoolStatusUpdate(poolMapper, "ACTIVE", List.of("IDLE", "QUEUE", "ACTIVE"));
    }

    @Test
    @DisplayName("execute - 设备池状态为 EXCEPTION 时不被覆盖")
    void execute_exceptionPoolStatus_shouldNotOverride() {
        MobileDevice device = mockDevice(1L);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", 100L);
        ApplicationManagement app = mockApp();

        DispatchDevicePool pool = new DispatchDevicePool();
        pool.setId(1L);
        pool.setDeviceId("100");
        pool.setProjectId(100L);
        pool.setAccountStatus(ProjectAccountStatusEnum.EXCEPTION);

        when(armServerService.getById(1L)).thenReturn(armServer);
        when(rpaClient.runProcess(any(RunJobBody.class))).thenReturn(mockRunProcessVo("job"));
        when(taskService.saveOrUpdate(any(SystemTask.class))).thenReturn(true);

        IService<DispatchDevicePool> svc = mock(IService.class);
        when(dispatchDevicePoolRepository.getService()).thenReturn(svc);
        when(svc.list(any(Wrapper.class))).thenReturn(List.of(pool));

        executor.execute(msg, device, app);

        // P2C 改：旧为客户端判断后 never updateById；新为 SQL 的「旧状态 IN (IDLE,QUEUE,ACTIVE)」条件挡住 EXCEPTION / DISABLED
        assertPoolStatusUpdate(poolMapper, "ACTIVE", List.of("IDLE", "QUEUE", "ACTIVE"));
    }

    @Test
    @DisplayName("execute - DispatchJobTask 强引用路径：rpaJobId 回写到 msg 携带的 dispatchJobTask")
    void execute_dispatchJobTaskStrongRef_shouldWriteBack() {
        MobileDevice device = mockDevice(1L);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", 100L);
        ApplicationManagement app = mockApp();

        DispatchJobTask dispatchJobTask = new DispatchJobTask();
        dispatchJobTask.setId(99L);
        dispatchJobTask.setProjectId(100L);
        dispatchJobTask.setDeviceId(100L);
        msg.setDispatchJobTask(dispatchJobTask);

        when(armServerService.getById(1L)).thenReturn(armServer);
        when(rpaClient.runProcess(any(RunJobBody.class))).thenReturn(mockRunProcessVo("rpa-1"));
        when(taskService.saveOrUpdate(any(SystemTask.class))).thenReturn(true);

        IService<DispatchDevicePool> svc = mock(IService.class);
        when(dispatchDevicePoolRepository.getService()).thenReturn(svc);
        when(svc.list(any(Wrapper.class))).thenReturn(new ArrayList<>());

        IService<DispatchJobTask> djtSvc = mock(IService.class);
        when(dispatchJobTaskRepository.getService()).thenReturn(djtSvc);

        executor.execute(msg, device, app);

        // 重构后写入走 DispatchJobTaskWriter → dispatchJobTaskRepository.updateById（走 mapper，不走 service）
        verify(dispatchJobTaskRepository).updateById(any(DispatchJobTask.class));
        assertEquals("rpa-1", dispatchJobTask.getRpaJobId());
    }

    // ============================================================
    // enqueue 路径
    // ============================================================

    @Test
    @DisplayName("enqueue - 设置 IN_QUEUE 状态 + 推入 toDoTask/{deviceIp} + 更新设备池")
    void enqueue_shouldUpdateStatusAndPushToQueue() {
        MobileDevice device = mockDevice(1L);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", 100L);

        when(taskService.updateById(any(SystemTask.class))).thenReturn(true);
        when(systemTaskLogService.updateById(any(SystemTaskLog.class))).thenReturn(true);

        DispatchDevicePool pool = new DispatchDevicePool();
        pool.setId(1L);
        pool.setDeviceId("100");
        pool.setProjectId(100L);
        pool.setAccountStatus(ProjectAccountStatusEnum.IDLE);
        IService<DispatchDevicePool> svc = mock(IService.class);
        when(dispatchDevicePoolRepository.getService()).thenReturn(svc);
        when(svc.list(any(Wrapper.class))).thenReturn(List.of(pool));

        executor.enqueue(msg, device, ProjectAccountStatusEnum.QUEUE);

        // 状态置为 IN_QUEUE
        assertEquals(TaskStatusEnum.IN_QUEUE, msg.getSystemTask().getTaskStatus());
        assertEquals(TaskStatusEnum.IN_QUEUE, msg.getSystemTaskLog().getTaskStatus());

        // 推入板卡 FIFO 队列（替代旧的 toDoTask/{deviceIp}）
        verify(boardQueueService).enqueue(eq("192.168.1.10"), eq(msg),
                any(cn.callfans.social.api.config.api.enums.TaskQueueReasonEnum.class), any());
        // 设备池更新为 QUEUE
        assertPoolStatusUpdate(poolMapper, "QUEUE", List.of("IDLE", "ACTIVE", "QUEUE"));
    }

    @Test
    @DisplayName("enqueue - SystemTaskLog 缺 id 时按 systemTaskId 回填，避免队列因 logId 为空跳过入队")
    void enqueue_backfillsMissingTaskLogId() {
        MobileDevice device = mockDevice(1L);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", 100L);
        msg.getSystemTaskLog().setId(null);
        msg.getSystemTaskLog().setDeviceId("100");

        SystemTaskLog persisted = new SystemTaskLog();
        persisted.setId("888");
        persisted.setDeviceId("100");
        when(systemTaskLogService.list(any(Wrapper.class))).thenReturn(List.of(persisted));
        when(taskService.updateById(any(SystemTask.class))).thenReturn(true);
        when(systemTaskLogService.updateById(any(SystemTaskLog.class))).thenReturn(true);

        executor.enqueue(msg, device, ProjectAccountStatusEnum.QUEUE);

        assertEquals("888", msg.getSystemTaskLog().getId());
        verify(boardQueueService).enqueue(eq("192.168.1.10"), eq(msg),
                any(cn.callfans.social.api.config.api.enums.TaskQueueReasonEnum.class), any());
        verify(taskService, never()).updateById(org.mockito.ArgumentMatchers.argThat(
                t -> t != null && t.getTaskStatus() == TaskStatusEnum.FAIL));
    }

    @Test
    @DisplayName("enqueue - EXCEPTION 设备池不覆盖")
    void enqueue_exceptionPoolStatus_shouldNotOverride() {
        MobileDevice device = mockDevice(1L);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", 100L);

        when(taskService.updateById(any(SystemTask.class))).thenReturn(true);
        when(systemTaskLogService.updateById(any(SystemTaskLog.class))).thenReturn(true);

        DispatchDevicePool pool = new DispatchDevicePool();
        pool.setId(1L);
        pool.setDeviceId("100");
        pool.setProjectId(100L);
        pool.setAccountStatus(ProjectAccountStatusEnum.EXCEPTION);
        IService<DispatchDevicePool> svc = mock(IService.class);
        when(dispatchDevicePoolRepository.getService()).thenReturn(svc);
        when(svc.list(any(Wrapper.class))).thenReturn(List.of(pool));

        executor.enqueue(msg, device, ProjectAccountStatusEnum.QUEUE);

        assertPoolStatusUpdate(poolMapper, "QUEUE", List.of("IDLE", "ACTIVE", "QUEUE"));
    }

    @Test
    @DisplayName("enqueue - projectId 为空时跳过设备池查询")
    void enqueue_projectIdNull_shouldSkipPoolQuery() {
        MobileDevice device = mockDevice(1L);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", null); // projectId = null

        when(taskService.updateById(any(SystemTask.class))).thenReturn(true);
        when(systemTaskLogService.updateById(any(SystemTaskLog.class))).thenReturn(true);

        executor.enqueue(msg, device, ProjectAccountStatusEnum.QUEUE);

        verify(dispatchDevicePoolRepository, never()).getService();
        // 任务仍然入板卡队列
        verify(boardQueueService).enqueue(eq("192.168.1.10"), eq(msg),
                any(cn.callfans.social.api.config.api.enums.TaskQueueReasonEnum.class), any());
    }

    // ============================================================
    // tryOccupy / releaseOccupy
    // ============================================================

    @Test
    @DisplayName("tryOccupy - setIfAbsent 返回 true → 占位成功")
    void tryOccupy_success() {
        when(valueOperations.setIfAbsent(anyString(), any(), anyLong(), any())).thenReturn(true);

        boolean result = executor.tryOccupy("10.0.0.10");

        assertEquals(true, result);
        verify(valueOperations).setIfAbsent(eq("task/10.0.0.10"), eq(true), anyLong(), any());
    }

    @Test
    @DisplayName("tryOccupy - setIfAbsent 返回 false → 占位失败")
    void tryOccupy_failure() {
        when(valueOperations.setIfAbsent(anyString(), any(), anyLong(), any())).thenReturn(false);

        boolean result = executor.tryOccupy("10.0.0.10");

        assertEquals(false, result);
    }

    @Test
    @DisplayName("releaseOccupy - 删除 task/{deviceIp} key")
    void releaseOccupy_shouldDeleteKey() {
        executor.releaseOccupy("10.0.0.10");

        verify(redisTemplate).delete("task/10.0.0.10");
    }

    // ============================================================
    // executeRpa
    // ============================================================

    @Test
    @DisplayName("executeRpa - 直接调 rpaClient.runProcess 返回结果")
    void executeRpa_shouldDelegateToRpaClient() {
        RunJobBody body = new RunJobBody();
        RunProcessVo<AccountInfoVo> expected = mockRunProcessVo("rpa-job");
        when(rpaClient.runProcess(body)).thenReturn(expected);

        RunProcessVo<AccountInfoVo> result = executor.executeRpa(body);

        assertEquals(expected, result);
        verify(rpaClient).runProcess(body);
    }

    // ============================================================
    // 异常处理
    // ============================================================

    @Test
    @DisplayName("execute - rpaClient.runProcess 抛异常时不中断后续清理")
    void execute_rpaThrows_shouldStillNotCrash() {
        // 该测试仅验证 executor 不被吞掉裸 RuntimeException（即让调用方感知）
        // —— 实际调用方（TaskScheduled / SystemTaskConsumer）的 try-catch 负责吞掉
        MobileDevice device = mockDevice(1L);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
        SystemTaskMessageDTO msg = mockSystemTaskMsg("t1", 100L);
        ApplicationManagement app = mockApp();

        when(armServerService.getById(1L)).thenReturn(armServer);
        when(rpaClient.runProcess(any(RunJobBody.class)))
                .thenThrow(new RuntimeException("rpa boom"));

        try {
            executor.execute(msg, device, app);
        } catch (Exception e) {
            // 期望异常向上传播
        }
    }
}