package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventAddDTO;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventBatchUpdateDTO;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventUpdateDTO;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.enums.EntryRhythmEnum;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.vo.dispatch.DeviceInfoVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 第 4 阶段「有意行为变化」用例（旧期望 → 新期望 见各 DisplayName）：
 * D3 编辑后清理已登记的派发计划；D9 话题池落库失败使编辑失败；
 * 第 5 阶段 B1~B6：批量编辑与 updateEvent 在话题池 / 撤销快照 / 派发计划重置上保持一致。
 */
class EventEditIntentionalChangesTest {

    private EventEditHarness h;
    private LocalDateTime now;

    @BeforeEach
    void setUp() {
        h = new EventEditHarness();
        now = LocalDateTime.now();
    }

    private DispatchEvent notStarted(long id) {
        return h.addEvent(id, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(1), now.plusHours(2), 55, 5);
    }

    private static DispatchEventUpdateDTO upd(long id) {
        DispatchEventUpdateDTO d = new DispatchEventUpdateDTO();
        d.setEventId(String.valueOf(id));
        return d;
    }

    private static Map<String, Object> topic(String id, List<String> pool) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("name", "n");
        m.put("percentage", 100);
        m.put("contentPool", pool);
        m.put("expansionCount", 1);
        return m;
    }

    // ============================================================ D3：派发计划重置

    @Test
    @DisplayName("D3·updateEvent 改时间且计划已登记：旧=不清理 → 新=cancelForEvent 一次（在立即执行/job 更新之前）")
    void updateTimeResetsRegisteredPlan() {
        notStarted(1);
        when(h.contentScheduleService.hasScheduledPlan(1L)).thenReturn(true);
        DispatchEventUpdateDTO d = upd(1);
        d.setEndTime(now.plusHours(9));
        h.core.updateEvent(d);
        verify(h.contentScheduleService, times(1)).cancelForEvent(1L);
    }

    @Test
    @DisplayName("D3·updateEvent 改设备数量 / 话题 / 互动密度：同样触发清理")
    void updateDevicesTopicsDensityReset() {
        for (int i = 0; i < 3; i++) {
            EventEditHarness hh = new EventEditHarness();
            hh.addEvent(1, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(1), now.plusHours(2), 55, 5);
            when(hh.contentScheduleService.hasScheduledPlan(1L)).thenReturn(true);
            DispatchEventUpdateDTO d = upd(1);
            if (i == 0) d.setExecuteCount(9);
            if (i == 1) d.setInteractionIntimacy(7);
            if (i == 2) d.setTopics(new ArrayList<>(List.of(topic("tp", List.of("a")))));
            hh.core.updateEvent(d);
            verify(hh.contentScheduleService, times(1)).cancelForEvent(1L);
        }
    }

    @Test
    @DisplayName("D3·updateEvent 只改名称/赛道/风控：不清理（旧=不清理 → 新=不清理）")
    void updateNameOnlyDoesNotReset() {
        notStarted(1);
        when(h.contentScheduleService.hasScheduledPlan(1L)).thenReturn(true);
        DispatchEventUpdateDTO d = upd(1);
        d.setEventName("renamed");
        d.setTrack("t");
        d.setDeviceExclusion(true);
        h.core.updateEvent(d);
        verify(h.contentScheduleService, never()).cancelForEvent(1L);
    }

    @Test
    @DisplayName("D3·updateEvent 改时间但计划未登记：不清理")
    void updateTimeWithoutRegisteredPlan() {
        notStarted(1);
        DispatchEventUpdateDTO d = upd(1);
        d.setEndTime(now.plusHours(9));
        h.core.updateEvent(d);
        verify(h.contentScheduleService, never()).cancelForEvent(1L);
    }

    @Test
    @DisplayName("D3·执行中编辑拆分：原事件设备数收缩，已登记的原计划被清理（拆分事件自己重新调度）")
    void splitResetsOriginalPlan() {
        h.addEvent(1, ProjectEventStatusEnum.STARTED, now.minusMinutes(10), now.plusMinutes(50), 55, 5);
        h.addTask(1, 11, "t1");
        when(h.contentScheduleService.hasScheduledPlan(1L)).thenReturn(true);
        DispatchEventUpdateDTO d = upd(1);
        d.setEventName("N");
        d.setTotalDevices(5);
        h.core.updateEvent(d);
        verify(h.contentScheduleService, times(1)).cancelForEvent(1L);
    }

    @Test
    @DisplayName("D3·batchUpdateEvent：改时间的事件清理，只改名称的不清理")
    void batchResets() {
        notStarted(1);
        notStarted(2);
        when(h.contentScheduleService.hasScheduledPlan(1L)).thenReturn(true);
        when(h.contentScheduleService.hasScheduledPlan(2L)).thenReturn(true);
        DispatchEventUpdateDTO d1 = upd(1);
        d1.setEndTime(now.plusHours(9));
        DispatchEventUpdateDTO d2 = upd(2);
        d2.setEventName("only-name");
        DispatchEventBatchUpdateDTO b = new DispatchEventBatchUpdateDTO();
        b.setProjectId("100");
        b.setEvents(new ArrayList<>(List.of(d1, d2)));
        h.core.batchUpdateEvent(b);
        verify(h.contentScheduleService, times(1)).cancelForEvent(1L);
        verify(h.contentScheduleService, never()).cancelForEvent(2L);
    }

    // ============================================================ D9：话题池落库失败

    @Test
    @DisplayName("D9·updateEvent 话题池落库失败：旧=吞异常、接口成功、照常推 WS → 新=抛 BusinessException、不推 WS")
    void updateTopicSaveFailureFailsEdit() {
        notStarted(1);
        h.failTopicSave = true;
        DispatchEventUpdateDTO d = upd(1);
        d.setTopics(new ArrayList<>(List.of(topic("tp1", List.of("a")))));
        assertThrows(BusinessException.class, () -> h.core.updateEvent(d));
        assertTrue(h.changedEvents().isEmpty());
    }

    @Test
    @DisplayName("D9·updateEvent 话题数据本身无法规整（contentPool 含 null）：在清空旧话题表之前就失败，旧话题池保持不变")
    void updateInvalidTopicKeepsOldPool() {
        notStarted(1);
        h.addTopic(1, "old", 100, "x", 1);
        DispatchEventUpdateDTO d = upd(1);
        d.setTopics(new ArrayList<>(List.of(topic("tp1", Arrays.asList("a", null)))));
        assertThrows(BusinessException.class, () -> h.core.updateEvent(d));
        assertEquals(List.of("old"), h.topics.stream().map(t -> t.getTopicId()).toList());
        assertTrue(h.removes.stream().noneMatch(s -> s.startsWith("topic|")));
    }

    @Test
    @DisplayName("R18·updateEvent topics 空列表：旧=不碰话题表（话题残留，事件仍走内容节奏）→ 新=清话题表与话题设备关联、topicContentQuantity 清空；不带 topics(null)=不动")
    void updateEmptyTopicsClearsTopicPool() {
        DispatchEvent e = notStarted(1);
        h.addTopic(1, "old", 100, "x", 1);
        e.setTopicContentQuantity("{\"old\":3}");
        DispatchEventUpdateDTO none = upd(1);
        none.setEventName("renamed");
        h.core.updateEvent(none);
        assertEquals(List.of("old"), h.topics.stream().map(t -> t.getTopicId()).toList(), "null topics 不动话题表");
        DispatchEventUpdateDTO d = upd(1);
        d.setTopics(new ArrayList<>());
        h.core.updateEvent(d);
        assertTrue(h.topics.isEmpty(), "话题表应清空");
        assertTrue(h.topicDevices.isEmpty(), "话题设备关联应清空");
        assertEquals(null, e.getTopicContentQuantity());
        assertTrue(h.removes.stream().anyMatch(s -> s.startsWith("topic|")));
        assertTrue(h.removes.stream().anyMatch(s -> s.startsWith("topicDevice|")));
    }

    @Test
    @DisplayName("D9·addEvent 保守不变：话题池落库失败仍不抛异常（先建事件再落话题的容错）")
    void addEventStillSwallows() {
        h.failTopicSave = true;
        DispatchEventAddDTO a = new DispatchEventAddDTO();
        a.setProjectId("100");
        a.setEventName("e");
        a.setStartTime(now.plusHours(1));
        a.setEndTime(now.plusHours(2));
        a.setTopics(new ArrayList<>(List.of(topic("tp1", List.of("a")))));
        assertDoesNotThrow(() -> h.core.addEvent(a));
        assertEquals(1, h.events.size());
    }

    // ============================================================ 其它：撤销快照 / WS 仍在

    @Test
    @DisplayName("updateEvent·严格模式不影响正常话题编辑：成功路径照常推 WS 与撤销快照")
    void updateTopicSuccessStillPublishes() {
        notStarted(1);
        DispatchEventUpdateDTO d = upd(1);
        d.setEntryRhythm(EntryRhythmEnum.LINEAR);
        d.setTopics(new ArrayList<>(List.of(topic("tp1", List.of("a", "b")))));
        d.setDevices(new ArrayList<DeviceInfoVO>());
        h.core.updateEvent(d);
        assertEquals(1, h.changedEvents().size());
        assertEquals(1, h.redisLists.get("dispatch:event:undo:stack100").size());
        assertEquals("LINEAR", h.strategyContent(1, EventStrategyEnum.BEHAVIOR_STRATEGY).get("entryRhythm"));
    }

    // ============================================================ 第 5 阶段：批量编辑同步话题表

    private DispatchEventBatchUpdateDTO batch(DispatchEventUpdateDTO... ds) {
        DispatchEventBatchUpdateDTO b = new DispatchEventBatchUpdateDTO();
        b.setProjectId("100");
        b.setEvents(new ArrayList<>(List.of(ds)));
        return b;
    }

    @Test
    @DisplayName("B1·batchUpdateEvent 改话题：旧=只改策略 JSON → 新=先清后建话题表(deviceType/设备关联行)、重算 topicContentQuantity")
    void batchTopicsSyncTablesAndQuantity() {
        DispatchEvent e = notStarted(1);   // 周期 60 分钟
        h.addTopic(1, "old", 100, "x", 1);
        h.addStrategy(1, EventStrategyEnum.CONTENT_STRATEGY, new LinkedHashMap<>(Map.of("interactionIntimacy", 1)));
        DispatchEventUpdateDTO d = upd(1);
        d.setInteractionIntimacy(2);
        Map<String, Object> tp = topic("tp1", List.of("a", "b"));
        tp.put("deviceType", new ArrayList<>(List.of("77")));
        Map<String, Object> dev = new LinkedHashMap<>();
        dev.put("deviceId", "21");
        dev.put("deviceIp", "1.1.1.21");
        tp.put("devices", new ArrayList<>(List.of(dev)));
        d.setTopics(new ArrayList<>(List.of(tp)));
        h.core.batchUpdateEvent(batch(d));

        int topicRemove = indexOfRemove("topic|");
        int topicDeviceRemove = indexOfRemove("topicDevice|");
        assertTrue(topicRemove >= 0 && topicDeviceRemove >= 0);
        assertEquals(List.of("tp1"), h.topics.stream().map(t -> t.getTopicId()).toList());
        assertEquals("77", h.topics.get(0).getDeviceType());
        assertEquals(2, h.topics.get(0).getInteractionIntimacy());
        assertEquals(1, h.topicDevices.size());
        assertEquals("21", h.topicDevices.get(0).getDeviceId());
        assertEquals("{\"tp1\":2}", e.getTopicContentQuantity());
        assertEquals("{\"tp1\":2}", h.eventUpdateBatches.get(0).get(0).getTopicContentQuantity());
    }

    private int indexOfRemove(String prefix) {
        for (int i = 0; i < h.removes.size(); i++) {
            if (h.removes.get(i).startsWith(prefix)) return i;
        }
        return -1;
    }

    @Test
    @DisplayName("B2·batchUpdateEvent 改话题且计划已登记：触发 cancelForEvent；一次批量只推一个撤销快照（含全部事件、改动之前取）")
    void batchTopicsResetAndSingleUndoSnapshot() {
        DispatchEvent e1 = notStarted(1);
        notStarted(2);
        when(h.contentScheduleService.hasScheduledPlan(1L)).thenReturn(true);
        when(h.contentScheduleService.hasScheduledPlan(2L)).thenReturn(true);
        DispatchEventUpdateDTO d1 = upd(1);
        d1.setEventName("renamed");
        d1.setTopics(new ArrayList<>(List.of(topic("tp", List.of("a")))));
        DispatchEventUpdateDTO d2 = upd(2);
        d2.setTrack("only-track");
        h.core.batchUpdateEvent(batch(d1, d2));
        verify(h.contentScheduleService, times(1)).cancelForEvent(1L);
        verify(h.contentScheduleService, never()).cancelForEvent(2L);
        List<Object> undo = h.redisLists.get("dispatch:event:undo:stack100");
        assertEquals(1, undo.size());
        String snap = (String) undo.get(0);
        assertTrue(snap.contains("\"1\"") && snap.contains("\"2\""));
        assertTrue(snap.contains("evt-1"), "快照应是改名之前的事件数据");
        assertEquals("renamed", e1.getEventName());
    }

    @Test
    @DisplayName("B3·batchUpdateEvent 不带话题（只改时间/名称）：不清不建话题表，不多余写话题相关表")
    void batchWithoutTopicsDoesNotTouchTopicTables() {
        notStarted(1);
        h.addTopic(1, "old", 100, "x", 1);
        DispatchEventUpdateDTO d = upd(1);
        d.setEventName("n");
        d.setEndTime(now.plusHours(9));
        h.core.batchUpdateEvent(batch(d));
        assertTrue(h.removes.stream().noneMatch(s -> s.startsWith("topic|") || s.startsWith("topicDevice|")));
        assertEquals(List.of("old"), h.topics.stream().map(t -> t.getTopicId()).toList());
        // 话题空列表同 updateEvent：不处理话题表
        DispatchEventUpdateDTO d2 = upd(1);
        d2.setTopics(new ArrayList<>());
        h.core.batchUpdateEvent(batch(d2));
        assertTrue(h.removes.stream().noneMatch(s -> s.startsWith("topic|") || s.startsWith("topicDevice|")));
    }

    @Test
    @DisplayName("B4·batchUpdateEvent 话题数据无法规整：带事件 id 抛 BusinessException，旧话题表不动，不推 WS")
    void batchInvalidTopicKeepsOldPool() {
        notStarted(1);
        h.addTopic(1, "old", 100, "x", 1);
        DispatchEventUpdateDTO d = upd(1);
        d.setTopics(new ArrayList<>(List.of(topic("tp1", Arrays.asList("a", null)))));
        BusinessException ex = assertThrows(BusinessException.class, () -> h.core.batchUpdateEvent(batch(d)));
        assertTrue(ex.getMessage().contains("1"));
        assertEquals(List.of("old"), h.topics.stream().map(t -> t.getTopicId()).toList());
        assertTrue(h.removes.stream().noneMatch(s -> s.startsWith("topic|")));
        assertTrue(h.published.isEmpty());
    }

    @Test
    @DisplayName("B5·batchUpdateEvent 第 2 个事件话题落库失败：异常信息含其事件 id、第 3 个事件不处理、第 1 个不回滚、不推 WS、已入库事件的旧派发计划仍清理")
    void batchSecondEventFailsStopsAndNamesEvent() {
        notStarted(1);
        notStarted(2);
        notStarted(3);
        h.addTopic(3, "old3", 100, "x", 1);
        h.failTopicSaveEventIds.add(2L);
        when(h.contentScheduleService.hasScheduledPlan(1L)).thenReturn(true);
        DispatchEventUpdateDTO d1 = upd(1);
        d1.setTopics(new ArrayList<>(List.of(topic("t1", List.of("a")))));
        DispatchEventUpdateDTO d2 = upd(2);
        d2.setTopics(new ArrayList<>(List.of(topic("t2", List.of("a")))));
        DispatchEventUpdateDTO d3 = upd(3);
        d3.setTopics(new ArrayList<>(List.of(topic("t3", List.of("a")))));
        BusinessException ex = assertThrows(BusinessException.class, () -> h.core.batchUpdateEvent(batch(d1, d2, d3)));
        assertTrue(ex.getMessage().contains("事件 2 "), ex.getMessage());
        assertEquals(List.of("t1"), h.topics.stream().filter(t -> t.getEventId() == 1L).map(t -> t.getTopicId()).toList());
        assertEquals(List.of("old3"), h.topics.stream().filter(t -> t.getEventId() == 3L).map(t -> t.getTopicId()).toList());
        assertTrue(h.published.isEmpty());
        verify(h.contentScheduleService, times(1)).cancelForEvent(1L);
    }

    @Test
    @DisplayName("B6·batchUpdateEvent 全被过滤：不推撤销快照")
    void batchAllFilteredNoSnapshot() {
        // P6a/B15 改：旧用 STARTED 事件（现已放行，走 updateEvent）；改用 FINISHED 终态事件保持「全被过滤」语义
        h.addEvent(2, ProjectEventStatusEnum.FINISHED, now.plusHours(1), now.plusHours(2), 56, 1);
        DispatchEventUpdateDTO d = upd(2);
        d.setTopics(new ArrayList<>(List.of(topic("t", List.of("a")))));
        h.core.batchUpdateEvent(batch(d));
        assertTrue(h.redisLists.isEmpty());
        assertTrue(h.topics.isEmpty());
    }
}
