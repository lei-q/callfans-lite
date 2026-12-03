package cn.callfans.social.api.config.server.impl.dispatch.assignment;

import cn.callfans.social.api.config.api.dto.dispatch.DeviceDisableDTO;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceAssignmentService;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceDisableCacheService;
import cn.callfans.social.api.config.server.impl.dispatch.DevicePoolCommandService;
import cn.callfans.social.api.config.server.job.TaskExecutorService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.Set;

import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.ACTIVE;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.DISABLED;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.EXCEPTION;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.IDLE;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.QUEUE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P2C 特征测试：固化「设备状态写入点」重构前的行为；重构后由本类中标注「P2C 改」的用例体现有意变化。
 * 覆盖：DeviceAssignmentService.markDevicesActive / releaseDevices、TaskExecutorService.updateDevicePoolStatus、
 * DevicePoolCommandService 的禁用 / 解除禁用。
 */
class DeviceStatusWritersCharacterizationTest {

    private FakeDispatchDb db;
    private ApplicationEventPublisher publisher;

    @BeforeEach
    void setUp() {
        db = new FakeDispatchDb();
        publisher = mock(ApplicationEventPublisher.class);
    }

    private DeviceAssignmentService assignmentService() {
        DeviceAssignmentService s = new DeviceAssignmentService();
        FakeDispatchDb.inject(s, "dispatchDevicePoolRepository", db.poolRepo);
        FakeDispatchDb.inject(s, "deviceBusyPolicy", db.busyPolicy());
        injectStatusService(s);
        return s;
    }

    /** 重构后 DeviceAssignmentService 依赖 DeviceStatusService；重构前该字段不存在则忽略。 */
    private void injectStatusService(Object target) {
        try {
            target.getClass().getDeclaredField("deviceStatusService");
        } catch (NoSuchFieldException e) {
            return;
        }
        FakeDispatchDb.inject(target, "deviceStatusService", db.statusService(publisher));
    }

    private List<ProjectAccountStatusEnum> statuses() {
        return db.pool.stream().map(DispatchDevicePool::getAccountStatus).toList();
    }

    private void fiveStates() {
        db.addDevice(1, IDLE, 0);
        db.addDevice(2, QUEUE, 0);
        db.addDevice(3, EXCEPTION, 0);
        db.addDevice(4, DISABLED, 0);
        db.addDevice(5, ACTIVE, 0);
    }

    // ------------------------------------------------------------ DeviceAssignmentService

    @Test
    @DisplayName("markDevicesActive：IDLE/QUEUE/ACTIVE 置 ACTIVE 并推送一次事件；P2C 改：EXCEPTION 仍可置 ACTIVE（markActiveIncludingException），DISABLED 不再被改")
    void markDevicesActive() {
        fiveStates();
        assignmentService().markDevicesActive(List.of("1", "2", "3", "4", "5"), FakeDispatchDb.PROJECT_ID);
        // 旧：全部 ACTIVE（含 DISABLED）；新：DISABLED 保持
        assertEquals(List.of(ACTIVE, ACTIVE, ACTIVE, DISABLED, ACTIVE), statuses());
        verify(publisher).publishEvent(any(Object.class));
    }

    @Test
    @DisplayName("releaseDevices：IDLE/QUEUE/EXCEPTION/ACTIVE 回 IDLE；P2C 改：DISABLED 不再被改回 IDLE")
    void releaseDevices() {
        fiveStates();
        assignmentService().releaseDevices(List.of("1", "2", "3", "4", "5"), FakeDispatchDb.PROJECT_ID);
        // 旧：全部 IDLE（含 DISABLED、EXCEPTION）；新：DISABLED 保持
        assertEquals(List.of(IDLE, IDLE, IDLE, DISABLED, IDLE), statuses());
    }

    @Test
    @DisplayName("markDevicesActive / releaseDevices：空列表不动；只作用于本项目")
    void emptyAndOtherProject() {
        db.addDevice(1, IDLE, 0);
        db.addDevice(2, IDLE, 0).setProjectId(999L);
        DeviceAssignmentService s = assignmentService();
        s.markDevicesActive(List.of(), FakeDispatchDb.PROJECT_ID);
        s.releaseDevices(List.of(), FakeDispatchDb.PROJECT_ID);
        s.markDevicesActive(List.of("1", "2"), FakeDispatchDb.PROJECT_ID);
        assertEquals(List.of(ACTIVE, IDLE), statuses());
    }

    // ------------------------------------------------------------ TaskExecutorService.updateDevicePoolStatus

    private TaskExecutorService executor() {
        TaskExecutorService t = new TaskExecutorService();
        FakeDispatchDb.inject(t, "dispatchDevicePoolRepository", db.poolRepo);
        injectStatusService(t);
        return t;
    }

    @Test
    @DisplayName("updateDevicePoolStatus(ACTIVE)：IDLE/QUEUE→ACTIVE；EXCEPTION、DISABLED 不覆盖；其它项目不动")
    void executorSetsActive() {
        fiveStates();
        db.addDevice(1, IDLE, 0).setProjectId(999L);
        for (String id : List.of("1", "2", "3", "4", "5")) {
            executor().updateDevicePoolStatus(id, FakeDispatchDb.PROJECT_ID, ACTIVE);
        }
        assertEquals(List.of(ACTIVE, ACTIVE, EXCEPTION, DISABLED, ACTIVE, IDLE), statuses());
    }

    @Test
    @DisplayName("updateDevicePoolStatus(QUEUE)：IDLE/ACTIVE→QUEUE；EXCEPTION、DISABLED 不覆盖；projectId 为空直接跳过")
    void executorSetsQueue() {
        fiveStates();
        for (String id : List.of("1", "2", "3", "4", "5")) {
            executor().updateDevicePoolStatus(id, FakeDispatchDb.PROJECT_ID, QUEUE);
        }
        executor().updateDevicePoolStatus("1", null, ACTIVE);
        assertEquals(List.of(QUEUE, QUEUE, EXCEPTION, DISABLED, QUEUE), statuses());
    }

    // ------------------------------------------------------------ DevicePoolCommandService

    private DevicePoolCommandService commandService(DeviceDisableCacheService cache) {
        DevicePoolCommandService s = new DevicePoolCommandService();
        FakeDispatchDb.inject(s, "dispatchDevicePoolRepository", db.poolRepo);
        FakeDispatchDb.inject(s, "deviceDisableCacheService", cache);
        FakeDispatchDb.inject(s, "eventPublisher", publisher);
        injectStatusService(s);
        return s;
    }

    private static DeviceDisableDTO dto(Long projectId, String... ids) {
        DeviceDisableDTO d = new DeviceDisableDTO();
        d.setProjectId(projectId);
        d.setDeviceIds(List.of(ids));
        d.setReason("t");
        return d;
    }

    @Test
    @DisplayName("项目级人工禁用：池内任意状态设备 → DISABLED；池外设备记为失败")
    void disableInProject() {
        fiveStates();
        DeviceDisableCacheService cache = mock(DeviceDisableCacheService.class);
        var r = commandService(cache).manualDisable(dto(FakeDispatchDb.PROJECT_ID, "1", "2", "3", "99"), "op");
        assertEquals(List.of(DISABLED, DISABLED, DISABLED, DISABLED, ACTIVE), statuses());
        assertEquals(3, r.getSuccessCount());
        assertEquals(List.of("99"), r.getFailedDeviceIds());
    }

    @Test
    @DisplayName("全局人工禁用：该设备在所有项目的池行 → DISABLED")
    void disableGlobally() {
        db.addDevice(1, IDLE, 0);
        db.addDevice(1, ACTIVE, 0).setProjectId(999L);
        db.addDevice(2, IDLE, 0);
        commandService(mock(DeviceDisableCacheService.class)).manualDisable(dto(null, "1"), "op");
        assertEquals(List.of(DISABLED, DISABLED, IDLE), statuses());
    }

    @Test
    @DisplayName("项目级解除禁用：DISABLED → IDLE；非 DISABLED 的设备记为失败且不动；全局禁用的跳过")
    void enableInProject() {
        fiveStates();
        db.addDevice(6, DISABLED, 0);
        DeviceDisableCacheService cache = mock(DeviceDisableCacheService.class);
        when(cache.isGlobalDisabled("6")).thenReturn(true);
        var r = commandService(cache).manualEnable(dto(FakeDispatchDb.PROJECT_ID, "1", "4", "6"), "op");
        assertEquals(List.of(IDLE, QUEUE, EXCEPTION, IDLE, ACTIVE, DISABLED), statuses());
        assertEquals(1, r.getSuccessCount());
    }

    @Test
    @DisplayName("全局解除禁用：DISABLED 池行 → IDLE，仍有项目级禁用标记的保持 DISABLED")
    void enableGlobally() {
        for (int i = 1; i <= 3; i++) {
            DispatchDevicePool d = db.addDevice(1, DISABLED, 0);
            d.setId(100L + i);
            d.setProjectId(200L + i);
        }
        DeviceDisableCacheService cache = mock(DeviceDisableCacheService.class);
        when(cache.isManualDisabled(202L, "1")).thenReturn(true);
        commandService(cache).manualEnable(dto(null, "1"), "op");
        assertEquals(List.of(IDLE, DISABLED, IDLE), statuses());
    }
}
