package cn.callfans.social.api.config.server.impl.dispatch.assignment;

import cn.callfans.social.api.config.api.dto.dispatch.FirePlan;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceAssignmentService;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceBusyPolicy;
import cn.callfans.social.api.config.server.impl.dispatch.DispatchConstants;
import cn.callfans.social.api.config.server.impl.dispatch.RcReservedDeviceRegistry;
import cn.callfans.social.api.config.server.impl.dispatch.RpaExecutionService;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.content.ContentScheduleService;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.ACTIVE;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.DISABLED;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.IDLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 第 7A 批：R8（内容派单忙/排队/冷却）、R17（强绑/事件绑定设备过滤禁用与忙）、R19（RC 保留设备排除）、R16 端到端分层。 */
class P7aContentDeviceTest {

    private FakeDispatchDb db;
    private ContentScheduleService content;
    private DispatchEvent event;
    private DispatchProject project;

    @BeforeEach
    void setUp() {
        db = new FakeDispatchDb();
        content = new ContentScheduleService(null, null, null, null, null);
        FakeDispatchDb.inject(content, "dispatchDevicePoolRepository", db.poolRepo);
        FakeDispatchDb.inject(content, "dispatchJobTaskRepository", db.taskRepo);
        FakeDispatchDb.inject(content, "eventStrategyRepository", db.strategyRepo);
        FakeDispatchDb.inject(content, "deviceBusyPolicy", db.busyPolicy());
        event = db.event(EventTypeEnum.EVENT);
        project = db.project();
    }

    private Object invoke(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method m = target.getClass().getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(target, args);
    }

    // ------------------------------------------------------------ R8 DeviceBusyPolicy

    @Test
    @DisplayName("R8 DeviceBusyPolicy：findBusyDeviceIds 仍只认 IN_EXECUTION；findBusyOrQueuedDeviceIds 另含 BE_EXECUTED / IN_QUEUE")
    void busyOrQueuedDefinition() {
        for (long id = 1; id <= 5; id++) db.addDevice(id, IDLE, 0);
        db.addTask(1, 9L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null);
        db.addTask(2, 9L, TaskStatusEnum.BE_EXECUTED, LocalDateTime.now(), null);
        db.addTask(3, 9L, TaskStatusEnum.IN_QUEUE, LocalDateTime.now(), null);
        db.addTask(4, 9L, TaskStatusEnum.SUCCESS, LocalDateTime.now(), LocalDateTime.now());
        DeviceBusyPolicy p = db.busyPolicy();
        List<String> all = List.of("1", "2", "3", "4", "5");
        assertEquals(Set.of("1"), p.findBusyDeviceIds(all));
        assertEquals(Set.of("1", "2", "3"), p.findBusyOrQueuedDeviceIds(all));
    }

    @Test
    @DisplayName("R8 内容选设备：BE_EXECUTED / IN_QUEUE 的设备也不入选（旧：只排除 IN_EXECUTION）")
    void pickSkipsQueuedDevices() throws Exception {
        for (long id = 1; id <= 4; id++) db.addDevice(id, IDLE, 0);
        db.addTask(1, 99L, TaskStatusEnum.BE_EXECUTED, LocalDateTime.now(), null);
        db.addTask(2, 99L, TaskStatusEnum.IN_QUEUE, LocalDateTime.now(), null);
        @SuppressWarnings("unchecked")
        List<String> picked = (List<String>) invoke(content, "pickIdleDevicesNoStatus",
                new Class<?>[]{DispatchEvent.class, DispatchProject.class, int.class, Set.class}, event, project, 10, Set.of());
        assertEquals(Set.of("3", "4"), Set.copyOf(picked));
    }

    // ------------------------------------------------------------ R8 fire 前等待

    private long waitMs(String deviceId) throws Exception {
        return (long) invoke(content, "deviceFireWaitMs",
                new Class<?>[]{DispatchEvent.class, DispatchProject.class, String.class}, event, project, deviceId);
    }

    private void lastTask(DispatchJobTask t) {
        when(db.taskSvc.getOne(any(Wrapper.class))).thenReturn(t);
    }

    @Test
    @DisplayName("R8 设备数<循环数：同机上一条刚结束（<20s 默认间隔）→ 需要等待；超过间隔 → 放行（旧：无冷却，立即连发）")
    void sameDeviceBackToBackWaits() throws Exception {
        db.addDevice(1, ACTIVE, 0);
        lastTask(db.addTask(1, FakeDispatchDb.EVENT_ID, TaskStatusEnum.SUCCESS,
                LocalDateTime.now().minusSeconds(30), LocalDateTime.now().minusSeconds(5)));
        long w = waitMs("1");
        assertTrue(w >= DispatchConstants.CONTENT_FIRE_DEFER_MIN_MS && w <= DispatchConstants.CONTENT_DEVICE_MIN_INTERVAL_SECONDS * 1000L,
                "w=" + w);
        db.tasks.clear();
        lastTask(db.addTask(1, FakeDispatchDb.EVENT_ID, TaskStatusEnum.SUCCESS,
                LocalDateTime.now().minusSeconds(90), LocalDateTime.now().minusSeconds(60)));
        assertEquals(0L, waitMs("1"));
    }

    @Test
    @DisplayName("R8 操作频率：事件配了 operationFrequency 时用其间隔（MED=10s 默认）而非 20s 兜底")
    void usesEventOperationFrequency() throws Exception {
        db.addDevice(1, ACTIVE, 0);
        db.strategy(cn.callfans.social.api.config.api.enums.EventStrategyEnum.BEHAVIOR_STRATEGY,
                java.util.Map.of("operationFrequency", java.util.Map.of("type", "LOW_FREQ")));
        lastTask(db.addTask(1, FakeDispatchDb.EVENT_ID, TaskStatusEnum.SUCCESS,
                LocalDateTime.now().minusSeconds(60), LocalDateTime.now().minusSeconds(30)));
        // LOW_FREQ=180s*jitter：30s 前结束仍在冷却；兜底 20s 则已放行
        assertTrue(waitMs("1") > 20_000L);
    }

    @Test
    @DisplayName("R8 设备在队列中 / 待执行（BE_EXECUTED）→ 需要等待")
    void queuedDeviceWaits() throws Exception {
        db.addDevice(1, ACTIVE, 0);
        db.addTask(1, 77L, TaskStatusEnum.BE_EXECUTED, LocalDateTime.now(), null);
        assertEquals(DispatchConstants.CONTENT_FIRE_DEFER_MIN_MS, waitMs("1"));
    }

    // ------------------------------------------------------------ R17

    @Test
    @DisplayName("R17 强绑设备：已禁用的剔除（旧：强绑设备不做任何过滤）")
    void disabledStrongBoundRemoved() throws Exception {
        db.addDevice(1, IDLE, 0);
        db.addDevice(2, DISABLED, 0);
        @SuppressWarnings("unchecked")
        Set<String> disabled = (Set<String>) invoke(content, "findDisabledDeviceIds",
                new Class<?>[]{DispatchProject.class, java.util.Collection.class}, project, List.of("1", "2"));
        assertEquals(Set.of("2"), disabled);
    }

    @Test
    @DisplayName("R17 事件绑定设备：禁用与忙/排队的剔除，保持顺序")
    void eventBoundFiltersDisabledAndBusy() throws Exception {
        for (long id = 1; id <= 4; id++) db.addDevice(id, IDLE, 0);
        db.pool.get(1).setAccountStatus(DISABLED);                       // 2 禁用
        db.addTask(3, 99L, TaskStatusEnum.IN_QUEUE, LocalDateTime.now(), null); // 3 排队
        @SuppressWarnings("unchecked")
        List<String> r = (List<String>) invoke(content, "filterEventBoundUsable",
                new Class<?>[]{DispatchProject.class, List.class}, project, List.of("1", "2", "3", "4"));
        assertEquals(List.of("1", "4"), r);
    }

    private RpaExecutionService rpa() {
        RpaExecutionService rpa = new RpaExecutionService();
        FakeDispatchDb.inject(rpa, "dispatchDevicePoolRepository", db.poolRepo);
        FakeDispatchDb.inject(rpa, "dispatchEventDeviceRepository", db.bindingRepo);
        FakeDispatchDb.inject(rpa, "deviceBusyPolicy", db.busyPolicy());
        return rpa;
    }

    private DispatchDevicePool resolve(RpaExecutionService rpa, String deviceId) throws Exception {
        FirePlan plan = FirePlan.builder().deviceId(deviceId).deviceIp("x").topicId("t").dispatchContent("c").build();
        return (DispatchDevicePool) invoke(rpa, "resolveDevicePoolForFire",
                new Class<?>[]{DispatchProject.class, DispatchEvent.class, FirePlan.class}, project, event, plan);
    }

    @Test
    @DisplayName("R17 开火前再判：指定设备 DISABLED 绝不派（旧：直接返回指定设备）；随机兜底也不选禁用/忙设备")
    void fireNeverUsesDisabled() throws Exception {
        db.addDevice(1, DISABLED, 0);
        db.addDevice(2, IDLE, 0);
        db.addDevice(3, IDLE, 0);
        db.addTask(3, 99L, TaskStatusEnum.BE_EXECUTED, LocalDateTime.now(), null);
        // 指定 1（禁用）→ 不返回 1；落到项目池随机：2 可用，3 排队被排除
        for (int i = 0; i < 20; i++) {
            DispatchDevicePool got = resolve(rpa(), "1");
            assertEquals("2", got.getDeviceId());
        }
        // 指定 2（正常）→ 原样返回
        assertEquals("2", resolve(rpa(), "2").getDeviceId());
    }

    @Test
    @DisplayName("R17 开火前再判：全是禁用设备 → null（未派出）")
    void fireReturnsNullWhenOnlyDisabled() throws Exception {
        db.addDevice(1, DISABLED, 0);
        assertNull(resolve(rpa(), "1"));
    }

    // ------------------------------------------------------------ R19

    @Test
    @DisplayName("R19 事件选设备（设备池分支）排除 RC 保留设备（旧：保留设备 IDLE 后会被选走）；水位入场不受影响")
    void poolBranchExcludesRcReserved() {
        for (long id = 1; id <= 4; id++) db.addDevice(id, IDLE, (int) id);
        DeviceAssignmentService service = new DeviceAssignmentService();
        FakeDispatchDb.inject(service, "dispatchDevicePoolRepository", db.poolRepo);
        FakeDispatchDb.inject(service, "dispatchProjectRepository", db.projectRepo);
        FakeDispatchDb.inject(service, "dispatchJobTaskRepository", db.taskRepo);
        FakeDispatchDb.inject(service, "dispatchEventDeviceRepository", db.bindingRepo);
        FakeDispatchDb.inject(service, "eventStrategyRepository", db.strategyRepo);
        FakeDispatchDb.inject(service, "dispatchTopicDeviceRepository", db.topicRepo);
        FakeDispatchDb.inject(service, "deviceStatusService", db.statusService(mock(ApplicationEventPublisher.class)));
        FakeDispatchDb.inject(service, "deviceBusyPolicy", db.busyPolicy());
        RcReservedDeviceRegistry reg = mock(RcReservedDeviceRegistry.class);
        when(reg.reservedIds(FakeDispatchDb.PROJECT_ID)).thenReturn(Set.of("1", "2"));
        FakeDispatchDb.inject(service, "rcReservedDeviceRegistry", reg);

        List<String> got = service.assignDevices(event, project, 4, "RANDOM", null);
        assertEquals(Set.of("3", "4"), Set.copyOf(got));

        // 水位入场：保留设备不排除
        DispatchEvent water = db.event(EventTypeEnum.WATER_LEVEL);
        List<String> w = service.assignDevices(water, project, 4, "RANDOM", null);
        assertTrue(w.containsAll(List.of("1", "2")), "水位入场不受保留影响: " + w);
    }

    // ------------------------------------------------------------ R16 端到端

    @Test
    @DisplayName("R16 事件随机设备：ACTIVE 空闲排在 IDLE 之前（即使 IDLE 的 operationNum 更小）")
    void activeIdleBeforeIdleEndToEnd() {
        db.addDevice(1, IDLE, 0);
        db.addDevice(2, IDLE, 0);
        db.addDevice(3, ACTIVE, 5);
        db.addDevice(4, ACTIVE, 6);
        DeviceAssignmentService service = new DeviceAssignmentService();
        FakeDispatchDb.inject(service, "dispatchDevicePoolRepository", db.poolRepo);
        FakeDispatchDb.inject(service, "dispatchProjectRepository", db.projectRepo);
        FakeDispatchDb.inject(service, "dispatchJobTaskRepository", db.taskRepo);
        FakeDispatchDb.inject(service, "dispatchEventDeviceRepository", db.bindingRepo);
        FakeDispatchDb.inject(service, "eventStrategyRepository", db.strategyRepo);
        FakeDispatchDb.inject(service, "dispatchTopicDeviceRepository", db.topicRepo);
        FakeDispatchDb.inject(service, "deviceStatusService", db.statusService(mock(ApplicationEventPublisher.class)));
        FakeDispatchDb.inject(service, "deviceBusyPolicy", db.busyPolicy());
        List<String> got = service.assignDevices(event, project, 2, "RANDOM", null);
        assertEquals(Set.of("3", "4"), got.stream().collect(Collectors.toSet()));
    }
}
