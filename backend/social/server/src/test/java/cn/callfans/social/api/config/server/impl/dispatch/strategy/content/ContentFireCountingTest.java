package cn.callfans.social.api.config.server.impl.dispatch.strategy.content;

import cn.callfans.social.api.config.api.dto.dispatch.FirePlan;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DispatchTopic;
import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceAssignmentService;
import cn.callfans.social.api.config.server.impl.dispatch.DispatchConstants;
import cn.callfans.social.api.config.server.impl.dispatch.RpaExecutionService;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 第 3 阶段 bug 2：executeContentFirePlan 返回 null（未真正派出）不得计入已派；
 * 续派连续未派出 >= 10 时 watcher 自行退出；成功清零；cancelEvent 清理。
 */
class ContentFireCountingTest {

    private static final Long EVENT_ID = 10L;

    private ContentScheduleService svc;
    private ContentScheduleRegistry registry;
    private RpaExecutionService rpa;
    private DispatchEventRepository eventRepo;
    private DispatchEvent event;
    private DispatchProject project;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() throws Exception {
        rpa = mock(RpaExecutionService.class);
        svc = new ContentScheduleService(null, null, null, mock(DeviceAssignmentService.class), rpa);
        registry = new ContentScheduleRegistry();
        eventRepo = mock(DispatchEventRepository.class);
        IService<DispatchEvent> evSvc = mock(IService.class);
        event = new DispatchEvent();
        event.setId(EVENT_ID);
        event.setProjectId(100L);
        event.setEventStatus(ProjectEventStatusEnum.STARTED);
        when(eventRepo.getService()).thenReturn(evSvc);
        when(evSvc.getById(any(java.io.Serializable.class))).thenReturn(event);
        project = new DispatchProject();
        project.setId(100L);
        set(svc, "registry", registry);
        set(svc, "dispatchEventRepository", eventRepo);
    }

    @AfterEach
    void tearDown() {
        registry.shutdown();
    }

    private static void set(Object target, String name, Object v) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, v);
    }

    private static FirePlan plan(String deviceId) {
        return FirePlan.builder().deviceId(deviceId).deviceIp("1.1.1.1").topicId("tp").topicName("t")
                .dispatchContent("hello").delaySeconds(0).build();
    }

    private void fireOne(AtomicInteger counter) throws Exception {
        Method m = ContentScheduleService.class.getDeclaredMethod("fireOnePlan",
                DispatchEvent.class, DispatchProject.class, FirePlan.class, int.class, AtomicInteger.class);
        m.setAccessible(true);
        m.invoke(svc, event, project, plan("1"), 100, counter);
    }

    @Test
    @DisplayName("fireOnePlan：返回 null（风控/无设备/permit/发送失败 均表现为 null）不计数；非 null 才 +1 并清零连续未派出")
    void fireOnePlanCountsOnlyNonNull() throws Exception {
        AtomicInteger counter = new AtomicInteger();
        when(rpa.executeContentFirePlan(any(), any(), any())).thenReturn(null);
        for (int i = 0; i < 4; i++) fireOne(counter);   // 四种失败原因对调用方都是 null
        assertEquals(0, counter.get());
        assertEquals(4, registry.consecutiveMisses(EVENT_ID));

        when(rpa.executeContentFirePlan(any(), any(), any())).thenReturn(1000L);
        fireOne(counter);
        assertEquals(1, counter.get());
        assertEquals(0, registry.consecutiveMisses(EVENT_ID));
    }

    @Test
    @DisplayName("fireOnePlan：executeContentFirePlan 抛异常也不计数、记一次未派出")
    void fireOnePlanThrowIsMiss() throws Exception {
        AtomicInteger counter = new AtomicInteger();
        when(rpa.executeContentFirePlan(any(), any(), any())).thenThrow(new RuntimeException("x"));
        fireOne(counter);
        assertEquals(0, counter.get());
        assertEquals(1, registry.consecutiveMisses(EVENT_ID));
    }

    @Test
    @DisplayName("fireOnePlan：失败不占用 target 名额，后续成功仍可派到 target")
    void failureDoesNotConsumeTarget() throws Exception {
        AtomicInteger counter = new AtomicInteger();
        registry.setTarget(EVENT_ID, 2);
        when(rpa.executeContentFirePlan(any(), any(), any())).thenReturn(null, null, 1L, 2L, 3L);
        for (int i = 0; i < 5; i++) fireOne(counter);
        // 2 次失败不计数；成功到 target(2) 后硬停，第 5 次不再 fire
        assertEquals(2, counter.get());
    }

    @Test
    @DisplayName("霸屏 fireScreenDominancePlans：null 不计数、不 success++、不 markScreenDominanceTask；非 null 才计数")
    @SuppressWarnings("unchecked")
    void screenDominanceCountsOnlyNonNull() throws Exception {
        org.springframework.data.redis.core.RedisTemplate<String, Object> redis =
                mock(org.springframework.data.redis.core.RedisTemplate.class);
        org.springframework.data.redis.core.SetOperations<String, Object> setOps =
                mock(org.springframework.data.redis.core.SetOperations.class);
        when(redis.opsForSet()).thenReturn(setOps);
        set(svc, "redisTemplate", redis);
        set(svc, "eventStrategyRepository", mock(cn.callfans.social.api.config.api.repository.EventStrategyRepository.class));
        when(rpa.executeContentFirePlan(any(), any(), any())).thenReturn(null, 501L, null, 502L);

        AtomicInteger counter = new AtomicInteger();
        Method m = ContentScheduleService.class.getDeclaredMethod("fireScreenDominancePlans",
                DispatchEvent.class, DispatchProject.class, List.class, AtomicInteger.class, int.class);
        m.setAccessible(true);
        m.invoke(svc, event, project, List.of(plan("1"), plan("2"), plan("3"), plan("4")), counter, 100);

        assertEquals(2, counter.get());
        org.mockito.Mockito.verify(setOps, org.mockito.Mockito.times(2)).add(any(), any());
        assertEquals(0, registry.consecutiveMisses(EVENT_ID)); // 最后一次成功清零
    }

    // -------------------------------------------------------------- 续派连续失败保护

    private void continueRound() throws Exception {
        Method m = ContentScheduleService.class.getDeclaredMethod("continueDispatchRound",
                DispatchEvent.class, DispatchProject.class);
        m.setAccessible(true);
        m.invoke(svc, event, project);
    }

    @Test
    @DisplayName("续派 continueDispatchRound：连续未派出 >= 阈值 -> watcher 自行取消并清理计数")
    void watcherExitsAfterConsecutiveMisses() throws Exception {
        assertEquals(10, DispatchConstants.CONTINUATION_MAX_CONSECUTIVE_FAILURES);
        registry.registerWatcher(EVENT_ID, () -> { }, 3600);
        for (int i = 0; i < 10; i++) registry.recordFireMiss(EVENT_ID);
        continueRound();
        assertNull(registry.removeWatcher(EVENT_ID), "watcher 应已被取消并移除");
        assertEquals(0, registry.consecutiveMisses(EVENT_ID), "取消 watcher 时计数应清理");
    }

    @Test
    @DisplayName("Registry：成功一次清零；cancelEvent 清理连续未派出计数")
    void registryCounterLifecycle() {
        for (int i = 0; i < 5; i++) registry.recordFireMiss(EVENT_ID);
        assertEquals(5, registry.consecutiveMisses(EVENT_ID));
        registry.recordFireSuccess(EVENT_ID);
        assertEquals(0, registry.consecutiveMisses(EVENT_ID));
        assertEquals(1, registry.recordFireMiss(EVENT_ID));
        registry.cancelEvent(EVENT_ID);
        assertEquals(0, registry.consecutiveMisses(EVENT_ID));
    }
}
