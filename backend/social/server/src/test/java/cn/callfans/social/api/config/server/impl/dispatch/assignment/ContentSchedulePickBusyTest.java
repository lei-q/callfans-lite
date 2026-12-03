package cn.callfans.social.api.config.server.impl.dispatch.assignment;

import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.content.ContentScheduleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.ACTIVE;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.DISABLED;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.EXCEPTION;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.IDLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 决定 1 / 6 在霸屏补 random 两个私有方法上的表现（反射调用）：
 * pickIdleDevicesNoStatus（IDLE 优先）/ pickActiveIdleDevicesNoStatus（ACTIVE 优先）。
 */
class ContentSchedulePickBusyTest {

    private FakeDispatchDb db;
    private ContentScheduleService service;
    private DispatchEvent event;
    private DispatchProject project;

    @BeforeEach
    void setUp() {
        db = new FakeDispatchDb();
        service = new ContentScheduleService(null, null, null, null, null);
        FakeDispatchDb.inject(service, "dispatchDevicePoolRepository", db.poolRepo);
        FakeDispatchDb.inject(service, "dispatchJobTaskRepository", db.taskRepo);
        FakeDispatchDb.inject(service, "eventStrategyRepository", db.strategyRepo);
        FakeDispatchDb.inject(service, "deviceBusyPolicy", db.busyPolicy());
        event = db.event(EventTypeEnum.EVENT);
        project = db.project();
    }

    @SuppressWarnings("unchecked")
    private List<String> pick(String method, int count) throws Throwable {
        Method m = ContentScheduleService.class.getDeclaredMethod(method,
                DispatchEvent.class, DispatchProject.class, int.class, Set.class);
        m.setAccessible(true);
        try {
            return (List<String>) m.invoke(service, event, project, count, Set.of());
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private void busyElsewhere(long id) {
        db.addTask(id, 999L, TaskStatusEnum.IN_EXECUTION, LocalDateTime.now(), null).setProjectId(12345L);
    }

    @Test
    @DisplayName("pickActiveIdle：别的项目/事件里在执行的 ACTIVE 设备不入选（旧：只看本事件最新任务状态）")
    void activePicksSkipGloballyBusy() throws Throwable {
        db.addDevice(1, ACTIVE, 0);
        db.addDevice(2, ACTIVE, 0);
        busyElsewhere(1);
        assertEquals(List.of("2"), pick("pickActiveIdleDevicesNoStatus", 5));
        assertEquals(List.of("2"), pick("pickIdleDevicesNoStatus", 5));
    }

    @Test
    @DisplayName("两个方法：IDLE / EXCEPTION 设备若忙也被排除（旧：这两档不查忙）")
    void idleAndExceptionTiersSkipBusy() throws Throwable {
        db.strategy(EventStrategyEnum.RISK_STRATEGY, Map.of("deviceException", Map.of("excludeEnabled", false)));
        db.addDevice(1, IDLE, 0);
        db.addDevice(2, IDLE, 0);
        db.addDevice(3, EXCEPTION, 0);
        db.addDevice(4, EXCEPTION, 0);
        busyElsewhere(1);
        busyElsewhere(3);
        assertEquals(new HashSet<>(List.of("2", "4")), new HashSet<>(pick("pickActiveIdleDevicesNoStatus", 5)));
        assertEquals(new HashSet<>(List.of("2", "4")), new HashSet<>(pick("pickIdleDevicesNoStatus", 5)));
    }

    @Test
    @DisplayName("保留原有「本事件最新任务未结束（BE_EXECUTED/IN_QUEUE）」对 ACTIVE 档的保护")
    void keepsEventLevelNonTerminalGuardForActive() throws Throwable {
        db.addDevice(1, ACTIVE, 0);
        db.addDevice(2, ACTIVE, 0);
        db.addTask(1, FakeDispatchDb.EVENT_ID, TaskStatusEnum.BE_EXECUTED, LocalDateTime.now(), null);
        assertEquals(List.of("2"), pick("pickActiveIdleDevicesNoStatus", 5));
    }

    @Test
    @DisplayName("异常设备口径统一：默认排除；旧键 deviceExclusion=false 放行；新键优先")
    void exceptionFlagUnified() throws Throwable {
        db.addDevice(1, IDLE, 0);
        db.addDevice(3, EXCEPTION, 0);
        assertEquals(List.of("1"), pick("pickIdleDevicesNoStatus", 5));
        db.strategy(EventStrategyEnum.RISK_STRATEGY, Map.of("deviceExclusion", false));
        assertEquals(new HashSet<>(List.of("1", "3")), new HashSet<>(pick("pickIdleDevicesNoStatus", 5)));
        setUp();
        db.addDevice(1, IDLE, 0);
        db.addDevice(3, EXCEPTION, 0);
        db.strategy(EventStrategyEnum.RISK_STRATEGY,
                Map.of("deviceException", Map.of("excludeEnabled", true), "deviceExclusion", false));
        assertEquals(List.of("1"), pick("pickActiveIdleDevicesNoStatus", 5));
    }

    @Test
    @DisplayName("全忙 / 候选为空：返回空；DISABLED 永远不入选")
    void allBusyAndDisabled() throws Throwable {
        assertTrue(pick("pickIdleDevicesNoStatus", 3).isEmpty());
        db.addDevice(1, IDLE, 0);
        db.addDevice(2, DISABLED, 0);
        busyElsewhere(1);
        assertTrue(pick("pickIdleDevicesNoStatus", 3).isEmpty());
        assertTrue(pick("pickActiveIdleDevicesNoStatus", 3).isEmpty());
    }
}
