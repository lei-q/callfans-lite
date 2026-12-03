package cn.callfans.social.api.config.server.impl.dispatch.event;

import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventUpdateDTO;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.enums.EntryRhythmEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.content.ContentScheduleRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.lang.reflect.Field;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 事件编辑拆分出的纯函数 / 小类单测。 */
class EventEditUnitTest {

    private final LocalDateTime t0 = LocalDateTime.of(2026, 1, 1, 10, 0);

    private DispatchEvent event() {
        DispatchEvent e = new DispatchEvent();
        e.setId(1L);
        e.setStartTime(t0);
        e.setEndTime(t0.plusHours(1));
        e.setTotalDevices(5);
        e.setProgramId("p");
        e.setEventName("n");
        e.setEventStatus(ProjectEventStatusEnum.NOT_STARTED);
        e.setTaskData(new HashMap<>(Map.of("k", "v")));
        e.setTopicContentQuantity("{\"a\":1}");
        return e;
    }

    // ---------------------------------------------------------------- EventEditImpact

    @Test
    @DisplayName("Impact·未变化 / 只改名称赛道：不需要重置")
    void noChange() {
        DispatchEvent before = event();
        DispatchEvent after = EventEditImpact.snapshot(before);
        assertFalse(EventEditImpact.requiresDispatchReset(before, after));
        after.setEventName("other");
        after.setTrack("trk");
        DispatchEventUpdateDTO dto = new DispatchEventUpdateDTO();
        dto.setEventName("other");
        dto.setDeviceExclusion(true);
        assertFalse(EventEditImpact.requiresDispatchReset(before, after, dto));
    }

    @Test
    @DisplayName("Impact·起止时间 / 设备数 / 内容数量 / 脚本 / taskData 任一变化：需要重置")
    void eventFieldsTriggerReset() {
        DispatchEvent before = event();
        for (int i = 0; i < 6; i++) {
            DispatchEvent after = EventEditImpact.snapshot(before);
            switch (i) {
                case 0 -> after.setStartTime(t0.plusMinutes(1));
                case 1 -> after.setEndTime(t0.plusHours(2));
                case 2 -> after.setTotalDevices(6);
                case 3 -> after.setTopicContentQuantity("{\"a\":2}");
                case 4 -> after.setProgramId("q");
                default -> after.setTaskData(new HashMap<>(Map.of("k", "v2")));
            }
            assertTrue(EventEditImpact.requiresDispatchReset(before, after), "case " + i);
        }
    }

    @Test
    @DisplayName("Impact·DTO 显式带话题 / 设备列表 / 互动密度 / 节奏 / 执行次数 / 扩展模式：需要重置；null 入参安全")
    void dtoFieldsTriggerReset() {
        DispatchEvent e = event();
        for (int i = 0; i < 6; i++) {
            DispatchEventUpdateDTO dto = new DispatchEventUpdateDTO();
            switch (i) {
                case 0 -> dto.setTopics(new ArrayList<>());
                case 1 -> dto.setDevices(new ArrayList<>());
                case 2 -> dto.setInteractionIntimacy(3);
                case 3 -> dto.setEntryRhythm(EntryRhythmEnum.LINEAR);
                case 4 -> dto.setExecuteCount(2);
                default -> dto.setExpansionMode("CONTINUOUS_RANDOM");
            }
            assertTrue(EventEditImpact.requiresDispatchReset(e, EventEditImpact.snapshot(e), dto), "case " + i);
        }
        assertFalse(EventEditImpact.requiresDispatchReset(null, e));
        assertFalse(EventEditImpact.dtoAffectsDispatch(null));
        assertNull(EventEditImpact.snapshot(null));
    }

    // ---------------------------------------------------------------- EventEditPlanner

    @Test
    @DisplayName("Planner·needsSplit：仅 STARTED 且已执行>0 且总数>已执行")
    void needsSplit() {
        DispatchEvent e = event();
        e.setEventStatus(ProjectEventStatusEnum.STARTED);
        assertTrue(EventEditPlanner.needsSplit(e, 2));
        assertFalse(EventEditPlanner.needsSplit(e, 0));
        assertFalse(EventEditPlanner.needsSplit(e, 5));
        e.setEventStatus(ProjectEventStatusEnum.PAUSED);
        assertFalse(EventEditPlanner.needsSplit(e, 2));
    }

    @Test
    @DisplayName("Planner·planSplit：新总数 dto.totalDevices > executeCount > 原总数；时间=用户改的取 dto，否则 now+2min 且保持原周期")
    void planSplit() {
        DispatchEvent e = event();
        DispatchEventUpdateDTO dto = new DispatchEventUpdateDTO();
        LocalDateTime now = LocalDateTime.of(2026, 1, 1, 9, 0);
        EventEditPlanner.SplitPlan p = EventEditPlanner.planSplit(e, dto, 2, now);
        assertEquals(5, p.newTotal());
        assertEquals(3, p.remainingCount());
        assertEquals(now.plusMinutes(2), p.splitStart());
        assertEquals(now.plusMinutes(2).plusHours(1), p.splitEnd());
        dto.setExecuteCount(4);
        assertEquals(2, EventEditPlanner.planSplit(e, dto, 2, now).remainingCount());
        dto.setTotalDevices(2);
        assertFalse(EventEditPlanner.planSplit(e, dto, 2, now).needsSplitEvent());
        dto.setStartTime(t0.plusDays(1));
        dto.setEndTime(t0.plusDays(2));
        p = EventEditPlanner.planSplit(e, dto, 2, now);
        assertEquals(t0.plusDays(1), p.splitStart());
        assertEquals(t0.plusDays(2), p.splitEnd());
        // dto 时间与原事件相同视为没改
        dto.setStartTime(t0);
        assertEquals(now.plusMinutes(2), EventEditPlanner.planSplit(e, dto, 2, now).splitStart());
    }

    @Test
    @DisplayName("Planner·applyScheduleTimes：startTime 变了 +2 分钟，没变保持；endTime 直取")
    void applyScheduleTimes() {
        DispatchEvent e = event();
        DispatchEventUpdateDTO dto = new DispatchEventUpdateDTO();
        dto.setStartTime(t0.plusHours(3));
        dto.setEndTime(t0.plusHours(4));
        EventEditPlanner.applyScheduleTimes(e, dto);
        assertEquals(t0.plusHours(3).plusMinutes(2), e.getStartTime());
        assertEquals(t0.plusHours(4), e.getEndTime());
        dto.setStartTime(e.getStartTime());
        EventEditPlanner.applyScheduleTimes(e, dto);
        assertEquals(t0.plusHours(3).plusMinutes(2), e.getStartTime());
    }

    @Test
    @DisplayName("Planner·霸屏平移：状态→已开始，起点=now，周期不变；原周期非法则 endTime 不动")
    void screenDominance() {
        DispatchEvent e = event();
        LocalDateTime now = LocalDateTime.of(2026, 5, 5, 5, 5);
        EventEditPlanner.applyScreenDominanceTimeShift(e, now);
        assertEquals(ProjectEventStatusEnum.STARTED, e.getEventStatus());
        assertEquals(now, e.getStartTime());
        assertEquals(Duration.ofHours(1), Duration.between(e.getStartTime(), e.getEndTime()));
        DispatchEvent bad = event();
        bad.setEndTime(bad.getStartTime());
        EventEditPlanner.applyScreenDominanceTimeShift(bad, now);
        assertEquals(t0, bad.getEndTime());
    }

    @Test
    @DisplayName("Planner·内容策略 topics 语义：update(空列表也覆盖) vs batch(非空才覆盖)")
    void contentPatchTopicsSemantics() {
        DispatchEventUpdateDTO dto = new DispatchEventUpdateDTO();
        dto.setTopics(new ArrayList<>());
        assertTrue(EventEditPlanner.needsContentUpdate(dto, true));
        assertFalse(EventEditPlanner.needsContentUpdate(dto, false));
        Map<String, Object> cs = new HashMap<>();
        EventEditPlanner.applyContentPatch(cs, dto, true);
        assertTrue(cs.containsKey("topics"));
        Map<String, Object> cs2 = new HashMap<>();
        EventEditPlanner.applyContentPatch(cs2, dto, false);
        assertFalse(cs2.containsKey("topics"));
    }

    // ---------------------------------------------------------------- EventEditValidator

    @Test
    @DisplayName("Validator·cleanTaskData：去 tagId、不改入参、targetUrl 非空白才补")
    void cleanTaskData() {
        Map<String, Object> raw = new HashMap<>(Map.of("tagId", "x", "k", "v"));
        Map<String, Object> out = EventEditValidator.cleanTaskData(raw, " ");
        assertEquals(Map.of("k", "v"), out);
        assertTrue(raw.containsKey("tagId"));
        assertEquals("http://t", EventEditValidator.cleanTaskData(raw, "http://t").get("target_url"));
    }

    @Test
    @DisplayName("Validator·filterBatchEvents：无 id / 不存在 / 非未开始 / 已过期 丢弃并分别计数")
    void filterBatch() {
        DispatchEvent ok = event();
        DispatchEvent started = event();
        started.setEventStatus(ProjectEventStatusEnum.STARTED);
        DispatchEvent expired = event();
        expired.setEndTime(t0.minusDays(1));
        Map<String, DispatchEvent> exist = Map.of("1", ok, "2", started, "3", expired);
        List<DispatchEventUpdateDTO> dtos = new ArrayList<>();
        for (String id : new String[]{"1", "2", "3", "9", null}) {
            DispatchEventUpdateDTO d = new DispatchEventUpdateDTO();
            d.setEventId(id);
            dtos.add(d);
        }
        EventEditValidator.BatchFilterResult r = EventEditValidator.filterBatchEvents(dtos, exist, t0);
        // P6a/B15 改：旧期望 effective=1、skippedNonNotStarted=1（STARTED 被跳过）；新：STARTED 放行 → effective=2，无终态被跳过
        assertEquals(2, r.effective().size());
        assertEquals(0, r.skippedNonNotStarted());
        assertEquals(1, r.skippedExpired());
        assertTrue(r.skippedTerminalIds().isEmpty());
    }

    // ---------------------------------------------------------------- DispatchCacheRepository

    @SuppressWarnings("unchecked")
    @Test
    @DisplayName("DispatchCacheRepository：key 逐字不变；最近活跃时间支持 LocalDateTime 与 'yyyy-MM-dd HH:mm:ss' 字符串；缺失为 null")
    void cacheRepoKeysAndParsing() throws Exception {
        assertEquals("dispatch:event:undo:stack100", DispatchCacheRepository.undoKey(100L));
        assertEquals("dispatch:project:last:active:100", DispatchCacheRepository.lastActiveKey(100L));
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        ValueOperations<String, Object> ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        DispatchCacheRepository repo = new DispatchCacheRepository();
        Field f = DispatchCacheRepository.class.getDeclaredField("redisTemplate");
        f.setAccessible(true);
        f.set(repo, redis);
        when(ops.get("dispatch:project:last:active:1")).thenReturn(t0);
        when(ops.get("dispatch:project:last:active:2")).thenReturn("2026-01-01 10:00:00");
        assertEquals(t0, repo.getLastActive(1L));
        assertEquals(t0, repo.getLastActive(2L));
        assertNull(repo.getLastActive(3L));
        repo.setLastActive(1L, t0);
        verify(ops).set("dispatch:project:last:active:1", t0);
        repo.clearUndo(100L);
        verify(redis).delete("dispatch:event:undo:stack100");
        repo.clearLastActive(100L);
        verify(redis).delete("dispatch:project:last:active:100");
    }

    // ---------------------------------------------------------------- ContentScheduleRegistry.hasEventState

    @Test
    @DisplayName("Registry·hasEventState：登记前 false；幂等标记 / 目标计数登记后 true；cancelEvent 后 false")
    void registryHasEventState() {
        ContentScheduleRegistry r = new ContentScheduleRegistry();
        try {
            assertFalse(r.hasEventState(1L));
            assertFalse(r.hasEventState(null));
            r.tryMarkScheduled(1L);
            assertTrue(r.hasEventState(1L));
            r.cancelEvent(1L);
            assertFalse(r.hasEventState(1L));
            r.setTarget(2L, 5);
            assertTrue(r.hasEventState(2L));
        } finally {
            r.shutdown();
        }
    }
}
