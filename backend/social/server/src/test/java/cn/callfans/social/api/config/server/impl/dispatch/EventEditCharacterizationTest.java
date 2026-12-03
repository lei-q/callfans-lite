package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.CronUtils;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventAddDTO;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventBatchUpdateDTO;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventQueryDTO;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventUpdateDTO;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchEventDevice;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchTopic;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.EntryRhythmEnum;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.vo.dispatch.DeviceInfoVO;
import cn.callfans.social.api.config.api.vo.dispatch.DispatchEventVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 第 4 阶段：事件编辑（updateEvent / batchUpdateEvent / addEvent / queryEventList）特征测试。
 * 先在旧实现上跑通，重构后期望不变（仅「有意行为变化」相关用例在文件末尾单列，注明旧→新）。
 */
class EventEditCharacterizationTest {

    private static final String UNDO_KEY = "dispatch:event:undo:stack100";

    private EventEditHarness h;
    private LocalDateTime now;

    @BeforeEach
    void setUp() {
        h = new EventEditHarness();
        now = LocalDateTime.now();
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private DispatchEvent notStarted(long id) {
        return h.addEvent(id, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(1), now.plusHours(2), 55, 5);
    }

    private static DispatchEventUpdateDTO upd(long id) {
        DispatchEventUpdateDTO d = new DispatchEventUpdateDTO();
        d.setEventId(String.valueOf(id));
        return d;
    }

    private static DeviceInfoVO dev(String id) {
        DeviceInfoVO d = new DeviceInfoVO();
        d.setDeviceId(id);
        d.setDeviceIp("1.1.1." + id);
        return d;
    }

    private static Map<String, Object> topic(String id, int pct, List<String> pool) {
        return map("id", id, "name", "n-" + id, "percentage", pct, "contentPool", pool, "expansionCount", 1);
    }

    // ================================================================ updateEvent

    @Test
    @DisplayName("updateEvent·事件不存在：直接返回，不推快照、不推 WS")
    void updateMissingEvent() {
        h.core.updateEvent(upd(999));
        assertTrue(h.redisLists.isEmpty());
        assertTrue(h.published.isEmpty());
        verify(h.eventSvc, never()).updateById(any(DispatchEvent.class));
    }

    @Test
    @DisplayName("updateEvent·改名称+时间（未开始）：startTime 变化则 +2 分钟、endTime 直取；推撤销快照；XXL-Job cron 用库里 startTime（P6a/B3 改，原为 dto.startTime）；推 WS 一次")
    void updateTimesNotStarted() {
        DispatchEvent e = notStarted(1);
        DispatchEventUpdateDTO d = upd(1);
        d.setEventName("new-name");
        d.setStartTime(now.plusHours(3));
        d.setEndTime(now.plusHours(4));
        h.core.updateEvent(d);

        assertEquals("new-name", e.getEventName());
        assertEquals(now.plusHours(3).plusMinutes(2), e.getStartTime());
        assertEquals(now.plusHours(4), e.getEndTime());
        assertEquals(1, h.eventUpdateById.size());
        assertEquals(1, h.redisLists.get(UNDO_KEY).size());
        assertTrue(((String) h.redisLists.get(UNDO_KEY).get(0)).contains("\"eventId\":1"));
        assertEquals(1, h.jobUpdates.size());
        assertEquals(55, h.jobUpdates.get(0).getId());
        assertEquals("1", h.jobUpdates.get(0).getExecutorParam());
        assertEquals("new-name", h.jobUpdates.get(0).getJobDesc());
        // P6a/B3 改：旧期望 cron = dto.startTime；新：cron = 库里 startTime（dto+2 分钟），保证到点触发时 executeEvent 不会因「startTime 在未来」拒绝
        assertEquals(CronUtils.toCronExpression(now.plusHours(3).plusMinutes(2)), h.jobUpdates.get(0).getScheduleConf());
        assertEquals("dispatchEventJob", h.jobUpdates.get(0).getExecutorHandler());
        assertTrue(h.executedEvents.isEmpty());
        assertEquals(1, h.changedEvents().size());
        assertEquals("100", h.changedEvents().get(0).getProjectId());
        assertEquals(1L, h.changedEvents().get(0).getEventId());
    }

    @Test
    @DisplayName("updateEvent·startTime 与原值相同：不 +2 分钟")
    void updateSameStartTime() {
        DispatchEvent e = notStarted(1);
        LocalDateTime orig = e.getStartTime();
        DispatchEventUpdateDTO d = upd(1);
        d.setStartTime(orig);
        h.core.updateEvent(d);
        assertEquals(orig, e.getStartTime());
    }

    @Test
    @DisplayName("updateEvent·拖到过去（未开始）：立即 executeEvent，不更新 XXL-Job；startTime 落库为 dto 值（两次 updateById）")
    void updatePastStartExecutesImmediately() {
        DispatchEvent e = notStarted(1);
        DispatchEventUpdateDTO d = upd(1);
        LocalDateTime past = now.minusMinutes(10);
        d.setStartTime(past);
        h.core.updateEvent(d);
        assertEquals(past, e.getStartTime());
        assertEquals(2, h.eventUpdateById.size());
        assertEquals(past.plusMinutes(2), h.eventUpdateById.get(0).getStartTime());
        assertEquals(past, h.eventUpdateById.get(1).getStartTime());
        assertEquals(List.of(1L), h.executedEvents);
        assertTrue(h.jobUpdates.isEmpty());
    }

    @Test
    @DisplayName("updateEvent·无 jobId：改时间不更新 XXL-Job")
    void updateNoJobId() {
        h.addEvent(1, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(1), now.plusHours(2), null, 5);
        DispatchEventUpdateDTO d = upd(1);
        d.setStartTime(now.plusHours(5));
        h.core.updateEvent(d);
        assertTrue(h.jobUpdates.isEmpty());
        assertTrue(h.executedEvents.isEmpty());
    }

    @Test
    @DisplayName("updateEvent·暂停/已完成状态也走普通编辑分支（无状态校验、不拆分）")
    void updateNonStartedStatuses() {
        for (ProjectEventStatusEnum st : List.of(ProjectEventStatusEnum.PAUSED, ProjectEventStatusEnum.FINISHED)) {
            EventEditHarness hh = new EventEditHarness();
            DispatchEvent e = hh.addEvent(1, st, now.plusHours(1), now.plusHours(2), 55, 5);
            DispatchEventUpdateDTO d = upd(1);
            d.setEventName("renamed-" + st);
            d.setEndTime(now.plusHours(9));
            hh.core.updateEvent(d);
            assertEquals("renamed-" + st, e.getEventName());
            assertEquals(now.plusHours(9), e.getEndTime());
            assertEquals(st, e.getEventStatus());
            assertEquals(1, hh.events.size());
        }
    }

    @Test
    @DisplayName("updateEvent·改设备数量（devices 列表）：totalDevices=dto.totalDevices，旧绑定删除→新绑定保存，行为策略 totalDevices=列表大小")
    void updateDevices() {
        DispatchEvent e = notStarted(1);
        h.addBinding(1, 11);
        h.addBinding(1, 12);
        h.addStrategy(1, EventStrategyEnum.BEHAVIOR_STRATEGY, map("totalDevices", 2));
        h.poolDeviceIds.addAll(List.of("21", "22", "23"));
        DispatchEventUpdateDTO d = upd(1);
        d.setDevices(List.of(dev("21"), dev("22"), dev("23")));
        d.setTotalDevices(3);
        h.core.updateEvent(d);

        assertEquals(3, e.getTotalDevices());
        assertEquals(Set.of(21L, 22L, 23L), h.bindings.stream().map(DispatchEventDevice::getDeviceId).collect(Collectors.toSet()));
        assertEquals(3, h.bindings.size());
        assertEquals(3, h.strategyContent(1, EventStrategyEnum.BEHAVIOR_STRATEGY).get("totalDevices"));
    }

    @Test
    @DisplayName("updateEvent·devices 为空列表：清空绑定，totalDevices=dto.totalDevices，行为策略 totalDevices=0")
    void updateDevicesEmptyList() {
        DispatchEvent e = notStarted(1);
        h.addBinding(1, 11);
        h.addStrategy(1, EventStrategyEnum.BEHAVIOR_STRATEGY, map("totalDevices", 1));
        DispatchEventUpdateDTO d = upd(1);
        d.setDevices(new ArrayList<>());
        d.setTotalDevices(0);
        h.core.updateEvent(d);
        assertTrue(h.bindings.isEmpty());
        assertEquals(0, e.getTotalDevices());
        assertEquals(0, h.strategyContent(1, EventStrategyEnum.BEHAVIOR_STRATEGY).get("totalDevices"));
    }

    @Test
    @DisplayName("updateEvent·只给 executeCount（无 devices）：totalDevices=executeCount，行为策略 upsert totalDevices")
    void updateExecuteCount() {
        DispatchEvent e = notStarted(1);
        h.addStrategy(1, EventStrategyEnum.BEHAVIOR_STRATEGY, map("totalDevices", 5, "entryRhythm", "LINEAR"));
        DispatchEventUpdateDTO d = upd(1);
        d.setExecuteCount(7);
        h.core.updateEvent(d);
        assertEquals(7, e.getTotalDevices());
        Map<String, Object> bs = h.strategyContent(1, EventStrategyEnum.BEHAVIOR_STRATEGY);
        assertEquals(7, bs.get("totalDevices"));
        assertEquals("LINEAR", bs.get("entryRhythm"));
    }

    @Test
    @DisplayName("updateEvent·改话题：先清表再重建；topicContentQuantity 按 floor(min(base, MxN)) 重算；内容策略保存 topics/互动密度；话题 interactionIntimacy 由 DTO 顶层同步")
    void updateTopics() {
        DispatchEvent e = notStarted(1);   // 周期 60 分钟
        h.addTopic(1, "old", 100, "x", 1);
        h.addStrategy(1, EventStrategyEnum.CONTENT_STRATEGY, map("interactionIntimacy", 1));
        DispatchEventUpdateDTO d = upd(1);
        d.setInteractionIntimacy(2);
        d.setTopics(new ArrayList<>(List.of(topic("tp1", 100, List.of("a", "b")))));
        h.core.updateEvent(d);

        assertTrue(h.removes.stream().anyMatch(s -> s.startsWith("topicDevice|")));
        assertTrue(h.removes.stream().anyMatch(s -> s.startsWith("topic|")));
        assertEquals(1, h.topics.size());
        assertEquals("tp1", h.topics.get(0).getTopicId());
        assertEquals(2, h.topics.get(0).getInteractionIntimacy());
        assertEquals("a\nb", h.topics.get(0).getContent());
        assertEquals("{\"tp1\":2}", e.getTopicContentQuantity());
        Map<String, Object> cs = h.strategyContent(1, EventStrategyEnum.CONTENT_STRATEGY);
        assertEquals(2, cs.get("interactionIntimacy"));
        assertNotNull(cs.get("topics"));
    }

    @Test
    @DisplayName("updateEvent·只改时间：topicContentQuantity 用 DB 现有话题 + contentStrategy 互动密度重算")
    void updateTimeRecomputesQuantityFromDb() {
        DispatchEvent e = notStarted(1);    // 60 分钟
        h.addTopic(1, "tp1", 100, "a\nb\nc\nd\ne", 1);
        h.addStrategy(1, EventStrategyEnum.CONTENT_STRATEGY, map("interactionIntimacy", 1));
        DispatchEventUpdateDTO d = upd(1);
        d.setEndTime(e.getStartTime().plusMinutes(3));   // 周期 3 分钟 → base=3, M*N=5 → 3
        h.core.updateEvent(d);
        assertEquals("{\"tp1\":3}", e.getTopicContentQuantity());
    }

    @Test
    @DisplayName("updateEvent·taskData：移除 tagId，补 target_url")
    void updateTaskData() {
        DispatchEvent e = notStarted(1);
        h.project.setTargetUrl("http://t");
        DispatchEventUpdateDTO d = upd(1);
        d.setTaskData(map("tagId", "x", "k", "v"));
        h.core.updateEvent(d);
        assertEquals(map("k", "v", "target_url", "http://t"), e.getTaskData());
    }

    @Test
    @DisplayName("updateEvent·策略分支：行为/内容/风控字段按需合并写入")
    void updateStrategies() {
        notStarted(1);
        h.addStrategy(1, EventStrategyEnum.RISK_STRATEGY, map("actionFailureRate", 0.5));
        DispatchEventUpdateDTO d = upd(1);
        d.setEntryRhythm(EntryRhythmEnum.LINEAR);
        d.setExpansionMode("CONTINUOUS_RANDOM");
        d.setInteractionMode("m1");
        d.setDeviceExclusion(true);
        h.core.updateEvent(d);
        Map<String, Object> bs = h.strategyContent(1, EventStrategyEnum.BEHAVIOR_STRATEGY);
        assertEquals("LINEAR", bs.get("entryRhythm"));
        assertEquals("CONTINUOUS_RANDOM", bs.get("expansionMode"));
        assertEquals("m1", h.strategyContent(1, EventStrategyEnum.CONTENT_STRATEGY).get("interactionMode"));
        Map<String, Object> rs = h.strategyContent(1, EventStrategyEnum.RISK_STRATEGY);
        assertEquals(0.5, rs.get("actionFailureRate"));
        assertEquals(true, rs.get("deviceExclusion"));
    }

    @Test
    @DisplayName("updateEvent·霸屏：startTime 拨到 now，endTime 按原周期平移，未开始→已开始")
    void updateScreenDominance() {
        DispatchEvent e = notStarted(1);
        DispatchEventUpdateDTO d = upd(1);
        d.setIsScreenDominance(true);
        h.core.updateEvent(d);
        assertEquals(ProjectEventStatusEnum.STARTED, e.getEventStatus());
        assertTrue(Duration.between(e.getStartTime(), LocalDateTime.now()).abs().getSeconds() < 5);
        assertEquals(Duration.ofHours(1), Duration.between(e.getStartTime(), e.getEndTime()));
    }

    @Test
    @DisplayName("updateEvent·执行中且无已执行任务：不拆分，正常编辑")
    void updateStartedNoTasksNoSplit() {
        DispatchEvent e = h.addEvent(1, ProjectEventStatusEnum.STARTED, now.minusMinutes(10), now.plusMinutes(50), 55, 5);
        DispatchEventUpdateDTO d = upd(1);
        d.setEventName("N");
        h.core.updateEvent(d);
        assertEquals(1, h.events.size());
        assertEquals("N", e.getEventName());
        assertEquals(5, e.getTotalDevices());
        assertTrue(h.jobStops.isEmpty());
        assertEquals(55, e.getJobId());
    }

    @Test
    @DisplayName("updateEvent·执行中且已有已执行设备：原事件收缩为已执行数并 remove job（P6a/B17 改，原为 stop）；创建『-剩余』拆分事件承接未执行设备、注册并启动 job、复制策略")
    void updateStartedSplits() {
        DispatchEvent e = h.addEvent(1, ProjectEventStatusEnum.STARTED, now.minusMinutes(10), now.plusMinutes(50), 55, 5);
        for (long dId = 11; dId <= 15; dId++) h.addBinding(1, dId);
        h.addTask(1, 11, "t1");
        h.addTask(1, 12, "t2");
        h.addTask(1, 12, "t2-离场");
        h.addStrategy(1, EventStrategyEnum.BEHAVIOR_STRATEGY, map("totalDevices", 5, "entryRhythm", "LINEAR"));
        h.addStrategy(1, EventStrategyEnum.CONTENT_STRATEGY, map("interactionIntimacy", 1));
        h.addStrategy(1, EventStrategyEnum.RISK_STRATEGY, map("actionFailureRate", 0.3));
        DispatchEventUpdateDTO d = upd(1);
        d.setEventName("N");
        d.setTotalDevices(5);
        h.core.updateEvent(d);

        // 原事件
        assertEquals("N", e.getEventName());
        assertEquals(2, e.getTotalDevices());
        assertNull(e.getJobId());
        // P6a/B17 改：旧期望原事件 Job 仅 stop（jobStops==[55]，调度端泄漏）；新：remove(55)，不再 stop
        assertTrue(h.jobStops.isEmpty());
        verify(h.jobService).remove(55);
        assertEquals(ProjectEventStatusEnum.STARTED, e.getEventStatus());
        // 拆分事件
        DispatchEvent split = h.events.values().stream().filter(x -> x.getId() != 1L).findFirst().orElseThrow();
        assertEquals("N-剩余", split.getEventName());
        assertEquals(ProjectEventStatusEnum.NOT_STARTED, split.getEventStatus());
        assertEquals(3, split.getTotalDevices());
        assertEquals(Duration.ofMinutes(60), Duration.between(split.getStartTime(), split.getEndTime()));
        assertTrue(Duration.between(now.plusMinutes(2), split.getStartTime()).abs().getSeconds() < 5);
        assertEquals("prog-1", split.getProgramId());
        assertEquals(1, h.jobAdds.size());
        assertEquals(String.valueOf(split.getId()), h.jobAdds.get(0).getExecutorParam());
        assertEquals(501, split.getJobId());
        assertEquals(List.of(501), h.jobStarts);
        // 未执行设备 13/14/15 转到拆分事件
        assertEquals(Set.of(13L, 14L, 15L), h.bindings.stream().filter(b -> split.getId().equals(b.getEventId()))
                .map(DispatchEventDevice::getDeviceId).collect(Collectors.toSet()));
        assertEquals(Set.of(11L, 12L), h.bindings.stream().filter(b -> b.getEventId() == 1L)
                .map(DispatchEventDevice::getDeviceId).collect(Collectors.toSet()));
        // 策略复制
        for (EventStrategyEnum t : List.of(EventStrategyEnum.BEHAVIOR_STRATEGY, EventStrategyEnum.CONTENT_STRATEGY,
                EventStrategyEnum.RISK_STRATEGY)) {
            assertEquals(1, h.strategiesOf(split.getId(), t).size(), t.name());
        }
        // 已有行为：复制发生在原事件行为策略 totalDevices 收缩为已执行数之后，因此拆分事件的 totalDevices 也是 2（遗留行为，保持）
        assertEquals(2, h.strategyContent(split.getId(), EventStrategyEnum.BEHAVIOR_STRATEGY).get("totalDevices"));
        assertEquals(2, h.strategyContent(1, EventStrategyEnum.BEHAVIOR_STRATEGY).get("totalDevices"));
        // 快照 + WS（只推原事件一次）
        assertEquals(1, h.redisLists.get(UNDO_KEY).size());
        assertEquals(1, h.changedEvents().size());
        assertEquals(1L, h.changedEvents().get(0).getEventId());
    }

    @Test
    @DisplayName("updateEvent·拆分时用户改了时间：拆分事件取 dto 时间")
    void updateSplitUsesUserTimes() {
        h.addEvent(1, ProjectEventStatusEnum.STARTED, now.minusMinutes(10), now.plusMinutes(50), 55, 5);
        h.addTask(1, 11, "t1");
        h.addBinding(1, 11);
        h.addBinding(1, 12);
        DispatchEventUpdateDTO d = upd(1);
        d.setEventName("N");
        d.setTotalDevices(4);
        d.setStartTime(now.plusHours(3));
        d.setEndTime(now.plusHours(5));
        h.core.updateEvent(d);
        DispatchEvent split = h.events.values().stream().filter(x -> x.getId() != 1L).findFirst().orElseThrow();
        assertEquals(now.plusHours(3), split.getStartTime());
        assertEquals(now.plusHours(5), split.getEndTime());
        assertEquals(3, split.getTotalDevices());
    }

    // ================================================================ batchUpdateEvent

    private DispatchEventBatchUpdateDTO batch(DispatchEventUpdateDTO... ds) {
        DispatchEventBatchUpdateDTO b = new DispatchEventBatchUpdateDTO();
        b.setProjectId("100");
        b.setEvents(new ArrayList<>(List.of(ds)));
        return b;
    }

    @Test
    @DisplayName("batchUpdateEvent·空列表：什么都不做")
    void batchEmpty() {
        DispatchEventBatchUpdateDTO b = batch();
        h.core.batchUpdateEvent(b);
        verify(h.eventSvc, never()).updateBatchById(any(java.util.Collection.class));
        assertTrue(h.published.isEmpty());
    }

    @Test
    @DisplayName("batchUpdateEvent·过滤：非未开始 / 已过期 / 无 eventId / 不存在 全部丢弃，只剩合法事件")
    void batchFilters() {
        DispatchEvent ok = notStarted(1);
        DispatchEvent started = h.addEvent(2, ProjectEventStatusEnum.STARTED, now.plusHours(1), now.plusHours(2), 56, 1);
        DispatchEvent expired = h.addEvent(3, ProjectEventStatusEnum.NOT_STARTED, now.minusHours(3), now.minusHours(2), 57, 1);
        DispatchEventUpdateDTO d1 = upd(1);
        d1.setEventName("A");
        DispatchEventUpdateDTO d2 = upd(2);
        d2.setEventName("B");
        DispatchEventUpdateDTO d3 = upd(3);
        d3.setEventName("C");
        DispatchEventUpdateDTO d4 = new DispatchEventUpdateDTO();
        d4.setEventName("D");
        DispatchEventUpdateDTO d5 = upd(999);
        d5.setEventName("E");
        h.core.batchUpdateEvent(batch(d1, d2, d3, d4, d5));
        assertEquals("A", ok.getEventName());
        // P6a/B15 改：旧期望 STARTED 事件被过滤（名称仍为 evt-2）；新：STARTED 放行，走 updateEvent 语义被改名为 B
        assertEquals("B", started.getEventName());
        assertEquals("evt-3", expired.getEventName());
        assertEquals(1, h.eventUpdateBatches.size());
        assertEquals(List.of(1L), h.eventUpdateBatches.get(0).stream().map(DispatchEvent::getId).toList());
    }

    @Test
    @DisplayName("batchUpdateEvent·全部被过滤：不落库、不推 WS")
    void batchAllFiltered() {
        // P6a/B15 改：原用 STARTED 事件（现已放行）；改用 FINISHED 终态事件保持「全部被过滤」语义
        h.addEvent(2, ProjectEventStatusEnum.FINISHED, now.plusHours(1), now.plusHours(2), 56, 1);
        DispatchEventUpdateDTO d2 = upd(2);
        d2.setEventName("B");
        h.core.batchUpdateEvent(batch(d2));
        assertTrue(h.eventUpdateBatches.isEmpty());
        assertTrue(h.published.isEmpty());
    }

    @Test
    @DisplayName("batchUpdateEvent·改时间：startTime 直取（不 +2）；XXL-Job 用事件新 startTime 更新；WS 每项目一次（无 eventId）；一次批量推一个撤销快照")
    void batchTimes() {
        DispatchEvent e1 = notStarted(1);
        DispatchEvent e2 = h.addEvent(2, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(1), now.plusHours(2), null, 5);
        DispatchEventUpdateDTO d1 = upd(1);
        d1.setStartTime(now.plusHours(3));
        d1.setEndTime(now.plusHours(4));
        DispatchEventUpdateDTO d2 = upd(2);
        d2.setStartTime(now.plusHours(5));
        h.core.batchUpdateEvent(batch(d1, d2));
        assertEquals(now.plusHours(3), e1.getStartTime());
        assertEquals(now.plusHours(4), e1.getEndTime());
        assertEquals(now.plusHours(5), e2.getStartTime());
        assertEquals(1, h.jobUpdates.size());
        assertEquals(55, h.jobUpdates.get(0).getId());
        assertEquals("1", h.jobUpdates.get(0).getExecutorParam());
        assertEquals("evt-1", h.jobUpdates.get(0).getJobDesc());
        assertEquals(CronUtils.toCronExpression(now.plusHours(3)), h.jobUpdates.get(0).getScheduleConf());
        assertEquals(1, h.changedEvents().size());
        assertEquals("100", h.changedEvents().get(0).getProjectId());
        assertNull(h.changedEvents().get(0).getEventId());
        assertEquals(1, h.redisLists.get(UNDO_KEY).size());
    }

    @Test
    @DisplayName("batchUpdateEvent·拖到过去：项目执行中才 executeEvent；项目非执行中跳过；均不更新 XXL-Job")
    void batchPastStart() {
        notStarted(1);
        DispatchEventUpdateDTO d = upd(1);
        d.setStartTime(now.minusMinutes(5));
        h.core.batchUpdateEvent(batch(d));
        assertEquals(List.of(1L), h.executedEvents);
        assertTrue(h.jobUpdates.isEmpty());

        EventEditHarness h2 = new EventEditHarness();
        h2.project.setProjectStatus(ProjectStatusEnum.PAUSED);
        h2.addEvent(1, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(1), now.plusHours(2), 55, 5);
        DispatchEventUpdateDTO d2 = upd(1);
        d2.setStartTime(now.minusMinutes(5));
        h2.core.batchUpdateEvent(batch(d2));
        assertTrue(h2.executedEvents.isEmpty());
    }

    @Test
    @DisplayName("batchUpdateEvent·设备重绑：按 eventId 批量删旧绑定后写新绑定，行为策略 totalDevices=设备数")
    void batchDevices() {
        notStarted(1);
        h.addBinding(1, 11);
        h.addStrategy(1, EventStrategyEnum.BEHAVIOR_STRATEGY, map("totalDevices", 1));
        h.poolDeviceIds.addAll(List.of("21", "22"));
        DispatchEventUpdateDTO d = upd(1);
        d.setDevices(List.of(dev("21"), dev("22")));
        h.core.batchUpdateEvent(batch(d));
        assertEquals(Set.of(21L, 22L), h.bindings.stream().map(DispatchEventDevice::getDeviceId).collect(Collectors.toSet()));
        assertEquals(2, h.strategyContent(1, EventStrategyEnum.BEHAVIOR_STRATEGY).get("totalDevices"));
        assertTrue(h.removes.stream().anyMatch(s -> s.startsWith("binding|")));
    }

    @Test
    @DisplayName("batchUpdateEvent·executeCount：行为策略 totalDevices 更新；事件 totalDevices 不变")
    void batchExecuteCount() {
        DispatchEvent e = notStarted(1);
        h.addStrategy(1, EventStrategyEnum.BEHAVIOR_STRATEGY, map("totalDevices", 5));
        DispatchEventUpdateDTO d = upd(1);
        d.setExecuteCount(9);
        h.core.batchUpdateEvent(batch(d));
        assertEquals(9, h.strategyContent(1, EventStrategyEnum.BEHAVIOR_STRATEGY).get("totalDevices"));
        assertEquals(5, e.getTotalDevices());
    }

    @Test
    @DisplayName("batchUpdateEvent·totalDevices 直取；topicContentQuantity 每个事件都按 DB 话题 + contentStrategy 互动密度重算")
    void batchRecomputesQuantity() {
        DispatchEvent e = notStarted(1);
        h.addTopic(1, "tp1", 100, "a\nb\nc\nd\ne", 1);
        h.addStrategy(1, EventStrategyEnum.CONTENT_STRATEGY, map("interactionIntimacy", 1));
        DispatchEventUpdateDTO d = upd(1);
        d.setTotalDevices(8);
        d.setEndTime(e.getStartTime().plusMinutes(4));
        h.core.batchUpdateEvent(batch(d));
        assertEquals(8, e.getTotalDevices());
        assertEquals("{\"tp1\":4}", e.getTopicContentQuantity());
    }

    @Test
    @DisplayName("batchUpdateEvent·topics 非空：写入内容策略 JSON，同时同步话题表（与 updateEvent 一致；旧=只写 JSON、不动话题表）")
    void batchTopicsSyncTables() {
        notStarted(1);
        h.addTopic(1, "old", 100, "x", 1);
        DispatchEventUpdateDTO d = upd(1);
        d.setTopics(new ArrayList<>(List.of(topic("tpNew", 100, List.of("a")))));
        h.core.batchUpdateEvent(batch(d));
        assertNotNull(h.strategyContent(1, EventStrategyEnum.CONTENT_STRATEGY).get("topics"));
        assertEquals(List.of("tpNew"), h.topics.stream().map(DispatchTopic::getTopicId).toList());
        assertTrue(h.removes.stream().anyMatch(s -> s.startsWith("topic|")));
    }

    // ================================================================ addEvent

    private DispatchEventAddDTO addDto() {
        DispatchEventAddDTO a = new DispatchEventAddDTO();
        a.setProjectId("100");
        a.setEventName("new-evt");
        a.setProgramId("prog-9");
        a.setStartTime(now.plusHours(1));
        a.setEndTime(now.plusHours(2));
        a.setTotalDevices(2);
        return a;
    }

    @Test
    @DisplayName("addEvent·项目已过期且非执行中：抛 BusinessException，不建事件")
    void addEventTerminatedProject() {
        h.project.setEndTime(now.minusDays(1));
        h.project.setProjectStatus(ProjectStatusEnum.PAUSED);
        assertThrows(BusinessException.class, () -> h.core.addEvent(addDto()));
        assertTrue(h.events.isEmpty());
    }

    @Test
    @DisplayName("addEvent·项目已过期但执行中：允许创建")
    void addEventExpiredButExecuting() {
        h.project.setEndTime(now.minusDays(1));
        h.project.setProjectStatus(ProjectStatusEnum.EXECUTING);
        h.core.addEvent(addDto());
        assertEquals(1, h.events.size());
    }

    @Test
    @DisplayName("addEvent·完整流程：建事件(未开始)+taskData 规整+XXL-Job(项目执行中→start)+三类策略+设备绑定+话题池+topicContentQuantity+WS+VO")
    void addEventFull() {
        h.project.setTargetUrl("http://t");
        h.project.setAnchorId("anc");
        h.project.setAnchorName("anc-name");
        h.poolDeviceIds.addAll(List.of("21", "22"));
        Account acc = new Account();
        acc.setDeviceId("21");
        acc.setAppAccount("acc-21");
        h.accounts.add(acc);
        DispatchEventAddDTO a = addDto();
        a.setDevices(List.of(dev("21"), dev("22")));
        a.setExecuteCount(2);
        a.setEntryRhythm(EntryRhythmEnum.LINEAR);
        a.setInteractionIntimacy(2);
        a.setTaskData(map("tagId", "x", "k", "v"));
        a.setTopics(new ArrayList<>(List.of(topic("tp1", 100, List.of("a", "b")))));
        DispatchEventVO vo = h.core.addEvent(a);

        DispatchEvent e = h.events.values().iterator().next();
        assertEquals(ProjectEventStatusEnum.NOT_STARTED, e.getEventStatus());
        assertEquals("new-evt", e.getEventName());
        assertEquals(2, e.getTotalDevices());
        assertEquals(map("k", "v", "executeCount", 2, "target_url", "http://t", "anchor_id", "anc", "anchor_name", "anc-name"),
                e.getTaskData());
        assertEquals(1, h.jobAdds.size());
        assertEquals(String.valueOf(e.getId()), h.jobAdds.get(0).getExecutorParam());
        assertEquals("new-evt", h.jobAdds.get(0).getJobDesc());
        assertEquals(501, e.getJobId());
        assertEquals(List.of(501), h.jobStarts);
        assertTrue(h.jobStops.isEmpty());
        long id = e.getId();
        Map<String, Object> bs = h.strategyContent(id, EventStrategyEnum.BEHAVIOR_STRATEGY);
        assertEquals("LINEAR", bs.get("entryRhythm"));
        assertEquals(2, bs.get("totalDevices"));
        Map<String, Object> cs = h.strategyContent(id, EventStrategyEnum.CONTENT_STRATEGY);
        assertEquals(2, cs.get("interactionIntimacy"));
        assertNotNull(cs.get("topics"));
        Map<String, Object> rs = h.strategyContent(id, EventStrategyEnum.RISK_STRATEGY);
        assertEquals(cn.callfans.social.api.config.server.impl.dispatch.RiskPolicy.DEFAULT_FAILURE_RATE_THRESHOLD, rs.get("actionFailureRate"));
        assertEquals(true, rs.get("deviceExclusion"));
        assertEquals(2, h.bindings.size());
        assertEquals(1, h.topics.size());
        assertEquals("{\"tp1\":2}", e.getTopicContentQuantity());
        assertEquals(1, h.changedEvents().size());
        assertEquals("100", h.changedEvents().get(0).getProjectId());
        assertEquals(id, h.changedEvents().get(0).getEventId());
        // VO
        assertEquals(String.valueOf(id), vo.getEventId());
        assertEquals(ProjectEventStatusEnum.NOT_STARTED, vo.getEventStatus());
        assertEquals(2, vo.getTotalDevices());
        assertEquals(List.of("21", "22"), vo.getDevices().stream().map(DeviceInfoVO::getDeviceId).toList());
        assertEquals("acc-21", vo.getDevices().get(0).getAccountName());
        assertNull(vo.getDevices().get(1).getAccountName());
    }

    @Test
    @DisplayName("addEvent·项目非执行中：job 创建后 stop；无 startTime 不建 job")
    void addEventJobStopAndNoStart() {
        h.project.setProjectStatus(ProjectStatusEnum.PAUSED);
        h.core.addEvent(addDto());
        assertEquals(List.of(501), h.jobStops);
        assertTrue(h.jobStarts.isEmpty());

        EventEditHarness h2 = new EventEditHarness();
        DispatchEventAddDTO a = addDto();
        a.setStartTime(null);
        h2.core.addEvent(a);
        assertTrue(h2.jobAdds.isEmpty());
        assertEquals(1, h2.events.size());
    }

    @Test
    @DisplayName("addEvent·话题池落库失败：保持「先建事件再落话题」的容错——不抛异常，事件/策略/WS 照常")
    void addEventTopicSaveFailureSwallowed() {
        h.failTopicSave = true;
        DispatchEventAddDTO a = addDto();
        a.setTopics(new ArrayList<>(List.of(topic("tp1", 100, List.of("a")))));
        DispatchEventVO vo = h.core.addEvent(a);
        assertNotNull(vo);
        assertEquals(1, h.events.size());
        assertEquals(1, h.changedEvents().size());
    }

    // ================================================================ queryEventList

    @Test
    @DisplayName("queryEventList·无事件：返回空列表")
    void queryEmpty() {
        DispatchEventQueryDTO q = new DispatchEventQueryDTO();
        q.setProjectId("100");
        assertTrue(h.core.queryEventList(q).isEmpty());
    }

    @Test
    @DisplayName("queryEventList·VO 组装：taskData → 策略表覆盖、topics.id 换成新表主键、执行/成功/失败计数排除『-离场』、设备带账号名、表单补 appId/名称、contentCount=Σ quantity")
    void queryAssemble() {
        DispatchEvent e = h.addEvent(1, ProjectEventStatusEnum.STARTED, now.plusHours(1), now.plusHours(2), 55, 3);
        e.setTaskData(map("entryRhythm", "FROM_TASK", "eventMode", "EM", "operationFrequency", "OF",
                "deviceSelection", map("extractMode", "RANDOM"), "actionFailureRate", 0.1));
        e.setTopicContentQuantity("{\"tp1\":3,\"tp2\":4}");
        e.setFailReason("some.key");
        h.addStrategy(1, EventStrategyEnum.BEHAVIOR_STRATEGY, map("entryRhythm", "LINEAR", "deviceSelection", map("extractMode", "WEIGHTED")));
        List<Map<String, Object>> topicList = new ArrayList<>();
        topicList.add(map("id", "tp1", "name", "x"));
        topicList.add(map("id", "tpUnknown"));
        h.addStrategy(1, EventStrategyEnum.CONTENT_STRATEGY, map("interactionIntimacy", 4, "topics", topicList));
        h.addStrategy(1, EventStrategyEnum.RISK_STRATEGY, map("actionFailureRate", 0.7, "blockStrategy", "B"));
        DispatchTopic t = h.addTopic(1, "tp1", 100, "a", 1);
        h.addBinding(1, 21);
        h.addBinding(1, 22);
        Account acc = new Account();
        acc.setDeviceId("21");
        acc.setAppAccount("acc-21");
        h.accounts.add(acc);
        h.addTask(1, 21, "task-a").setTaskStatus(TaskStatusEnum.SUCCESS);
        h.addTask(1, 21, "task-b").setTaskStatus(TaskStatusEnum.FAIL);
        h.addTask(1, 22, "task-c").setTaskStatus(TaskStatusEnum.TIMEOUT);
        h.addTask(1, 22, "task-c-离场").setTaskStatus(TaskStatusEnum.SUCCESS);
        DynamicForm form = new DynamicForm();
        form.setId(Long.valueOf(1));
        form.setApplicationManagementId("app-1");
        form.setProgramName("Prog One");
        h.forms.add(form);
        e.setProgramId("1");

        DispatchEventQueryDTO q = new DispatchEventQueryDTO();
        q.setProjectId("100");
        List<DispatchEventVO> list = h.core.queryEventList(q);
        assertEquals(1, list.size());
        DispatchEventVO vo = list.get(0);
        assertEquals("1", vo.getEventId());
        assertEquals(ProjectEventStatusEnum.STARTED, vo.getEventStatus());
        assertEquals(3, vo.getTotalDevices());
        assertEquals("LINEAR", vo.getEntryRhythm());           // 策略表覆盖 taskData
        assertEquals("EM", vo.getEventMode());                 // 仅 taskData 有
        assertEquals("OF", vo.getOperationFrequency());
        assertEquals("WEIGHTED", vo.getExtractMode());
        assertEquals(0.7, vo.getActionFailureRate());
        assertEquals("B", vo.getBlockStrategy());
        assertEquals(4, vo.getInteractionIntimacy());
        assertEquals(7, vo.getContentCount());
        assertEquals("some.key", vo.getFailReasonKey());
        assertEquals("some.key", vo.getFailReasonName());
        assertEquals("app-1", vo.getAppId());
        assertEquals("Prog One", vo.getProgramName());
        assertEquals(String.valueOf(t.getId()), vo.getTopics().get(0).get("id"));
        assertEquals("tpUnknown", vo.getTopics().get(1).get("id"));
        assertEquals(3, vo.getExecutedDeviceCount());   // 排除 -离场
        assertEquals(1, vo.getSuccessCount());
        assertEquals(2, vo.getFailureCount());
        assertEquals(List.of("21", "22"), vo.getDevices().stream().map(DeviceInfoVO::getDeviceId).toList());
        assertEquals("acc-21", vo.getDevices().get(0).getAccountName());
        assertNull(vo.getDevices().get(1).getAccountName());
        assertEquals(false, vo.getDevices() == null);
    }
}
