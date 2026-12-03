package cn.callfans.social.api.config.server.impl.dispatch.strategy.content;

import cn.callfans.social.api.config.api.dto.dispatch.FirePlan;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DispatchTopic;
import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceAssignmentService;
import cn.callfans.social.api.config.server.impl.dispatch.RpaExecutionService;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.SetOperations;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 任务一：未派出时撤销已占用的内容行（TopicContentPicker.releasePickedLine + ContentScheduleService 三个调用点）。 */
class ContentLineReleaseTest {

    private static final Long EVENT_ID = 7L;
    private static final String KEY = "dispatch:topic:used:7:tp";

    private Map<String, Set<Object>> redis;
    private SetOperations<String, Object> setOps;
    private RedisTemplate<String, Object> tpl;
    private TopicContentPicker picker;
    private ContentScheduleService svc;
    private ContentScheduleRegistry registry;
    private RpaExecutionService rpa;
    private DispatchEvent event;
    private DispatchProject project;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() throws Exception {
        redis = new HashMap<>();
        tpl = mock(RedisTemplate.class);
        setOps = mock(SetOperations.class);
        when(tpl.opsForSet()).thenReturn(setOps);
        when(setOps.members(anyString())).thenAnswer(inv -> {
            Set<Object> v = redis.get(inv.<String>getArgument(0));
            return v == null ? new HashSet<>() : new HashSet<>(v);
        });
        when(setOps.add(anyString(), any())).thenAnswer(inv -> {
            redis.computeIfAbsent(inv.getArgument(0), k -> new HashSet<>()).add(inv.getArgument(1));
            return 1L;
        });
        when(setOps.remove(anyString(), any())).thenAnswer(inv -> {
            Set<Object> set = redis.get(inv.<String>getArgument(0));
            Object v = inv.getArgument(1);
            return set != null && set.remove(v) ? 1L : 0L;
        });
        DispatchEventRepository evRepo = mock(DispatchEventRepository.class);
        IService<DispatchEvent> evSvc = mock(IService.class);
        event = new DispatchEvent();
        event.setId(EVENT_ID);
        event.setProjectId(100L);
        event.setEventStatus(ProjectEventStatusEnum.STARTED);
        when(evRepo.getService()).thenReturn(evSvc);
        when(evSvc.getById(any(java.io.Serializable.class))).thenReturn(event);
        project = new DispatchProject();
        project.setId(100L);

        picker = new TopicContentPicker();
        set(picker, "redisTemplate", tpl);
        set(picker, "dispatchEventRepository", evRepo);
        rpa = mock(RpaExecutionService.class);
        svc = new ContentScheduleService(null, null, null, mock(DeviceAssignmentService.class), rpa);
        registry = new ContentScheduleRegistry();
        set(svc, "registry", registry);
        set(svc, "dispatchEventRepository", evRepo);
        set(svc, "topicContentPicker", picker);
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

    private static DispatchTopic topic(String content) {
        DispatchTopic t = new DispatchTopic();
        t.setId(1L);
        t.setEventId(EVENT_ID);
        t.setTopicId("tp");
        t.setTopicName("name");
        t.setContent(content);
        t.setTopicRatio(100);
        return t;
    }

    private static LegacyTopicRow row(DispatchTopic t) {
        return new LegacyTopicRow(t, null);
    }

    private static FirePlan planOf(TopicContentPicker.PickedContent p) {
        return FirePlan.builder().deviceId("A").deviceIp("1.1.1.1").topicId("tp").topicName("name")
                .dispatchContent(p.content()).pickedVirtualLine(p.virtualLine()).pickedFallbackKey(p.fallbackKey())
                .build();
    }

    // ------------------------------------------------------------ picker 级

    @Test
    @DisplayName("pickUnusedContent 返回占用的虚拟行号；Redis key / 成员格式不变")
    void pickReturnsVirtualLine() {
        TopicContentPicker.PickedContent p = picker.pickUnusedContent(row(topic("L1\nL2")), "A", EVENT_ID, 1, false);
        assertEquals("L1", p.content());
        assertEquals(1, p.virtualLine());
        assertEquals(null, p.fallbackKey());
        assertEquals(Set.of("1"), redis.get(KEY));
    }

    @Test
    @DisplayName("撤销后该行号可再次取到（顺序模式取回同一行）")
    void releasedLineCanBePickedAgain() {
        LegacyTopicRow r = row(topic("L1\nL2"));
        TopicContentPicker.PickedContent p1 = picker.pickUnusedContent(r, "A", EVENT_ID, 1, false);
        assertTrue(picker.releasePickedLine(EVENT_ID, "tp", p1.virtualLine(), p1.fallbackKey()));
        assertEquals(Set.of(), redis.get(KEY));
        assertEquals("L1", picker.pickUnusedContentLine(r, "A", EVENT_ID, 1, false));
    }

    @Test
    @DisplayName("重复撤销是幂等的：不影响其他已占用行号")
    void doubleReleaseIsIdempotent() {
        LegacyTopicRow r = row(topic("L1\nL2\nL3"));
        TopicContentPicker.PickedContent p1 = picker.pickUnusedContent(r, "A", EVENT_ID, 1, false);
        picker.pickUnusedContent(r, "B", EVENT_ID, 1, false);   // 行 2 已占用
        picker.releasePickedLine(EVENT_ID, "tp", p1.virtualLine(), null);
        picker.releasePickedLine(EVENT_ID, "tp", p1.virtualLine(), null);
        assertEquals(Set.of("2"), redis.get(KEY));
    }

    @Test
    @DisplayName("Redis 撤销异常：只记日志不外抛，返回 false")
    void redisFailureOnReleaseSwallowed() {
        when(setOps.remove(anyString(), any())).thenThrow(new RuntimeException("redis down"));
        assertFalse(picker.releasePickedLine(EVENT_ID, "tp", 1, null));
    }

    @Test
    @DisplayName("无占用行号（null）/缺 eventId 时不动 Redis")
    void releaseNoopWhenNothingPicked() {
        assertFalse(picker.releasePickedLine(EVENT_ID, "tp", null, null));
        assertFalse(picker.releasePickedLine(null, "tp", 1, null));
        org.mockito.Mockito.verifyNoInteractions(setOps);
    }

    @Test
    @DisplayName("降级路径（Redis 读异常）MAX_CYCLE：撤销回退游标，再取得到同一行")
    void fallbackOrderedRelease() {
        when(setOps.members(anyString())).thenThrow(new RuntimeException("redis down"));
        LegacyTopicRow r = row(topic("L1\nL2"));
        TopicContentPicker.PickedContent p1 = picker.pickUnusedContent(r, "A", EVENT_ID, 1, false);
        assertEquals("L1", p1.content());
        assertEquals("7:tp", p1.fallbackKey());
        assertTrue(picker.releasePickedLine(EVENT_ID, "tp", p1.virtualLine(), p1.fallbackKey()));
        assertEquals("L1", picker.pickUnusedContent(r, "A", EVENT_ID, 1, false).content());
        // 再撤销一次：游标已前进到 1，CAS(1,0) 会成功一次——调用方负责一次占用只撤销一次；这里验证无异常
    }

    @Test
    @DisplayName("降级路径 CONTINUOUS_RANDOM：撤销把行号从进程内已用集合移除")
    void fallbackRandomRelease() {
        when(setOps.members(anyString())).thenThrow(new RuntimeException("redis down"));
        DispatchTopic t = topic("L1\nL2");
        t.setExpansionMode("CONTINUOUS_RANDOM");
        LegacyTopicRow r = row(t);
        TopicContentPicker.PickedContent a = picker.pickUnusedContent(r, "A", EVENT_ID, 1, false);
        TopicContentPicker.PickedContent b = picker.pickUnusedContent(r, "A", EVENT_ID, 1, false);
        assertEquals(Set.of("L1", "L2"), Set.of(a.content(), b.content()));
        picker.releasePickedLine(EVENT_ID, "tp", a.virtualLine(), a.fallbackKey());
        // 释放的那一行是唯一可用的 → 下一次必取到它
        assertEquals(a.content(), picker.pickUnusedContent(r, "A", EVENT_ID, 1, false).content());
    }

    // ------------------------------------------------------------ 调用点

    private FirePlan pickPlan() {
        return planOf(picker.pickUnusedContent(row(topic("L1\nL2\nL3")), "A", EVENT_ID, 1, false));
    }

    private void fireOne(FirePlan plan, AtomicInteger counter) throws Exception {
        Method m = ContentScheduleService.class.getDeclaredMethod("fireOnePlan",
                DispatchEvent.class, DispatchProject.class, FirePlan.class, int.class, AtomicInteger.class);
        m.setAccessible(true);
        m.invoke(svc, event, project, plan, 100, counter);
    }

    @Test
    @DisplayName("fireOnePlan：返回 null 撤销行号；已派出（非 null）不撤销")
    void fireOnePlanReleasesOnlyWhenNotDispatched() throws Exception {
        FirePlan miss = pickPlan();
        FirePlan ok = planOf(picker.pickUnusedContent(row(topic("L1\nL2\nL3")), "B", EVENT_ID, 1, false));
        assertEquals(Set.of("1", "2"), redis.get(KEY));
        when(rpa.executeContentFirePlan(any(), any(), any())).thenReturn(null, 99L);
        fireOne(miss, new AtomicInteger());
        assertEquals(Set.of("2"), redis.get(KEY));
        fireOne(ok, new AtomicInteger());
        assertEquals(Set.of("2"), redis.get(KEY));
    }

    @Test
    @DisplayName("fireOnePlan：抛异常撤销；同一 plan 重复触发只撤销一次（不误删他人占用）")
    void fireOnePlanThrowReleasesOnce() throws Exception {
        FirePlan p = pickPlan();                  // 占用行 1
        when(rpa.executeContentFirePlan(any(), any(), any())).thenThrow(new RuntimeException("x"));
        fireOne(p, new AtomicInteger());
        assertEquals(Set.of(), redis.get(KEY));
        assertTrue(p.isPickedLineReleased());
        // 其他线程重新占用了行 1；同一 plan 再失败不得把它撤掉
        assertEquals("L1", picker.pickUnusedContentLine(row(topic("L1\nL2\nL3")), "C", EVENT_ID, 1, false));
        fireOne(p, new AtomicInteger());
        assertEquals(Set.of("1"), redis.get(KEY));
    }

    @Test
    @DisplayName("霸屏 fireScreenDominancePlans：null 撤销，非 null 保留")
    @SuppressWarnings("unchecked")
    void screenDominanceReleases() throws Exception {
        RedisTemplate<String, Object> svcRedis = mock(RedisTemplate.class);
        when(svcRedis.opsForSet()).thenReturn(mock(SetOperations.class));
        set(svc, "redisTemplate", svcRedis);
        set(svc, "eventStrategyRepository",
                mock(cn.callfans.social.api.config.api.repository.EventStrategyRepository.class));
        LegacyTopicRow r = row(topic("L1\nL2"));
        FirePlan miss = planOf(picker.pickUnusedContent(r, "A", EVENT_ID, 1, true));
        FirePlan ok = planOf(picker.pickUnusedContent(r, "B", EVENT_ID, 1, true));
        when(rpa.executeContentFirePlan(any(), any(), any())).thenReturn(null, 501L);
        Method m = ContentScheduleService.class.getDeclaredMethod("fireScreenDominancePlans",
                DispatchEvent.class, DispatchProject.class, List.class, AtomicInteger.class, int.class);
        m.setAccessible(true);
        m.invoke(svc, event, project, List.of(miss, ok), new AtomicInteger(), 100);
        assertEquals(Set.of("2"), redis.get(KEY));
    }

    @Test
    @DisplayName("续派 continueOneDevice：返回 null 撤销（下一轮可再取）；成功不撤销")
    void continuationReleases() throws Exception {
        DispatchTopic t = topic("L1\nL2");
        DispatchTopicDevice td = new DispatchTopicDevice();
        td.setDeviceId("A");
        td.setTopicId("tp");
        td.setEventId(EVENT_ID);
        Method m = ContentScheduleService.class.getDeclaredMethod("continueOneDevice",
                DispatchEvent.class, DispatchProject.class, DispatchTopicDevice.class, DispatchTopic.class,
                Map.class, Class.forName(ContentScheduleService.class.getName() + "$ContinuationRound"));
        m.setAccessible(true);
        var ctor = Class.forName(ContentScheduleService.class.getName() + "$ContinuationRound").getDeclaredConstructor();
        ctor.setAccessible(true);
        Object round = ctor.newInstance();

        when(rpa.executeContentFirePlan(any(), any(), any())).thenReturn(null, 88L);
        m.invoke(svc, event, project, td, t, new HashMap<>(), round);
        assertEquals(Set.of(), redis.get(KEY), "未派出 → 行号撤销");
        m.invoke(svc, event, project, td, t, new HashMap<>(), round);
        assertEquals(Set.of("1"), redis.get(KEY), "再取到同一行 L1 并成功派出 → 保留");
        assertNotNull(redis.get(KEY));
    }
}
