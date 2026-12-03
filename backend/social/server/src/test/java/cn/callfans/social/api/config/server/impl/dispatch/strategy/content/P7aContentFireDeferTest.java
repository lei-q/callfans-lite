package cn.callfans.social.api.config.server.impl.dispatch.strategy.content;

import cn.callfans.social.api.config.api.dto.dispatch.FirePlan;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceAssignmentService;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceBusyPolicy;
import cn.callfans.social.api.config.server.impl.dispatch.DispatchConstants;
import cn.callfans.social.api.config.server.impl.dispatch.RpaExecutionService;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** R8：内容 fire 到点时同一设备仍忙/排队 → 延后重排（不立即连发），延后次数用尽后照发保证派单数。 */
class P7aContentFireDeferTest {

    private ContentScheduleService svc;
    private ContentScheduleRegistry registry;
    private RpaExecutionService rpa;
    private DeviceBusyPolicy busy;
    private DispatchEvent event;
    private DispatchProject project;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() throws Exception {
        rpa = mock(RpaExecutionService.class);
        svc = new ContentScheduleService(null, null, null, mock(DeviceAssignmentService.class), rpa);
        registry = new ContentScheduleRegistry();
        busy = mock(DeviceBusyPolicy.class);
        DispatchEventRepository eventRepo = mock(DispatchEventRepository.class);
        IService<DispatchEvent> evSvc = mock(IService.class);
        event = new DispatchEvent();
        event.setId(10L);
        event.setProjectId(100L);
        event.setEventStatus(ProjectEventStatusEnum.STARTED);
        when(eventRepo.getService()).thenReturn(evSvc);
        when(evSvc.getById(any(java.io.Serializable.class))).thenReturn(event);
        project = new DispatchProject();
        project.setId(100L);
        set("registry", registry);
        set("dispatchEventRepository", eventRepo);
        set("deviceBusyPolicy", busy);
    }

    @AfterEach
    void tearDown() {
        registry.shutdown();
    }

    private void set(String name, Object v) throws Exception {
        Field f = ContentScheduleService.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(svc, v);
    }

    private static FirePlan plan() {
        return FirePlan.builder().deviceId("1").deviceIp("1.1.1.1").topicId("tp").topicName("t")
                .dispatchContent("hello").delaySeconds(0).build();
    }

    @Test
    @DisplayName("R8 设备仍在排队/忙：本次不下发、保持未完成（延后重排）；延后次数用尽后照发并结束登记")
    void busyDeviceDefersThenFiresAfterMaxDefers() {
        when(busy.findBusyOrQueuedDeviceIds(anyCollection())).thenReturn(Set.of("1"));
        when(rpa.executeContentFirePlan(any(), any(), any())).thenReturn(1L);
        AtomicInteger counter = new AtomicInteger();
        ContentScheduleRegistry.EventSchedule schedule = registry.beginSchedule(10L, 1);

        svc.runFireWithDefer(schedule, event, project, plan(), 1, counter, 0);
        verify(rpa, never()).executeContentFirePlan(any(), any(), any());
        assertEquals(0, counter.get());
        assertEquals(1, registry.trackedEventFutureCount(), "延后期间仍登记在该 schedule 下（可被 cancelForEvent 取消）");

        // 延后次数用尽：不再等待，直接下发，保证派单数不丢
        svc.runFireWithDefer(schedule, event, project, plan(), 1, counter, DispatchConstants.CONTENT_FIRE_MAX_DEFERS);
        verify(rpa, times(1)).executeContentFirePlan(any(), any(), any());
        assertEquals(1, counter.get());
        assertEquals(0, registry.trackedEventFutureCount());
    }

    @Test
    @DisplayName("R8 设备空闲：照常立即下发（无延后）")
    void idleDeviceFiresImmediately() {
        when(busy.findBusyOrQueuedDeviceIds(anyCollection())).thenReturn(Set.of());
        when(rpa.executeContentFirePlan(any(), any(), any())).thenReturn(1L);
        AtomicInteger counter = new AtomicInteger();
        ContentScheduleRegistry.EventSchedule schedule = registry.beginSchedule(10L, 1);
        svc.runFireWithDefer(schedule, event, project, plan(), 1, counter, 0);
        verify(rpa, times(1)).executeContentFirePlan(any(), any(), any());
        assertEquals(1, counter.get());
        assertEquals(0, registry.trackedEventFutureCount());
    }
}
