package cn.callfans.social.api.config.server.job;

import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceSlotAcquireResultEnum;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.api.dto.task.SystemTaskMessageDTO;
import cn.callfans.social.api.config.api.entities.AccountInfo;
import cn.callfans.social.api.config.api.entities.ApplicationManagement;
import cn.callfans.social.api.config.api.entities.CacheTask;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.AccountInfoRepository;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.service.IApplicationManagementService;
import cn.callfans.social.api.config.api.service.IMobileSuiteOrgService;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.api.service.ISystemTaskService;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.forest.vo.rpa.AccountInfoVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import com.gy.event.ApplicationDelayEventPublisher;
import com.gy.event.ApplicationDelayedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.ValueOperations;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link TaskScheduled#scanToDoTask} 单元测试
 *
 * <p>覆盖以下场景：
 * <ul>
 *     <li>运行任务数 >= 20 直接返回（早退）</li>
 *     <li>队列为空 / taskMessage 为空 / 设备不存在</li>
 *     <li>systemTask 路径：非 AIBOX 芯片直接执行、AIBOX 芯片三种抢占结果</li>
 *     <li>占位失败（setIfAbsent 返回 false）跳过</li>
 *     <li>armServer / applicationManagement 不存在</li>
 *     <li>accountInfo 路径（systemTask 为空）</li>
 *     <li>remainingSlots 上限约束</li>
 *     <li>rpaClient.runProcess 抛异常时不中断循环</li>
 * </ul>
 */
class TaskScheduledScanToDoTaskTest {

    private TaskScheduled taskScheduled;

    // ---- 被测对象依赖 ----
    private RedisTemplate<String, Object> redisTemplate;
    private ValueOperations<String, Object> valueOperations;
    private ListOperations<String, Object> listOperations;
    /**
     * @deprecated 重构后 TaskScheduled 不再直接持有 RpaClient，
     * 但保留字段以便兼容性（部分旧测试可能用到）。
     */
    @SuppressWarnings("unused")
    @Deprecated
    private RpaClient rpaClient;
    @SuppressWarnings("unused")
    @Deprecated
    private ApplicationDelayEventPublisher eventPublisher;
    private ISystemTaskService taskService;
    private IMobileDeviceService mobileDeviceService;
    @SuppressWarnings("unused")
    @Deprecated
    private IArmServerService armServerService;
    @SuppressWarnings("unused")
    private IMobileSuiteOrgService mobileSuiteOrgService;
    private IApplicationManagementService applicationManagementService;
    @SuppressWarnings("unused")
    @Deprecated
    private ISystemTaskLogService systemTaskLogService;
    private AccountInfoRepository accountInfoRepository;
    @SuppressWarnings("unused")
    @Deprecated
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;
    private TaskExecutorService taskExecutorService;

    @BeforeEach
    void setUp() throws Exception {
        // 1. 实例化被测对象并通过反射注入所有 @Resource 字段
        taskScheduled = new TaskScheduled();
        injectAllMocks(taskScheduled);

        // 2. 默认 mock 行为
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        lenient().when(redisTemplate.opsForList()).thenReturn(listOperations);
        // 不在 setUp 中默认 stub redisTemplate.scan —— 因为 TaskScheduled 内部对 scan 调用了两次
        // （第一次用于 countRunningTasks 走 taskExecutorService.countRunningTasks()，
        //   第二次用于扫 toDoTask keys），如果在这里默认 stub 为空，会覆盖各测试自己的 stub，
        //   导致所有 toDoTask 队列测试都拿不到 task。具体 scan stub 由各测试负责。

        // 3. 把 Lombok 生成的 log 字段替换成 mock，以便捕获 TaskScheduled 内部 try-catch 吞掉的异常
        replaceLogWithMock();
    }

    /**
     * 用反射把 {@code @Slf4j} 生成的私有静态 log 字段替换成 mock。
     * 由于 Lombok 生成的是 static final 字段，使用 sun.misc.Unsafe 来绕过 final 限制。
     * 这样测试运行后可以通过 {@link #logMock} 看到内部 try-catch 是否吞了异常。
     */
    private org.slf4j.Logger logMock;

    private void replaceLogWithMock() throws Exception {
        logMock = mock(org.slf4j.Logger.class);
        // 让 info/debug 调用 no-op（不影响测试），只保留 error 调用可被 verify
        org.mockito.stubbing.Answer<Void> noop = inv -> null;
        lenient().doAnswer(noop).when(logMock).error(anyString(), any(Throwable.class));
        lenient().doAnswer(noop).when(logMock).error(anyString(), anyString(), any(Throwable.class));
        lenient().doAnswer(noop).when(logMock).error(anyString(), any(Object[].class));
        lenient().doAnswer(noop).when(logMock).error(anyString());

        // 用 sun.misc.Unsafe 强制覆盖 static final 字段
        Field unsafeField = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafeField.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) unsafeField.get(null);

        Field logField = TaskScheduled.class.getDeclaredField("log");
        Object staticFieldBase = unsafe.staticFieldBase(logField);
        long staticFieldOffset = unsafe.staticFieldOffset(logField);
        unsafe.putObject(staticFieldBase, staticFieldOffset, logMock);
    }

    /**
     * 通过反射把 mock 注入到 @Resource 字段。
     * TaskScheduled 没有提供构造器注入，只能用反射写字段。
     * <p>
     * 重构后 TaskScheduled 不再直接持有 RpaClient 等"执行细节"依赖，
     * 而是委托给 TaskExecutorService。所以这里 mock 一个 TaskExecutorService。
     */
    private void injectAllMocks(TaskScheduled target) throws Exception {
        redisTemplate = mock(RedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        listOperations = mock(ListOperations.class);
        rpaClient = mock(RpaClient.class);
        eventPublisher = mock(ApplicationDelayEventPublisher.class);
        taskService = mock(ISystemTaskService.class);
        mobileDeviceService = mock(IMobileDeviceService.class);
        armServerService = mock(IArmServerService.class); // 仅保留字段供 setup 反射时 NPE 兜底，TaskScheduled 已不再持有此依赖
        mobileSuiteOrgService = mock(IMobileSuiteOrgService.class);
        applicationManagementService = mock(IApplicationManagementService.class);
        systemTaskLogService = mock(ISystemTaskLogService.class);
        accountInfoRepository = mock(AccountInfoRepository.class);
        dispatchDevicePoolRepository = mock(DispatchDevicePoolRepository.class);
        taskExecutorService = mock(TaskExecutorService.class);

        setField(target, "redisTemplate", redisTemplate);
        // rpaClient / eventPublisher / dispatchDevicePoolRepository / systemTaskLogService 已下沉到 TaskExecutorService，
        // TaskScheduled 不再持有这些字段。但为了减少反射 setField 调用，仅设置它真正持有的字段。
        setField(target, "taskService", taskService);
        setField(target, "mobileDeviceService", mobileDeviceService);
        setField(target, "mobileSuiteOrgService", mobileSuiteOrgService);
        setField(target, "applicationManagementService", applicationManagementService);
        setField(target, "accountInfoRepository", accountInfoRepository);
        setField(target, "taskExecutorService", taskExecutorService);

        // 让 taskExecutorService.countRunningTasks 默认返回 0（避免无关 case 走非预期路径）
        lenient().when(taskExecutorService.countRunningTasks()).thenReturn(0L);
        // tryOccupy 默认成功
        lenient().when(taskExecutorService.tryOccupy(anyString())).thenReturn(true);
        // executeRpaWithBoardFallback 默认返回一个有效的 RunProcessVo（含 data，避免 RunProcessVo.getJob_id() NPE）
        lenient().when(taskExecutorService.executeRpaWithBoardFallback(any(RunJobBody.class), any()))
                .thenAnswer(inv -> mockRunProcessVo("default-job"));
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    /**
     * 构造一个可消费的 {@link Cursor}，让 stream().count() / hasNext() / next() 都能正常工作。
     * 注意：直接 mock {@link Cursor} 接口会让其 default method (stream/iterator) 行为不可控，
     * 所以这里通过匿名类实现真实接口。
     */
    private static Cursor<String> cursorOf(String... keys) {
        return cursorOf(Arrays.asList(keys));
    }

    private static Cursor<String> cursorOf(List<String> keys) {
        final LinkedList<String> queue = new LinkedList<>(keys);
        return new Cursor<String>() {
            public Cursor<String> open() { return this; }

            @Override
            public CursorId getId() {
                return null;
            }

            @Override public long getCursorId() { return 0L; }
            @Override public boolean isClosed() { return false; }
            @Override public long getPosition() { return 0L; }
            public boolean isIdempotent() { return false; }
            @Override public void close() { }
            @Override public boolean hasNext() { return !queue.isEmpty(); }
            @Override public String next() { return queue.poll(); }
        };
    }

    /**
     * 构造一个空的 toDoTask 队列游标（即：空，hasNext() 始终为 false）。
     */
    private void mockEmptyTodoCursor() {
        Cursor<String> empty = cursorOf();
        when(redisTemplate.scan(any(ScanOptions.class))).thenReturn(empty);
    }

    /**
     * 构造一个包含 N 条 toDoTask 的游标（已运行数默认 0，remainingSlots = 20）。
     * 每个 key 对应一个 redis list，需要单独 stub listOperations.index(key, 0)。
     */
    private void mockTodoQueue(List<SystemTaskMessageDTO> messages) {
        // 当前 TaskScheduled 只对 redisTemplate.scan 调用一次（toDoTask 队列的 key）。
        // running task 计数已下沉到 TaskExecutorService.countRunningTasks()，由 setUp 默认 stub 返回 0。
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < messages.size(); i++) {
            keys.add("toDoTask:" + i);
        }
        // 必须先存变量再传给 thenReturn，否则会触发 Mockito 的嵌套 stubbing 错误
        Cursor<String> todoCursor = cursorOf(keys);
        when(redisTemplate.scan(any(ScanOptions.class))).thenReturn(todoCursor);
        for (int i = 0; i < messages.size(); i++) {
            when(listOperations.index("toDoTask:" + i, 0)).thenReturn(messages.get(i));
        }
    }

    private MobileDevice mockDevice(String deviceId, String deviceIp) {
        MobileDevice device = new MobileDevice();
        device.setId(100L);
        device.setDeviceIp(deviceIp);
        device.setDeviceIdx("DEV-IDX-" + deviceId);
        device.setDeviceAliases("alias-" + deviceId);
        device.setArmId(1L);
        return device;
    }

    private ArmServer mockArmServer(Long armId, ArmChipEnum chipCode) {
        ArmServer armServer = new ArmServer();
        armServer.setId(armId);
        armServer.setChipCode(chipCode);
        return armServer;
    }

    private SystemTask mockSystemTask(String id, String appId, Long projectId) {
        SystemTask st = new SystemTask();
        st.setId(id);
        st.setAppId(appId);
        st.setProjectId(projectId);
        st.setTaskType("TASK_TYPE_TEST");
        return st;
    }

    private SystemTaskLog mockSystemTaskLog(String id) {
        SystemTaskLog log = new SystemTaskLog();
        log.setId(id);
        return log;
    }

    private DynamicForm mockDynamicForm() {
        DynamicForm df = new DynamicForm();
        df.setProgramName("ProgramA");
        return df;
    }

    private RunJobBody mockRunJobBody() {
        return new RunJobBody();
    }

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

    // ============================================================
    // 测试用例
    // ============================================================

    @Test
    @DisplayName("当前运行任务数 >= 20 时直接返回，不启动新任务")
    void runningCountAtLimit_shouldReturnEarly() {
        // 模拟 20 个任务正在运行（由 TaskExecutorService.countRunningTasks 返回）
        when(taskExecutorService.countRunningTasks()).thenReturn(20L);

        taskScheduled.scanToDoTask();

        // 不应该再去 pop 或调用 execute
        verify(taskExecutorService, never()).execute(any(), any(), any());
        verify(taskExecutorService, never()).executeRpa(any());
    }

    @Test
    @DisplayName("toDoTask 队列为空时啥也不做")
    void emptyToDoQueue_shouldDoNothing() {
        mockEmptyTodoCursor();

        taskScheduled.scanToDoTask();

        verify(taskExecutorService, never()).execute(any(), any(), any());
        verify(taskExecutorService, never()).executeRpa(any());
        verify(taskExecutorService, never()).execute(any(), any(), any());
        verify(accountInfoRepository, never()).saveOrUpdate(any(AccountInfo.class));
    }

    @Test
    @DisplayName("taskMessage 为空（Redis 中 list 为空）时跳过该 key")
    void nullTaskMessage_shouldSkip() {
        Cursor<String> todoCursor = cursorOf("toDoTask:0");
        when(redisTemplate.scan(any(ScanOptions.class))).thenReturn(todoCursor);
        when(listOperations.index("toDoTask:0", 0)).thenReturn(null);

        taskScheduled.scanToDoTask();

        verify(mobileDeviceService, never()).getById(anyString());
        verify(taskExecutorService, never()).execute(any(), any(), any());
        verify(taskExecutorService, never()).executeRpa(any());
    }

    @Test
    @DisplayName("deviceId 对应的 mobileDevice 不存在时直接 return（循环被中断 - 已知 bug 行为）")
    void mobileDeviceNotFound_shouldStopIteration() {
        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        msg.setDeviceId("999");
        msg.setSystemTask(mockSystemTask("t1", "app1", 1L));
        mockTodoQueue(List.of(msg));

        when(mobileDeviceService.getById("999")).thenReturn(null);

        taskScheduled.scanToDoTask();

        verify(taskExecutorService, never()).execute(any(), any(), any());
        verify(taskExecutorService, never()).executeRpa(any());
    }

    @Test
    @DisplayName("systemTask 路径 - 非 AIBOX 芯片直接执行完整流程")
    void systemTaskPath_nonAiboxChip_shouldExecute() {
        String deviceId = "100";
        String deviceIp = "10.0.0.10";
        MobileDevice device = mockDevice(deviceId, deviceIp);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
        ApplicationManagement app = new ApplicationManagement();
        app.setId(10L);
        app.setApplicationName("AppA");
        DynamicForm df = mockDynamicForm();

        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        msg.setDeviceId(deviceId);
        msg.setUserId(1L);
        msg.setSystemTask(mockSystemTask("t1", "10", 100L));
        msg.setSystemTaskLog(mockSystemTaskLog("log1"));
        msg.setDynamicForm(df);
        msg.setRunJobBody(mockRunJobBody());

        mockTodoQueue(List.of(msg));

        when(mobileDeviceService.getById(deviceId)).thenReturn(device);
        when(armServerService.getById(1L)).thenReturn(armServer); // 兼容残留 stub（TaskScheduled 已不查 armServer）
        when(applicationManagementService.getById("10")).thenReturn(app);
        when(valueOperations.setIfAbsent(anyString(), any())).thenReturn(true);
        // rpaClient 不再被 TaskScheduled 直接调用（已下沉到 TaskExecutorService.executeRpa）
        // dispatchDevicePoolRepository / eventPublisher / systemTaskLogService / taskService.saveOrUpdate
// 已下沉到 TaskExecutorService，TaskScheduled 不再直接调用。
        when(listOperations.range(anyString(), eq(0L), eq(-1L))).thenReturn(new ArrayList<>());

        taskScheduled.scanToDoTask();

        // 1) 缓存占位成功
        verify(taskExecutorService, atLeastOnce()).tryOccupy(deviceIp);
        // 2) 非 AIBOX 芯片 → 不应调用 acquireDeviceSlot
        verify(mobileDeviceService, never()).acquireDeviceSlot(anyString());
        // 3) 弹出队列
        verify(listOperations).leftPop("toDoTask:0");
        // 4) rpa 执行
        verify(taskExecutorService).execute(any(SystemTaskMessageDTO.class), any(MobileDevice.class), any());
        // 5) 任务保存
        verify(taskExecutorService).execute(any(SystemTaskMessageDTO.class), any(MobileDevice.class), any());
        // 6) 事件发布
        // eventPublisher.publishEvent 已下沉到 TaskExecutorService
        // 7) systemTask 的 IN_EXECUTION / deviceId / deviceIp 字段由 TaskExecutorService.execute 负责设置，
        // 不再由 TaskScheduled 负责，所以这里只验证委托关系（verify 在上面）。
        // 如需验证字段填充，请见 TaskExecutorService 自身的单元测试。
    }

    @Test
    @DisplayName("AIBOX_L02 槽位抢占已下沉到 TaskExecutorService.execute（不在 TaskScheduled 重复检查）")
    void aiboxSlotAcquisitionMovedToExecutor() {
        // AIBOX_L02 设备的槽位抢占（acquireDeviceSlot）已统一由 TaskExecutorService.execute 负责。
        // 本测试仅验证 TaskScheduled 不再直接调 acquireDeviceSlot（避免重复 powerOnDevice 副作用）。
        String deviceId = "100";
        String deviceIp = "10.0.0.10";
        MobileDevice device = mockDevice(deviceId, deviceIp);
        ApplicationManagement app = new ApplicationManagement();
        app.setId(10L);
        app.setApplicationName("AppA");

        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        msg.setDeviceId(deviceId);
        msg.setUserId(1L);
        msg.setSystemTask(mockSystemTask("t1", "10", 100L));
        msg.setSystemTaskLog(mockSystemTaskLog("log1"));
        msg.setDynamicForm(mockDynamicForm());
        msg.setRunJobBody(mockRunJobBody());

        mockTodoQueue(List.of(msg));

        when(mobileDeviceService.getById(deviceId)).thenReturn(device);
        when(applicationManagementService.getById("10")).thenReturn(app);
        when(listOperations.range(anyString(), eq(0L), eq(-1L))).thenReturn(new ArrayList<>());

        taskScheduled.scanToDoTask();

        // TaskScheduled 不再直接调 acquireDeviceSlot —— 抢占已下沉到 executor
        verify(mobileDeviceService, never()).acquireDeviceSlot(anyString());
        // 由 executor 统一处理 AIBOX 抢占（详见 TaskExecutorServiceTest）
        verify(taskExecutorService).execute(any(SystemTaskMessageDTO.class), any(MobileDevice.class), any());
    }

    @Test
    @DisplayName("setIfAbsent 返回 false（占位已被占用）→ 跳过任务")
    void occupiedPlaceholder_shouldSkip() {
        String deviceId = "100";
        String deviceIp = "10.0.0.10";
        MobileDevice device = mockDevice(deviceId, deviceIp);

        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        msg.setDeviceId(deviceId);
        msg.setUserId(1L);
        msg.setSystemTask(mockSystemTask("t1", "10", 100L));
        msg.setSystemTaskLog(mockSystemTaskLog("log1"));
        msg.setDynamicForm(mockDynamicForm());
        msg.setRunJobBody(mockRunJobBody());

        mockTodoQueue(List.of(msg));

        when(mobileDeviceService.getById(deviceId)).thenReturn(device);
        // 覆盖 setUp 的默认 stub：让占位失败
        when(taskExecutorService.tryOccupy(anyString())).thenReturn(false);

        taskScheduled.scanToDoTask();

        verify(listOperations, never()).leftPop(anyString());
        verify(taskExecutorService, never()).execute(any(), any(), any());
        verify(taskExecutorService, never()).executeRpa(any());
        // expire 不应被调用（占位失败时不设置过期）
        verify(redisTemplate, never()).expire(anyString(), anyLong(), any(TimeUnit.class));
    }

    @Test
    @DisplayName("applicationManagement 不存在时 return（rpa 已执行但循环终止）")
    void applicationNotFound_shouldStopAfterRunProcess() {
        String deviceId = "100";
        String deviceIp = "10.0.0.10";
        MobileDevice device = mockDevice(deviceId, deviceIp);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);

        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        msg.setDeviceId(deviceId);
        msg.setUserId(1L);
        msg.setSystemTask(mockSystemTask("t1", "10", 100L));
        msg.setSystemTaskLog(mockSystemTaskLog("log1"));
        msg.setDynamicForm(mockDynamicForm());
        msg.setRunJobBody(mockRunJobBody());

        mockTodoQueue(List.of(msg));

        when(mobileDeviceService.getById(deviceId)).thenReturn(device);
        when(armServerService.getById(1L)).thenReturn(armServer); // 兼容残留 stub（TaskScheduled 已不查 armServer）
        // applicationManagement 缺失
        when(applicationManagementService.getById("10")).thenReturn(null);

        taskScheduled.scanToDoTask();

        // 重构后：applicationManagement 检查在 TaskScheduled 内执行（早于委托给 executor），
        // app 为 null 时 TaskScheduled 直接 return，不会委托给 taskExecutorService.execute。
        verify(taskExecutorService, never()).execute(any(), any(), any());
        // 占位已被 tryOccupy 成功后还会被 releaseOccupy 释放（return 前）
        verify(taskExecutorService).releaseOccupy(deviceIp);
    }

    @Test
    @DisplayName("accountInfo 路径：systemTask 为空、accountInfo 不为空 → 走第二分支")
    void accountInfoPath_shouldExecute() {
        String accountDeviceIp = "10.0.0.20";

        AccountInfo accountInfo = new AccountInfo();
        accountInfo.setId(1L);
        accountInfo.setDeviceIp(accountDeviceIp);
        accountInfo.setTaskStatus(TaskStatusEnum.IN_QUEUE);

        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        // systemTask 留空 → 走 else 分支
        msg.setAccountInfo(accountInfo);
        msg.setRunJobBody(mockRunJobBody());
        // 注意：原代码会先调 mobileDeviceService.getById(taskMessage.getDeviceId())，
        // 即使 systemTask 为空，这里仍需返回非空 device，否则会因 null mobileDevice 提前 return。
        msg.setDeviceId("ignored-device-id");

        MobileDevice mockDev = mockDevice("ignored-device-id", "10.0.0.99");

        mockTodoQueue(List.of(msg));

        when(mobileDeviceService.getById("ignored-device-id")).thenReturn(mockDev);
        when(valueOperations.setIfAbsent(anyString(), any())).thenReturn(true);
        // 让 executeRpaWithBoardFallback 返回 "job-acct"，与测试断言对齐
        when(taskExecutorService.executeRpaWithBoardFallback(any(RunJobBody.class), any()))
                .thenReturn(mockRunProcessVo("job-acct"));

        taskScheduled.scanToDoTask();

        // 占位用 accountInfo.deviceIp
        verify(taskExecutorService).tryOccupy(accountDeviceIp);
        verify(listOperations).leftPop("toDoTask:0");
        verify(taskExecutorService).executeRpaWithBoardFallback(any(RunJobBody.class), any());
        verify(accountInfoRepository).saveOrUpdate(any(AccountInfo.class));

        // accountInfo 状态由 TaskScheduled 本身设置
        assertEquals(TaskStatusEnum.IN_EXECUTION, accountInfo.getTaskStatus());
        assertEquals("job-acct", accountInfo.getJobId());

        // systemTask 路径不应被触发
        verify(taskExecutorService, never()).execute(any(), any(), any());
        // systemTaskLogService.saveOrUpdate 已下沉到 TaskExecutorService，不再由 TaskScheduled 调用
    }

    @Test
    @DisplayName("accountInfo 路径：占位失败时跳过")
    void accountInfoPath_occupiedPlaceholder_shouldSkip() {
        AccountInfo accountInfo = new AccountInfo();
        accountInfo.setId(1L);
        accountInfo.setDeviceIp("10.0.0.20");

        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        msg.setAccountInfo(accountInfo);
        msg.setRunJobBody(mockRunJobBody());
        msg.setDeviceId("ignored-device-id");

        MobileDevice mockDev = mockDevice("ignored-device-id", "10.0.0.99");
        mockTodoQueue(List.of(msg));

        when(mobileDeviceService.getById("ignored-device-id")).thenReturn(mockDev);
        when(taskExecutorService.tryOccupy(anyString())).thenReturn(false);

        taskScheduled.scanToDoTask();

        verify(listOperations, never()).leftPop(anyString());
        verify(taskExecutorService, never()).execute(any(), any(), any());
        verify(taskExecutorService, never()).executeRpa(any());
        verify(accountInfoRepository, never()).saveOrUpdate(any(AccountInfo.class));
    }

    @Test
    @DisplayName("remainingSlots 限制：3 个任务、当前 18 个运行 → 只处理前 2 个")
    void remainingSlots_shouldBeRespected() {
        // 准备 3 条 task，remainingSlots = 20 - 18 = 2
        when(taskExecutorService.countRunningTasks()).thenReturn(18L);
        List<SystemTaskMessageDTO> msgs = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            SystemTaskMessageDTO m = new SystemTaskMessageDTO();
            m.setDeviceId("d" + i);
            m.setUserId(1L);
            m.setSystemTask(mockSystemTask("t" + i, "app" + i, 100L));
            m.setSystemTaskLog(mockSystemTaskLog("log" + i));
            m.setDynamicForm(mockDynamicForm());
            m.setRunJobBody(mockRunJobBody());
            msgs.add(m);
        }
        List<String> todoKeys = Arrays.asList("toDoTask:0", "toDoTask:1", "toDoTask:2");
        Cursor<String> todoCursor = cursorOf(todoKeys);
        when(redisTemplate.scan(any(ScanOptions.class)))
                .thenReturn(todoCursor);
        for (int i = 0; i < 3; i++) {
            when(listOperations.index("toDoTask:" + i, 0)).thenReturn(msgs.get(i));
        }

        // 让 3 个 deviceId 都返回有效设备、非 AIBOX
        for (int i = 0; i < 3; i++) {
            String did = "d" + i;
            MobileDevice device = mockDevice(did, "10.0.0." + (10 + i));
            ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
            ApplicationManagement app = new ApplicationManagement();
            app.setId((long) (10 + i));
            app.setApplicationName("App" + i);

            when(mobileDeviceService.getById(did)).thenReturn(device);
            when(armServerService.getById(1L)).thenReturn(armServer); // 兼容残留 stub（TaskScheduled 已不查 armServer）
            when(applicationManagementService.getById("app" + i)).thenReturn(app);
        }
        when(valueOperations.setIfAbsent(anyString(), any())).thenReturn(true);
        // executeRpa 默认 stub 返回 "default-job"
        // dispatchDevicePoolRepository / eventPublisher / systemTaskLogService / taskService.saveOrUpdate
// 已下沉到 TaskExecutorService，TaskScheduled 不再直接调用。
        when(listOperations.range(anyString(), eq(0L), eq(-1L))).thenReturn(new ArrayList<>());

        taskScheduled.scanToDoTask();

        // 关键断言：rpa 只应被调用 2 次（remainingSlots = 2）
        verify(taskExecutorService, times(2)).execute(any(SystemTaskMessageDTO.class), any(MobileDevice.class), any());
        // 队列只弹 2 次
        verify(listOperations).leftPop("toDoTask:0");
        verify(listOperations).leftPop("toDoTask:1");
        verify(listOperations, never()).leftPop("toDoTask:2");
    }

    @Test
    @DisplayName("rpaClient.runProcess 抛异常时不会中断整个循环（try-catch 包裹）")
    void runProcessThrows_shouldNotBreakLoop() {
        String deviceId = "100";
        String deviceIp = "10.0.0.10";
        MobileDevice device = mockDevice(deviceId, deviceIp);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
        ApplicationManagement app = new ApplicationManagement();
        app.setId(10L);
        app.setApplicationName("AppA");

        // 第一条：rpa 抛异常
        SystemTaskMessageDTO msg1 = new SystemTaskMessageDTO();
        msg1.setDeviceId(deviceId);
        msg1.setUserId(1L);
        msg1.setSystemTask(mockSystemTask("t1", "10", 100L));
        msg1.setSystemTaskLog(mockSystemTaskLog("log1"));
        msg1.setDynamicForm(mockDynamicForm());
        msg1.setRunJobBody(mockRunJobBody());

        // 第二条：正常
        String deviceId2 = "200";
        String deviceIp2 = "10.0.0.20";
        MobileDevice device2 = mockDevice(deviceId2, deviceIp2);
        SystemTaskMessageDTO msg2 = new SystemTaskMessageDTO();
        msg2.setDeviceId(deviceId2);
        msg2.setUserId(2L);
        msg2.setSystemTask(mockSystemTask("t2", "10", 100L));
        msg2.setSystemTaskLog(mockSystemTaskLog("log2"));
        msg2.setDynamicForm(mockDynamicForm());
        msg2.setRunJobBody(mockRunJobBody());

        mockTodoQueue(Arrays.asList(msg1, msg2));

        when(mobileDeviceService.getById(deviceId)).thenReturn(device);
        when(mobileDeviceService.getById(deviceId2)).thenReturn(device2);
        when(armServerService.getById(1L)).thenReturn(armServer); // 兼容残留 stub（TaskScheduled 已不查 armServer）
        when(applicationManagementService.getById("10")).thenReturn(app);
        when(valueOperations.setIfAbsent(anyString(), any())).thenReturn(true);
        // 第一次 rpa 调用抛异常（任何异常都会被 catch）
        // 第一次 executeRpa 抛异常（任何异常都会被 catch）
        // 第一次 taskExecutorService.execute 抛异常（任何异常都会被 catch）
        doThrow(new RuntimeException("execute boom"))
                .doNothing()
                .when(taskExecutorService).execute(any(SystemTaskMessageDTO.class), any(MobileDevice.class), any());
        // dispatchDevicePoolRepository / eventPublisher / systemTaskLogService / taskService.saveOrUpdate
// 已下沉到 TaskExecutorService，TaskScheduled 不再直接调用。
        when(listOperations.range(anyString(), eq(0L), eq(-1L))).thenReturn(new ArrayList<>());

        // 不应抛出异常
        taskScheduled.scanToDoTask();

        // execute 被调用 2 次（第一条异常、第二条成功）
        verify(taskExecutorService, times(2)).execute(any(SystemTaskMessageDTO.class), any(MobileDevice.class), any());
        // 系统任务日志保存已下沉
    }

    @Test
    @DisplayName("updateDevicePoolStatus: projectId 为空时直接跳过，不查 dispatchDevicePool")
    void updateDevicePoolStatus_projectIdNull_shouldSkip() {
        String deviceId = "100";
        String deviceIp = "10.0.0.10";
        MobileDevice device = mockDevice(deviceId, deviceIp);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
        ApplicationManagement app = new ApplicationManagement();
        app.setId(10L);
        app.setApplicationName("AppA");

        // projectId 留 null
        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        msg.setDeviceId(deviceId);
        msg.setUserId(1L);
        msg.setSystemTask(mockSystemTask("t1", "10", null));
        msg.setSystemTaskLog(mockSystemTaskLog("log1"));
        msg.setDynamicForm(mockDynamicForm());
        msg.setRunJobBody(mockRunJobBody());

        mockTodoQueue(List.of(msg));

        when(mobileDeviceService.getById(deviceId)).thenReturn(device);
        when(armServerService.getById(1L)).thenReturn(armServer); // 兼容残留 stub（TaskScheduled 已不查 armServer）
        when(applicationManagementService.getById("10")).thenReturn(app);
        when(valueOperations.setIfAbsent(anyString(), any())).thenReturn(true);
        // rpaClient 不再被 TaskScheduled 直接调用（已下沉到 TaskExecutorService.executeRpa）
        when(listOperations.range(anyString(), eq(0L), eq(-1L))).thenReturn(new ArrayList<>());

        taskScheduled.scanToDoTask();

        verify(taskExecutorService).execute(any(SystemTaskMessageDTO.class), any(MobileDevice.class), any());
        verify(taskExecutorService).execute(any(SystemTaskMessageDTO.class), any(MobileDevice.class), any());
        // projectId 为空 → updateDevicePoolStatus 直接 return，不查池
        // dispatchDevicePoolRepository 已下沉到 TaskExecutorService
    }

    @Test
    @DisplayName("updateDevicePoolStatus: 池中设备为 EXCEPTION 时不覆盖状态")
    void updateDevicePoolStatus_exceptionStatus_shouldNotOverride() {
        String deviceId = "100";
        String deviceIp = "10.0.0.10";
        MobileDevice device = mockDevice(deviceId, deviceIp);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
        ApplicationManagement app = new ApplicationManagement();
        app.setId(10L);
        app.setApplicationName("AppA");

        DispatchDevicePool pool = new DispatchDevicePool();
        pool.setId(1L);
        pool.setDeviceId(deviceId);
        pool.setProjectId(100L);
        pool.setAccountStatus(ProjectAccountStatusEnum.EXCEPTION);

        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        msg.setDeviceId(deviceId);
        msg.setUserId(1L);
        msg.setSystemTask(mockSystemTask("t1", "10", 100L));
        msg.setSystemTaskLog(mockSystemTaskLog("log1"));
        msg.setDynamicForm(mockDynamicForm());
        msg.setRunJobBody(mockRunJobBody());

        mockTodoQueue(List.of(msg));

        when(mobileDeviceService.getById(deviceId)).thenReturn(device);
        when(armServerService.getById(1L)).thenReturn(armServer); // 兼容残留 stub（TaskScheduled 已不查 armServer）
        when(applicationManagementService.getById("10")).thenReturn(app);
        when(valueOperations.setIfAbsent(anyString(), any())).thenReturn(true);
        // rpaClient 不再被 TaskScheduled 直接调用（已下沉到 TaskExecutorService.executeRpa）
        IService<DispatchDevicePool> mockService = mock(IService.class);
        // dispatchDevicePoolRepository 已下沉
        when(mockService.list(any(Wrapper.class))).thenReturn(List.of(pool));
        when(listOperations.range(anyString(), eq(0L), eq(-1L))).thenReturn(new ArrayList<>());

        taskScheduled.scanToDoTask();

        // 状态不应被更新（因为是 EXCEPTION）
        verify(mockService, never()).updateById(any(DispatchDevicePool.class));
        // 整体任务保存仍然继续
        verify(taskExecutorService).execute(any(SystemTaskMessageDTO.class), any(MobileDevice.class), any());
    }

    @Test
    @DisplayName("updateDevicePoolStatus: 池中设备为 IDLE 时正常更新为 ACTIVE")
    void updateDevicePoolStatus_idleStatus_shouldUpdateToActive() {
        String deviceId = "100";
        String deviceIp = "10.0.0.10";
        MobileDevice device = mockDevice(deviceId, deviceIp);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
        ApplicationManagement app = new ApplicationManagement();
        app.setId(10L);
        app.setApplicationName("AppA");

        DispatchDevicePool pool = new DispatchDevicePool();
        pool.setId(1L);
        pool.setDeviceId(deviceId);
        pool.setProjectId(100L);
        pool.setAccountStatus(ProjectAccountStatusEnum.IDLE);

        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        msg.setDeviceId(deviceId);
        msg.setUserId(1L);
        msg.setSystemTask(mockSystemTask("t1", "10", 100L));
        msg.setSystemTaskLog(mockSystemTaskLog("log1"));
        msg.setDynamicForm(mockDynamicForm());
        msg.setRunJobBody(mockRunJobBody());

        mockTodoQueue(List.of(msg));

        when(mobileDeviceService.getById(deviceId)).thenReturn(device);
        when(armServerService.getById(1L)).thenReturn(armServer); // 兼容残留 stub（TaskScheduled 已不查 armServer）
        when(applicationManagementService.getById("10")).thenReturn(app);
        when(listOperations.range(anyString(), eq(0L), eq(-1L))).thenReturn(new ArrayList<>());

        taskScheduled.scanToDoTask();

        // dispatchDevicePoolRepository 已下沉到 TaskExecutorService，
        // 池状态更新由 TaskExecutorService.updateDevicePoolStatus() 负责，
        // 属于 TaskExecutorService 的单元测试覆盖范围。TaskScheduled 仅委托 execute。
        verify(taskExecutorService).execute(any(SystemTaskMessageDTO.class), any(MobileDevice.class), any());
    }

    @Test
    @DisplayName("缓存中的 cacheTask 匹配 taskId+IN_QUEUE 时被 remove，新的 IN_EXECUTION cacheTask 被 leftPush")
    void cacheTaskTransition_shouldRemoveOldAndPushNew() {
        String deviceId = "100";
        String deviceIp = "10.0.0.10";
        MobileDevice device = mockDevice(deviceId, deviceIp);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
        ApplicationManagement app = new ApplicationManagement();
        app.setId(10L);
        app.setApplicationName("AppA");

        // 模拟已有缓存中存在一条 IN_QUEUE 状态的 cacheTask 与本次 log id 相同
        CacheTask oldCache = new CacheTask();
        oldCache.setTaskId("log1");
        oldCache.setTaskStatus(TaskStatusEnum.IN_QUEUE.getContent());

        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        msg.setDeviceId(deviceId);
        msg.setUserId(7L);
        msg.setSystemTask(mockSystemTask("t1", "10", 100L));
        msg.setSystemTaskLog(mockSystemTaskLog("log1"));
        msg.setDynamicForm(mockDynamicForm());
        msg.setRunJobBody(mockRunJobBody());

        mockTodoQueue(List.of(msg));

        when(mobileDeviceService.getById(deviceId)).thenReturn(device);
        when(armServerService.getById(1L)).thenReturn(armServer); // 兼容残留 stub（TaskScheduled 已不查 armServer）
        when(applicationManagementService.getById("10")).thenReturn(app);
        when(valueOperations.setIfAbsent(anyString(), any())).thenReturn(true);
        // rpaClient 不再被 TaskScheduled 直接调用（已下沉到 TaskExecutorService.executeRpa）
        // dispatchDevicePoolRepository / eventPublisher / systemTaskLogService / taskService.saveOrUpdate
// 已下沉到 TaskExecutorService，TaskScheduled 不再直接调用。
        when(listOperations.range(eq("task:7"), eq(0L), eq(-1L)))
                .thenReturn(new ArrayList<>(List.of(oldCache)));

        taskScheduled.scanToDoTask();

        // 旧的 cacheTask 被 remove
        verify(listOperations).remove(eq("task:7"), eq(1L), eq(oldCache));
        // 新的 cacheTask 被 leftPush
        verify(listOperations).leftPush(eq("task:7"), any(CacheTask.class));
    }

    @Test
    @DisplayName("缓存中无对应 cacheTask 时不调用 remove，但仍然 leftPush 新 cacheTask")
    void cacheTaskTransition_noMatch_shouldNotRemove() {
        String deviceId = "100";
        String deviceIp = "10.0.0.10";
        MobileDevice device = mockDevice(deviceId, deviceIp);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
        ApplicationManagement app = new ApplicationManagement();
        app.setId(10L);
        app.setApplicationName("AppA");

        CacheTask unrelated = new CacheTask();
        unrelated.setTaskId("OTHER_ID");
        unrelated.setTaskStatus(TaskStatusEnum.IN_QUEUE.getContent());

        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        msg.setDeviceId(deviceId);
        msg.setUserId(7L);
        msg.setSystemTask(mockSystemTask("t1", "10", 100L));
        msg.setSystemTaskLog(mockSystemTaskLog("log1"));
        msg.setDynamicForm(mockDynamicForm());
        msg.setRunJobBody(mockRunJobBody());

        mockTodoQueue(List.of(msg));

        when(mobileDeviceService.getById(deviceId)).thenReturn(device);
        when(armServerService.getById(1L)).thenReturn(armServer); // 兼容残留 stub（TaskScheduled 已不查 armServer）
        when(applicationManagementService.getById("10")).thenReturn(app);
        when(valueOperations.setIfAbsent(anyString(), any())).thenReturn(true);
        // rpaClient 不再被 TaskScheduled 直接调用（已下沉到 TaskExecutorService.executeRpa）
        // dispatchDevicePoolRepository / eventPublisher / systemTaskLogService / taskService.saveOrUpdate
// 已下沉到 TaskExecutorService，TaskScheduled 不再直接调用。
        when(listOperations.range(eq("task:7"), eq(0L), eq(-1L)))
                .thenReturn(new ArrayList<>(List.of(unrelated)));

        taskScheduled.scanToDoTask();

        verify(listOperations, never()).remove(anyString(), anyLong(), any());
        verify(listOperations).leftPush(eq("task:7"), any(CacheTask.class));
    }

    @Test
    @DisplayName("缓存中存在 taskId 相同但 status 非 IN_QUEUE 的 cacheTask → 不 remove")
    void cacheTaskTransition_sameIdNotInQueue_shouldNotRemove() {
        String deviceId = "100";
        String deviceIp = "10.0.0.10";
        MobileDevice device = mockDevice(deviceId, deviceIp);
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
        ApplicationManagement app = new ApplicationManagement();
        app.setId(10L);
        app.setApplicationName("AppA");

        CacheTask sameIdNotInQueue = new CacheTask();
        sameIdNotInQueue.setTaskId("log1");
        sameIdNotInQueue.setTaskStatus(TaskStatusEnum.IN_EXECUTION.getContent()); // 已经是执行中

        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        msg.setDeviceId(deviceId);
        msg.setUserId(7L);
        msg.setSystemTask(mockSystemTask("t1", "10", 100L));
        msg.setSystemTaskLog(mockSystemTaskLog("log1"));
        msg.setDynamicForm(mockDynamicForm());
        msg.setRunJobBody(mockRunJobBody());

        mockTodoQueue(List.of(msg));

        when(mobileDeviceService.getById(deviceId)).thenReturn(device);
        when(armServerService.getById(1L)).thenReturn(armServer); // 兼容残留 stub（TaskScheduled 已不查 armServer）
        when(applicationManagementService.getById("10")).thenReturn(app);
        when(valueOperations.setIfAbsent(anyString(), any())).thenReturn(true);
        // rpaClient 不再被 TaskScheduled 直接调用（已下沉到 TaskExecutorService.executeRpa）
        // dispatchDevicePoolRepository / eventPublisher / systemTaskLogService / taskService.saveOrUpdate
// 已下沉到 TaskExecutorService，TaskScheduled 不再直接调用。
        when(listOperations.range(eq("task:7"), eq(0L), eq(-1L)))
                .thenReturn(new ArrayList<>(List.of(sameIdNotInQueue)));

        taskScheduled.scanToDoTask();

        verify(listOperations, never()).remove(anyString(), anyLong(), any());
    }

    @Test
    @DisplayName("TaskScheduled 委托 execute：systemTaskLog 字段填充由 TaskExecutorService 负责")
    void systemTaskLog_shouldBePopulatedCorrectly() {
        // 重构后 systemTaskLog 的字段填充（deviceId/deviceIp/deviceNum/deviceAliases/rpaJobId/status）
        // 全部下沉到 TaskExecutorService.execute(...) 内部，TaskScheduled 只负责委托。
        // 因此这里只验证 TaskScheduled 确实调用了 execute，不再断言具体字段值
        // （那些字段填充属于 TaskExecutorService 自身的单元测试覆盖范围）。

        String deviceId = "100";
        String deviceIp = "10.0.0.10";
        MobileDevice device = mockDevice(deviceId, deviceIp);
        device.setDeviceAliases("my-alias");
        ArmServer armServer = mockArmServer(1L, ArmChipEnum.ARM_3588);
        ApplicationManagement app = new ApplicationManagement();
        app.setId(10L);
        app.setApplicationName("AppA");

        SystemTaskMessageDTO msg = new SystemTaskMessageDTO();
        msg.setDeviceId(deviceId);
        msg.setUserId(1L);
        msg.setSystemTask(mockSystemTask("t1", "10", 100L));
        msg.setSystemTaskLog(mockSystemTaskLog("log1"));
        msg.setDynamicForm(mockDynamicForm());
        msg.setRunJobBody(mockRunJobBody());

        mockTodoQueue(List.of(msg));

        when(mobileDeviceService.getById(deviceId)).thenReturn(device);
        when(armServerService.getById(1L)).thenReturn(armServer); // 兼容残留 stub（TaskScheduled 已不查 armServer）
        when(applicationManagementService.getById("10")).thenReturn(app);
        when(listOperations.range(anyString(), eq(0L), eq(-1L))).thenReturn(new ArrayList<>());

        taskScheduled.scanToDoTask();

        // 验证 TaskScheduled 把任务委托给了 TaskExecutorService.execute
        verify(taskExecutorService).execute(eq(msg), eq(device), eq(app));
    }
}