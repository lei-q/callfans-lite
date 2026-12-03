package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventAddDTO;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventDelDTO;
import cn.callfans.social.api.config.api.dto.dispatch.DispatchEventUpdateDTO;
import cn.callfans.social.api.config.api.dto.dispatch.ProjectRemoveTaskDTO;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchEventDevice;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DispatchTopic;
import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.repository.DispatchWaterLevelConfigRepository;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * P6b（第二批）：复制项目 / 项目级默认策略 / removeTask / 撤销重做 的行为测试。
 */
@SuppressWarnings({"unchecked", "rawtypes"})
class P6bBatchTest {

    private static final String UNDO_KEY = "dispatch:event:undo:stack100";
    private static final String REDO_KEY = "dispatch:event:redo:stack100";

    private EventEditHarness h;
    private LocalDateTime now;
    private final List<DispatchProject> savedProjects = new ArrayList<>();
    private final List<DispatchProject> projectPatches = new ArrayList<>();
    private final List<DispatchDevicePool> savedPools = new ArrayList<>();
    private final AtomicLong projectSeq = new AtomicLong(200);

    @BeforeEach
    void setUp() throws Exception {
        h = new EventEditHarness();
        now = LocalDateTime.now().withNano(0);
        DispatchProjectRepository projectRepo = (DispatchProjectRepository) field("dispatchProjectRepository");
        when(projectRepo.getById(any(java.io.Serializable.class))).thenAnswer(inv -> h.project);
        when(h.projectSvc.save(any(DispatchProject.class))).thenAnswer(inv -> {
            DispatchProject p = inv.getArgument(0);
            p.setId(projectSeq.getAndIncrement());
            savedProjects.add(p);
            return true;
        });
        when(h.projectSvc.updateById(any(DispatchProject.class))).thenAnswer(inv -> {
            projectPatches.add(inv.getArgument(0));
            return true;
        });
        when(h.poolSvc.saveBatch(any(Collection.class))).thenAnswer(inv -> {
            savedPools.addAll((Collection<DispatchDevicePool>) inv.getArgument(0));
            return true;
        });
    }

    private Object field(String name) throws Exception {
        Field f = DispatchCoreServiceImpl.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(h.core);
    }

    private DispatchEvent ev(long id, ProjectEventStatusEnum st, LocalDateTime start, Integer jobId) {
        return h.addEvent(id, st, start, start.plusHours(1), jobId, 2);
    }

    private static DispatchEventUpdateDTO upd(long id) {
        DispatchEventUpdateDTO d = new DispatchEventUpdateDTO();
        d.setEventId(String.valueOf(id));
        return d;
    }

    private DispatchEvent eventsNamed(String name) {
        return h.events.values().stream().filter(e -> name.equals(e.getEventName())).findFirst().orElse(null);
    }

    // ================================================================ 复制项目

    private void seedCopySource() {
        h.project.setProjectName("p");
        h.project.setProjectStatus(ProjectStatusEnum.EXECUTING);
        h.project.setExecutionStartTime(now.minusHours(1));
        h.project.setExecutedSeconds(999L);
        h.project.setStartTime(now.plusHours(10));
        h.project.setEndTime(now.plusHours(20));
        h.project.setAutoStart(true);
        h.project.setDefaultStrategy("{\"riskStrategy\":{\"actionFailureRate\":30}}");
        DispatchEvent e1 = ev(1, ProjectEventStatusEnum.STARTED, now.plusHours(2), 55);
        DispatchEvent e2 = ev(2, ProjectEventStatusEnum.FINISHED, now.plusHours(5), 56);
        h.addStrategy(1, EventStrategyEnum.BEHAVIOR_STRATEGY, Map.of("entryRhythm", "LINEAR"));
        h.addStrategy(1, EventStrategyEnum.RISK_STRATEGY, Map.of("actionFailureRate", 0.2));
        h.addStrategy(2, EventStrategyEnum.BEHAVIOR_STRATEGY, Map.of("entryRhythm", "PULSE"));
        h.addBinding(1, 11);
        h.addBinding(1, 12);
        DispatchTopic t = h.addTopic(1, "tp-1", 100, "hello", 1);
        DispatchTopicDevice td = new DispatchTopicDevice();
        td.setTopicPkId(t.getId());
        td.setTopicId("tp-1");
        td.setEventId(1L);
        td.setDeviceId("11");
        h.topicDevices.add(td);
        DispatchDevicePool p1 = new DispatchDevicePool();
        p1.setProjectId(100L);
        p1.setDeviceId("11");
        p1.setAccountStatus(ProjectAccountStatusEnum.ACTIVE);
        p1.setOperationNum(5);
        DispatchDevicePool p2 = new DispatchDevicePool();
        p2.setProjectId(100L);
        p2.setDeviceId("12");
        p2.setAccountStatus(ProjectAccountStatusEnum.DISABLED);
        p2.setOperationNum(3);
        DispatchDevicePool p3 = new DispatchDevicePool();
        p3.setProjectId(100L);
        p3.setDeviceId("13");
        p3.setAccountStatus(ProjectAccountStatusEnum.EXCEPTION);
        p3.setOperationNum(9);
        when(h.poolSvc.list(any(Wrapper.class))).thenReturn(new ArrayList<>(List.of(p1, p2, p3)));
    }

    @Test
    @DisplayName("复制项目·基础：新项目 CONFIGURING + 默认名 + 无运行时数据；设备池 DISABLED 保持其余 IDLE 次数清零；事件 NOT_STARTED 且最早事件=新项目 startTime；Job 以 stop 创建；策略/绑定/话题/话题设备一并复制")
    void copyProjectBasic() {
        seedCopySource();
        String newId = h.core.copyProject("100", null);

        assertEquals("200", newId);
        DispatchProject np = savedProjects.get(0);
        assertEquals("p-副本", np.getProjectName());
        assertEquals(ProjectStatusEnum.CONFIGURING, np.getProjectStatus());
        assertNull(np.getExecutionStartTime());
        assertNull(np.getExecutedSeconds());
        assertNull(np.getMonitorJobId());
        assertEquals(h.project.getStartTime(), np.getStartTime());
        assertEquals(Boolean.TRUE, np.getAutoStart(), "源 startTime 在未来：autoStart 复制");
        assertEquals(h.project.getDefaultStrategy(), np.getDefaultStrategy());

        assertEquals(3, savedPools.size());
        for (DispatchDevicePool p : savedPools) {
            assertEquals(200L, p.getProjectId());
            assertEquals(0, p.getOperationNum());
            assertEquals("12".equals(p.getDeviceId()) ? ProjectAccountStatusEnum.DISABLED : ProjectAccountStatusEnum.IDLE,
                    p.getAccountStatus(), "DISABLED 保持，其余（含 ACTIVE/EXCEPTION）重置 IDLE: " + p.getDeviceId());
        }

        List<DispatchEvent> copies = h.events.values().stream().filter(e -> e.getProjectId() == 200L).toList();
        assertEquals(2, copies.size());
        copies.forEach(e -> {
            assertEquals(ProjectEventStatusEnum.NOT_STARTED, e.getEventStatus());
            assertNotNull(e.getJobId());
        });
        DispatchEvent c1 = copies.stream().filter(e -> "evt-1".equals(e.getEventName())).findFirst().orElseThrow();
        DispatchEvent c2 = copies.stream().filter(e -> "evt-2".equals(e.getEventName())).findFirst().orElseThrow();
        assertEquals(h.project.getStartTime(), c1.getStartTime(), "最早事件开始时间 = 新项目 startTime");
        assertEquals(h.project.getStartTime().plusHours(3), c2.getStartTime(), "事件间隔保持");
        assertEquals(h.project.getStartTime().plusHours(1), c1.getEndTime());
        assertEquals(2, h.jobAdds.size());
        assertTrue(h.jobStarts.isEmpty(), "新事件 Job 不启动，等新项目 start()");
        assertEquals(2, h.jobStops.size(), "Job 以 stop 状态创建");

        assertEquals(2, h.strategiesOf(c1.getId(), EventStrategyEnum.BEHAVIOR_STRATEGY).size() + h.strategiesOf(c1.getId(), EventStrategyEnum.RISK_STRATEGY).size());
        assertEquals("PULSE", h.strategyContent(c2.getId(), EventStrategyEnum.BEHAVIOR_STRATEGY).get("entryRhythm"));
        List<DispatchEventDevice> nb = h.bindings.stream().filter(b -> b.getEventId().equals(c1.getId())).toList();
        assertEquals(2, nb.size());
        assertEquals(200L, nb.get(0).getProjectId());
        List<DispatchTopic> nt = h.topics.stream().filter(t -> c1.getId().equals(t.getEventId())).toList();
        assertEquals(1, nt.size());
        List<DispatchTopicDevice> ntd = h.topicDevices.stream().filter(d -> c1.getId().equals(d.getEventId())).toList();
        assertEquals(1, ntd.size());
        assertEquals(nt.get(0).getId(), ntd.get(0).getTopicPkId(), "话题设备关联指向新话题主键");
        // 源数据不动
        assertEquals(ProjectEventStatusEnum.STARTED, h.events.get(1L).getEventStatus());
        assertEquals(ProjectStatusEnum.EXECUTING, h.project.getProjectStatus());
    }

    @Test
    @DisplayName("复制项目·项目 startTime 为空不平移；源 startTime 已过去时 autoStart 置 false（防止立即自动启动一批过期事件）")
    void copyProjectNoShiftAndPastAutoStart() {
        seedCopySource();
        h.project.setStartTime(null);
        h.core.copyProject("100", null);
        DispatchEvent c1 = h.events.values().stream().filter(e -> e.getProjectId() == 200L && "evt-1".equals(e.getEventName())).findFirst().orElseThrow();
        assertEquals(h.events.get(1L).getStartTime(), c1.getStartTime());

        savedProjects.clear();
        h.project.setStartTime(now.minusHours(1));
        h.core.copyProject("100", null);
        assertEquals(Boolean.FALSE, savedProjects.get(0).getAutoStart());
    }

    @Test
    @DisplayName("复制项目·名称：默认重名加序号；显式名称重名抛业务异常；显式名称生效")
    void copyProjectNaming() {
        seedCopySource();
        when(h.projectSvc.count(any(Wrapper.class))).thenReturn(1L, 1L, 0L);
        h.core.copyProject("100", null);
        assertEquals("p-副本3", savedProjects.get(0).getProjectName());

        when(h.projectSvc.count(any(Wrapper.class))).thenReturn(1L);
        assertThrows(BusinessException.class, () -> h.core.copyProject("100", "dup"));

        when(h.projectSvc.count(any(Wrapper.class))).thenReturn(0L);
        h.core.copyProject("100", "  my-copy ");
        assertEquals("my-copy", savedProjects.get(1).getProjectName());
    }

    @Test
    @DisplayName("复制项目·失败不留半成品：新项目 / 新事件 / Job / 设备池被尽力清理并抛 BusinessException；源数据不变")
    void copyProjectFailureCleansUp() {
        seedCopySource();
        h.failTopicSave = true;
        assertThrows(BusinessException.class, () -> h.core.copyProject("100", null));
        assertTrue(h.events.values().stream().noneMatch(e -> e.getProjectId() == 200L), "新事件已清理");
        verify(h.projectSvc).removeById(200L);
        verify(h.poolSvc, org.mockito.Mockito.atLeastOnce()).remove(any(Wrapper.class));
        verify(h.jobService, org.mockito.Mockito.atLeastOnce()).remove(anyInt());
        assertEquals(2, h.events.size());
        assertEquals(ProjectEventStatusEnum.STARTED, h.events.get(1L).getEventStatus());
    }

    @Test
    @DisplayName("复制项目·源项目不存在抛业务异常，不创建任何数据")
    void copyProjectMissingSource() {
        when(h.projectSvc.getById(any(java.io.Serializable.class))).thenReturn(null);
        assertThrows(BusinessException.class, () -> h.core.copyProject("999", null));
        assertTrue(savedProjects.isEmpty());
    }

    // ================================================================ 项目级默认策略

    @Test
    @DisplayName("项目策略·未保存过：返回由现有默认值构造的三类策略（风控失败率默认 0.2）")
    void queryProjectStrategyDefault() {
        Map<String, Object> m = h.core.queryProjectStrategy("100");
        assertTrue(m.containsKey("behaviorStrategy") && m.containsKey("riskStrategy") && m.containsKey("contentStrategy"));
        Map<String, Object> risk = (Map<String, Object>) m.get("riskStrategy");
        assertEquals(RiskPolicy.DEFAULT_FAILURE_RATE_THRESHOLD, risk.get("actionFailureRate"));
        assertEquals(Boolean.TRUE, risk.get("deviceExclusion"));
    }

    @Test
    @DisplayName("项目策略·保存：非法失败率阈值（≤0 / >100 / 非数字）回落默认再落库；合法值与其它键保留；未知键丢弃；保存后可查询")
    void saveProjectStrategySanitizes() throws Exception {
        for (Object bad : new Object[]{-5, 0, 500, "abc", Double.NaN}) {
            projectPatches.clear();
            Map<String, Object> strategy = new LinkedHashMap<>();
            strategy.put("riskStrategy", new LinkedHashMap<>(Map.of("actionFailureRate", bad, "deviceExclusion", false)));
            strategy.put("junk", "x");
            h.core.saveProjectStrategy("100", strategy);
            DispatchProject patch = projectPatches.get(0);
            Map<String, Object> saved = new com.fasterxml.jackson.databind.ObjectMapper().readValue(patch.getDefaultStrategy(), Map.class);
            assertEquals(0.2, ((Number) ((Map<String, Object>) saved.get("riskStrategy")).get("actionFailureRate")).doubleValue(), 1e-9, "bad=" + bad);
            assertEquals(Boolean.FALSE, ((Map<String, Object>) saved.get("riskStrategy")).get("deviceExclusion"));
            assertFalse(saved.containsKey("junk"));
        }
        projectPatches.clear();
        h.core.saveProjectStrategy("100", Map.of("riskStrategy", Map.of("actionFailureRate", 30),
                "behaviorStrategy", Map.of("entryRhythm", "LINEAR")));
        h.project.setDefaultStrategy(projectPatches.get(0).getDefaultStrategy());
        Map<String, Object> q = h.core.queryProjectStrategy("100");
        assertEquals(30, ((Number) ((Map<String, Object>) q.get("riskStrategy")).get("actionFailureRate")).intValue());
        assertEquals("LINEAR", ((Map<String, Object>) q.get("behaviorStrategy")).get("entryRhythm"));
        assertTrue(q.containsKey("contentStrategy"));
        assertThrows(BusinessException.class, () -> {
            when(h.projectSvc.getById(any(java.io.Serializable.class))).thenReturn(null);
            h.core.saveProjectStrategy("100", Map.of());
        });
    }

    private DispatchEventAddDTO addDto(String name) {
        DispatchEventAddDTO a = new DispatchEventAddDTO();
        a.setProjectId("100");
        a.setEventName(name);
        a.setProgramId("prog-1");
        a.setStartTime(now.plusHours(1));
        a.setEndTime(now.plusHours(2));
        a.setExecuteCount(3);
        return a;
    }

    @Test
    @DisplayName("项目策略·addEvent：请求未显式给出的键用项目默认补齐；显式给出的键优先；已存在事件不受影响")
    void addEventUsesProjectDefault() {
        ev(1, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(1), 55);
        h.addStrategy(1, EventStrategyEnum.RISK_STRATEGY, Map.of("actionFailureRate", 0.2));
        h.project.setDefaultStrategy("{\"behaviorStrategy\":{\"entryRhythm\":\"LINEAR\",\"totalDevices\":99},"
                + "\"riskStrategy\":{\"actionFailureRate\":30,\"deviceExclusion\":false},"
                + "\"contentStrategy\":{\"interactionMode\":\"MODE_X\",\"topics\":[{\"a\":1}]}}");

        h.core.addEvent(addDto("new1"));
        long id1 = eventsNamed("new1").getId();
        Map<String, Object> bs = h.strategyContent(id1, EventStrategyEnum.BEHAVIOR_STRATEGY);
        assertEquals("LINEAR", bs.get("entryRhythm"));
        assertEquals(3, bs.get("totalDevices"), "totalDevices 取请求 executeCount，不继承项目默认的 99");
        Map<String, Object> rs = h.strategyContent(id1, EventStrategyEnum.RISK_STRATEGY);
        assertEquals(30, ((Number) rs.get("actionFailureRate")).intValue());
        assertEquals(Boolean.FALSE, rs.get("deviceExclusion"));
        Map<String, Object> cs = h.strategyContent(id1, EventStrategyEnum.CONTENT_STRATEGY);
        assertEquals("MODE_X", cs.get("interactionMode"));
        assertFalse(cs.containsKey("topics"), "事件个体数据（话题）不继承");

        DispatchEventAddDTO explicit = addDto("new2");
        explicit.setActionFailureRate(0.5);
        explicit.setEntryRhythm(cn.callfans.social.api.config.api.enums.EntryRhythmEnum.PULSE);
        h.core.addEvent(explicit);
        long id2 = eventsNamed("new2").getId();
        assertEquals("PULSE", h.strategyContent(id2, EventStrategyEnum.BEHAVIOR_STRATEGY).get("entryRhythm"));
        assertEquals(0.5, ((Number) h.strategyContent(id2, EventStrategyEnum.RISK_STRATEGY).get("actionFailureRate")).doubleValue());

        assertEquals(0.2, h.strategyContent(1, EventStrategyEnum.RISK_STRATEGY).get("actionFailureRate"), "已存在事件不受影响");
    }

    @Test
    @DisplayName("项目策略·addEvent：项目没保存过默认策略 → 与旧行为一致（风控 0.2 / 开关 true）")
    void addEventWithoutProjectDefault() {
        h.core.addEvent(addDto("plain"));
        long id = eventsNamed("plain").getId();
        Map<String, Object> rs = h.strategyContent(id, EventStrategyEnum.RISK_STRATEGY);
        assertEquals(0.2, rs.get("actionFailureRate"));
        assertEquals(Boolean.TRUE, rs.get("deviceExclusion"));
    }

    // ================================================================ B6 removeTask

    private ProjectRemoveTaskDTO removeDto(String... devices) {
        ProjectRemoveTaskDTO d = new ProjectRemoveTaskDTO();
        d.setProjectId("100");
        d.setDeviceIds(List.of(devices));
        return d;
    }

    @Test
    @DisplayName("B6·removeTask：只删该设备的绑定，事件及其它设备保留；STARTED 事件里该设备的执行中任务被取消（不再抛异常、不停整个事件）；事件设备数同步；写撤销快照")
    void removeTaskKeepsEvents() {
        DispatchEvent e1 = ev(1, ProjectEventStatusEnum.STARTED, now.minusMinutes(5), 55);
        DispatchEvent e2 = ev(2, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(2), 56);
        h.addStrategy(1, EventStrategyEnum.BEHAVIOR_STRATEGY, new LinkedHashMap<>(Map.of("totalDevices", 2)));
        h.addBinding(1, 11);
        h.addBinding(1, 12);
        h.addBinding(2, 11);
        h.addBinding(2, 13);
        DispatchJobTask active = h.addTask(1, 11, "t");
        active.setId(900L);
        active.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
        active.setRpaJobId("rpa-1");
        DispatchJobTask other = h.addTask(1, 12, "t2");
        other.setId(901L);
        other.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
        h.addTopic(1, "tp", 100, "c", 1);
        DispatchTopicDevice td = new DispatchTopicDevice();
        td.setEventId(1L);
        td.setDeviceId("11");
        h.topicDevices.add(td);

        h.core.removeTask(removeDto("11"));

        assertEquals(2, h.events.size(), "事件全部保留");
        assertEquals(List.of(12L), h.bindings.stream().filter(b -> b.getEventId() == 1L).map(DispatchEventDevice::getDeviceId).toList());
        assertEquals(List.of(13L), h.bindings.stream().filter(b -> b.getEventId() == 2L).map(DispatchEventDevice::getDeviceId).toList());
        assertEquals(1, e1.getTotalDevices(), "总设备数同步 -1");
        assertEquals(1, e2.getTotalDevices());
        assertTrue(h.jobStops.isEmpty() && h.jobStarts.isEmpty(), "不动事件 Job");
        assertEquals(ProjectEventStatusEnum.STARTED, e1.getEventStatus(), "不停整个事件");
        ArgumentCaptor<List<Long>> ids = ArgumentCaptor.forClass(List.class);
        verify(cancelWriter()).batchCancelByIds(ids.capture(), any());
        assertEquals(List.of(900L), ids.getValue(), "只取消该设备的任务");
        verify(shutdownHelper()).cancelRpaJobsByIdsThrottled(eqList("rpa-1"), any(), any(), any());
        assertTrue(h.topicDevices.isEmpty(), "话题设备关联里该设备的行被清");
        assertEquals(1, h.redisLists.get(UNDO_KEY).size(), "移出任务写撤销快照");
        assertEquals(1, h.strategyContent(1, EventStrategyEnum.BEHAVIOR_STRATEGY).get("totalDevices"));
    }

    @Test
    @DisplayName("B6·removeTask：事件因此没有任何设备 → 事件保留（设备数 0）、Job 不删、策略不清")
    void removeTaskLastDeviceKeepsEvent() {
        DispatchEvent e = ev(1, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(2), 55);
        h.addStrategy(1, EventStrategyEnum.RISK_STRATEGY, Map.of("actionFailureRate", 0.2));
        e.setTotalDevices(1);
        h.addBinding(1, 11);
        h.core.removeTask(removeDto("11"));
        assertTrue(h.events.containsKey(1L));
        assertEquals(0, e.getTotalDevices());
        assertTrue(h.bindings.isEmpty());
        assertEquals(1, h.strategiesOf(1, EventStrategyEnum.RISK_STRATEGY).size());
        verify(h.jobService, never()).remove(anyInt());
    }

    private DispatchJobTaskWriter cancelWriter() {
        try {
            return (DispatchJobTaskWriter) field("jobTaskWriter");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private EventTaskShutdownHelper shutdownHelper() {
        try {
            return (EventTaskShutdownHelper) field("eventTaskShutdownHelper");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> eqList(String... v) {
        return org.mockito.ArgumentMatchers.eq(List.of(v));
    }

    // ================================================================ B7 撤销 / 重做

    private DispatchEvent seedEditable() {
        h.project.setProjectStatus(ProjectStatusEnum.EXECUTING);
        DispatchEvent e = ev(1, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(1), 55);
        h.addStrategy(1, EventStrategyEnum.BEHAVIOR_STRATEGY, new LinkedHashMap<>(Map.of("entryRhythm", "LINEAR")));
        h.addBinding(1, 11);
        DispatchTopic t = h.addTopic(1, "tp-1", 100, "hello", 1);
        DispatchTopicDevice td = new DispatchTopicDevice();
        td.setTopicPkId(t.getId());
        td.setTopicId("tp-1");
        td.setEventId(1L);
        td.setDeviceId("11");
        h.topicDevices.add(td);
        return e;
    }

    @Test
    @DisplayName("B7·撤销编辑：就地恢复（不新建事件、无重复）；策略/绑定/话题表整体回滚；撤销前状态压入 redo 栈")
    void revokeEditRestoresInPlace() {
        DispatchEvent e = seedEditable();
        DispatchEventUpdateDTO d = upd(1);
        d.setEventName("edited");
        d.setEntryRhythm(cn.callfans.social.api.config.api.enums.EntryRhythmEnum.PULSE);
        h.core.updateEvent(d);
        assertEquals("edited", e.getEventName());
        assertEquals("PULSE", h.strategyContent(1, EventStrategyEnum.BEHAVIOR_STRATEGY).get("entryRhythm"));
        // 模拟编辑后话题 / 绑定被改
        h.topics.clear();
        h.topicDevices.clear();
        h.bindings.clear();
        h.addBinding(1, 99);

        h.core.revokeEvent("100");

        assertEquals(1, h.events.size(), "不产生重复事件");
        assertEquals("evt-1", e.getEventName());
        assertEquals("LINEAR", h.strategyContent(1, EventStrategyEnum.BEHAVIOR_STRATEGY).get("entryRhythm"));
        assertEquals(1, h.strategiesOf(1, EventStrategyEnum.BEHAVIOR_STRATEGY).size());
        assertEquals(List.of(11L), h.bindings.stream().map(DispatchEventDevice::getDeviceId).toList());
        assertEquals(1, h.topics.size(), "话题恢复");
        assertEquals("tp-1", h.topics.get(0).getTopicId());
        assertEquals(1, h.topicDevices.size());
        assertEquals(h.topics.get(0).getId(), h.topicDevices.get(0).getTopicPkId(), "话题设备关联指向恢复后的话题主键");
        assertTrue(h.redisLists.get(UNDO_KEY) == null || h.redisLists.get(UNDO_KEY).isEmpty(), "undo 栈已弹出");
        assertEquals(1, h.redisLists.get(REDO_KEY).size(), "撤销前状态压入 redo 栈");
    }

    @Test
    @DisplayName("B7·重做：恢复到撤销前（编辑后）状态，反向快照回到 undo 栈；新的编辑清空 redo 栈")
    void redoAndNewEditClearsRedo() {
        DispatchEvent e = seedEditable();
        DispatchEventUpdateDTO d = upd(1);
        d.setEventName("edited");
        h.core.updateEvent(d);
        h.core.revokeEvent("100");
        assertEquals("evt-1", e.getEventName());

        h.core.redoEvent("100");
        assertEquals("edited", e.getEventName());
        assertEquals(1, h.events.size());
        assertEquals(1, h.redisLists.get(UNDO_KEY).size(), "重做后可再次撤销");
        assertTrue(h.redisLists.get(REDO_KEY) == null || h.redisLists.get(REDO_KEY).isEmpty());

        // 再撤销一次，redo 有内容；随后新编辑应清空 redo
        h.core.revokeEvent("100");
        assertEquals(1, h.redisLists.get(REDO_KEY).size());
        DispatchEventUpdateDTO d2 = upd(1);
        d2.setEventName("another");
        h.core.updateEvent(d2);
        assertNull(h.redisLists.get(REDO_KEY), "新的编辑清空 redo 栈");
        // 栈空时撤销/重做是 no-op
        h.core.redoEvent("100");
        assertEquals("another", e.getEventName());
    }

    @Test
    @DisplayName("B7·撤销删除：事件已不存在 → 重建（含策略/绑定/话题表），项目 EXECUTING 时 Job 按 startTime 创建并启动；重做 = 再次删除新事件")
    void revokeDeleteRecreatesWithJobAndRedoDeletes() {
        seedEditable();
        DispatchEventDelDTO del = new DispatchEventDelDTO();
        del.setEventId("1");
        h.core.deleteEvent(del);
        assertTrue(h.events.isEmpty());

        h.core.revokeEvent("100");

        assertEquals(1, h.events.size());
        DispatchEvent re = h.events.values().iterator().next();
        assertTrue(re.getId() != 1L);
        assertEquals("evt-1", re.getEventName());
        assertNotNull(re.getJobId());
        assertEquals(1, h.jobAdds.size());
        assertTrue(h.jobStarts.contains(re.getJobId()), "项目 EXECUTING：Job 创建并启动");
        assertEquals("LINEAR", h.strategyContent(re.getId(), EventStrategyEnum.BEHAVIOR_STRATEGY).get("entryRhythm"));
        assertEquals(1, h.topics.stream().filter(t -> re.getId().equals(t.getEventId())).count());
        assertEquals(1, h.redisLists.get(REDO_KEY).size());
        assertTrue(((String) h.redisLists.get(REDO_KEY).get(0)).contains("deleteEventIds"));

        h.core.redoEvent("100");
        assertTrue(h.events.isEmpty(), "重做 = 再次删除撤销时重建的事件");
        assertEquals(1, h.redisLists.get(UNDO_KEY).size(), "反向快照回 undo 栈，可再撤销");
        h.core.revokeEvent("100");
        assertEquals(1, h.events.size());
    }

    @Test
    @DisplayName("B7·撤销一键清空：每个 NOT_STARTED 事件重建 Job；项目 CONFIGURING 时 Job 为 stop 状态（start 时启动）")
    void revokeClearRebuildsJobs() {
        h.project.setProjectStatus(ProjectStatusEnum.CONFIGURING);
        ev(1, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(1), 55);
        ev(2, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(2), 56);
        h.addStrategy(1, EventStrategyEnum.BEHAVIOR_STRATEGY, new LinkedHashMap<>(Map.of("entryRhythm", "LINEAR")));
        h.addBinding(2, 12);
        h.core.clearEvent("100");
        assertTrue(h.events.isEmpty());
        h.jobAdds.clear();
        h.jobStops.clear();
        h.jobStarts.clear();

        h.core.revokeEvent("100");

        assertEquals(2, h.events.size());
        assertEquals(2, h.jobAdds.size(), "批量撤销也重建 Job");
        assertTrue(h.jobStarts.isEmpty());
        assertEquals(2, h.jobStops.size(), "CONFIGURING：stop 状态，由 start 时启动");
        h.events.values().forEach(e -> assertNotNull(e.getJobId()));
        DispatchEvent second = eventsNamed("evt-2");
        assertEquals(List.of(12L), h.bindings.stream().filter(b -> b.getEventId().equals(second.getId())).map(DispatchEventDevice::getDeviceId).toList());
    }

    @Test
    @DisplayName("B7·旧格式快照仍可读：batch=true（无话题数据）按事件重建；旧 batch=false 缺话题键 → 就地恢复且话题表保持不动")
    void legacySnapshotsStillReadable() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper om = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();
        DispatchEvent gone = new DispatchEvent();
        gone.setId(77L);
        gone.setProjectId(100L);
        gone.setEventName("legacy-batch");
        gone.setEventStatus(ProjectEventStatusEnum.NOT_STARTED);
        gone.setStartTime(now.plusHours(3));
        gone.setEndTime(now.plusHours(4));
        EventStrategy st = new EventStrategy();
        st.setEventId(77L);
        st.setStrategyType(EventStrategyEnum.RISK_STRATEGY);
        st.setContent(new LinkedHashMap<>(Map.of("actionFailureRate", 0.2)));
        Map<String, Object> w = new LinkedHashMap<>();
        w.put("batch", true);
        w.put("eventsData", om.writeValueAsString(List.of(gone)));
        w.put("strategiesMapData", om.writeValueAsString(Map.of(77L, List.of(st))));
        h.redisLists.computeIfAbsent(UNDO_KEY, k -> new ArrayList<>()).add(om.writeValueAsString(w));

        h.core.revokeEvent("100");
        DispatchEvent re = eventsNamed("legacy-batch");
        assertNotNull(re);
        assertEquals(1, h.strategiesOf(re.getId(), EventStrategyEnum.RISK_STRATEGY).size());
        assertNotNull(re.getJobId());

        // 旧 batch=false：事件仍在，快照没有话题键
        DispatchEvent e = seedEditable();
        e.setEventName("now");
        DispatchEvent oldCopy = new DispatchEvent();
        oldCopy.setId(1L);
        oldCopy.setProjectId(100L);
        oldCopy.setEventName("old-name");
        oldCopy.setEventStatus(ProjectEventStatusEnum.NOT_STARTED);
        oldCopy.setStartTime(e.getStartTime());
        oldCopy.setEndTime(e.getEndTime());
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("eventId", 1L);
        entry.put("eventData", om.writeValueAsString(oldCopy));
        Map<String, Object> w2 = new LinkedHashMap<>();
        w2.put("batch", false);
        w2.put("eventsMap", Map.of("1", entry));
        h.redisLists.get(UNDO_KEY).add(om.writeValueAsString(w2));
        int topicsBefore = h.topics.size();

        h.core.revokeEvent("100");
        assertEquals("old-name", e.getEventName());
        assertEquals(topicsBefore, h.topics.size(), "旧格式无话题键：话题表不动");
        assertEquals(1, h.strategiesOf(1, EventStrategyEnum.BEHAVIOR_STRATEGY).size(), "旧格式无策略键：策略不动");
    }

    @Test
    @DisplayName("B7·撤销失败不丢快照；重做失败不破坏 undo 栈且 redo 项放回")
    void failuresKeepStacks() {
        seedEditable();
        DispatchEventDelDTO del = new DispatchEventDelDTO();
        del.setEventId("1");
        h.core.deleteEvent(del);
        assertEquals(1, h.redisLists.get(UNDO_KEY).size());

        when(h.eventSvc.save(any(DispatchEvent.class))).thenThrow(new IllegalStateException("boom"));
        assertThrows(BusinessException.class, () -> h.core.revokeEvent("100"));
        assertEquals(1, h.redisLists.get(UNDO_KEY).size(), "撤销失败：快照放回栈顶");
        assertNull(h.redisLists.get(REDO_KEY));

        // 重做失败：先正常撤销一次得到 redo 项，再让重做失败
        when(h.eventSvc.save(any(DispatchEvent.class))).thenAnswer(inv -> {
            DispatchEvent e = inv.getArgument(0);
            if (e.getId() == null) e.setId(h.idSeq.incrementAndGet());
            h.events.put(e.getId(), e);
            return true;
        });
        h.core.revokeEvent("100");
        assertEquals(1, h.redisLists.get(REDO_KEY).size());
        int undoSize = h.redisLists.get(UNDO_KEY) == null ? 0 : h.redisLists.get(UNDO_KEY).size();
        when(h.eventSvc.getById(any(java.io.Serializable.class))).thenThrow(new IllegalStateException("db down"));
        assertThrows(BusinessException.class, () -> h.core.redoEvent("100"));
        assertEquals(1, h.redisLists.get(REDO_KEY).size(), "重做失败：redo 项放回");
        assertEquals(undoSize, h.redisLists.get(UNDO_KEY) == null ? 0 : h.redisLists.get(UNDO_KEY).size(), "undo 栈未被破坏");
    }

    // ================================================================ autoStart 字段

    @Test
    @DisplayName("autoStart·add 持久化（缺省 false）；detail 回显；历史项目（null）回显 false")
    void autoStartAddAndDetail() {
        cn.callfans.social.api.config.api.dto.dispatch.ProjectAddDTO dto = new cn.callfans.social.api.config.api.dto.dispatch.ProjectAddDTO();
        dto.setProjectName("auto");
        dto.setAppId("app-1"); // R：appId 后端必填（旧：不传也能新增）
        dto.setAutoStart(true);
        h.core.add(dto);
        assertEquals(Boolean.TRUE, savedProjects.get(0).getAutoStart());

        cn.callfans.social.api.config.api.dto.dispatch.ProjectAddDTO plain = new cn.callfans.social.api.config.api.dto.dispatch.ProjectAddDTO();
        plain.setProjectName("plain");
        plain.setAppId("app-1");
        h.core.add(plain);
        assertEquals(Boolean.FALSE, savedProjects.get(1).getAutoStart(), "未传 → false");

        h.project.setAutoStart(true);
        assertEquals(Boolean.TRUE, h.core.detail("100").getAutoStart());
        h.project.setAutoStart(null);
        assertEquals(Boolean.FALSE, h.core.detail("100").getAutoStart(), "历史项目 null → false");
    }

    @Test
    @DisplayName("autoStart·edit：不传（null）不覆盖库中现值；显式传值才更新")
    void autoStartEditNullKeepsValue() {
        cn.callfans.social.api.config.api.dto.dispatch.ProjectEditDTO dto = new cn.callfans.social.api.config.api.dto.dispatch.ProjectEditDTO();
        dto.setProjectId("100");
        h.core.edit(dto);
        assertNull(projectPatches.get(0).getAutoStart(), "null 交给 MyBatis-Plus NOT_NULL 策略跳过，不覆盖");
        dto.setAutoStart(true);
        h.core.edit(dto);
        assertEquals(Boolean.TRUE, projectPatches.get(1).getAutoStart());
    }

    // ================================================================ R26 编辑项目移除设备

    @Test
    @DisplayName("R26·edit 移除设备：旧=只删设备池和任务，事件绑定/话题设备关联残留 → 新=同时摘除各事件绑定+话题设备关联、事件 totalDevices(含行为策略)-1、未结束任务单设备取消；不写撤销快照")
    void editRemoveDevicesDetachesEventBindings() {
        DispatchEvent e1 = ev(1, ProjectEventStatusEnum.STARTED, now.minusMinutes(5), 55);
        e1.setTotalDevices(2);
        DispatchEvent e2 = ev(2, ProjectEventStatusEnum.NOT_STARTED, now.plusHours(2), 56);
        e2.setTotalDevices(2);
        h.addStrategy(1, EventStrategyEnum.BEHAVIOR_STRATEGY, new LinkedHashMap<>(Map.of("totalDevices", 2)));
        h.addBinding(1, 11);
        h.addBinding(1, 12);
        h.addBinding(2, 11);
        h.addBinding(2, 13);
        DispatchJobTask queued = h.addTask(1, 11, "t");
        queued.setId(900L);
        queued.setTaskStatus(TaskStatusEnum.BE_EXECUTED);
        queued.setRpaJobId("rpa-1");
        DispatchTopicDevice td = new DispatchTopicDevice();
        td.setEventId(1L);
        td.setDeviceId("11");
        h.topicDevices.add(td);
        when(h.projectSvc.getById(any(java.io.Serializable.class))).thenReturn(h.project);

        cn.callfans.social.api.config.api.dto.dispatch.ProjectEditDTO dto = new cn.callfans.social.api.config.api.dto.dispatch.ProjectEditDTO();
        dto.setProjectId("100");
        dto.setRemoveDeviceIds(List.of("11"));
        h.core.edit(dto);

        assertEquals(List.of(12L), h.bindings.stream().filter(b -> b.getEventId() == 1L).map(DispatchEventDevice::getDeviceId).toList());
        assertEquals(List.of(13L), h.bindings.stream().filter(b -> b.getEventId() == 2L).map(DispatchEventDevice::getDeviceId).toList());
        assertEquals(1, e1.getTotalDevices());
        assertEquals(1, e2.getTotalDevices());
        assertEquals(1, h.strategyContent(1, EventStrategyEnum.BEHAVIOR_STRATEGY).get("totalDevices"));
        assertTrue(h.topicDevices.isEmpty());
        ArgumentCaptor<List<Long>> ids = ArgumentCaptor.forClass(List.class);
        verify(cancelWriter()).batchCancelByIds(ids.capture(), any());
        assertEquals(List.of(900L), ids.getValue());
        assertEquals(ProjectEventStatusEnum.STARTED, e1.getEventStatus(), "不停整个事件");
        assertTrue(h.redisLists.get(UNDO_KEY) == null || h.redisLists.get(UNDO_KEY).isEmpty(), "不写撤销快照");
    }

    // ================================================================ 项目基本字段/时间校验

    private cn.callfans.social.api.config.api.dto.dispatch.ProjectAddDTO addProjectDto(String name, String appId,
                                                                                    LocalDateTime start, LocalDateTime end) {
        cn.callfans.social.api.config.api.dto.dispatch.ProjectAddDTO d = new cn.callfans.social.api.config.api.dto.dispatch.ProjectAddDTO();
        d.setProjectName(name);
        d.setAppId(appId);
        d.setStartTime(start);
        d.setEndTime(end);
        return d;
    }

    @Test
    @DisplayName("项目校验·add：名称空/超 30/appId 空/endTime 过去/start>=end 抛 BusinessException（旧：均不校验）；合法通过")
    void addProjectValidation() {
        assertThrows(BusinessException.class, () -> h.core.add(addProjectDto(" ", "a", null, null)));
        assertThrows(BusinessException.class, () -> h.core.add(addProjectDto("x".repeat(31), "a", null, null)));
        assertThrows(BusinessException.class, () -> h.core.add(addProjectDto("ok", "", null, null)));
        assertThrows(BusinessException.class, () -> h.core.add(addProjectDto("ok", "a", null, now.minusMinutes(1))));
        assertThrows(BusinessException.class, () -> h.core.add(addProjectDto("ok", "a", now.plusHours(2), now.plusHours(1))));
        assertTrue(savedProjects.isEmpty());
        h.core.add(addProjectDto("x".repeat(30), "a", now.plusMinutes(1), now.plusHours(1)));
        assertEquals(1, savedProjects.size());
    }

    @Test
    @DisplayName("项目校验·edit：执行中项目把 endTime 改到过去被拒；endTime 未变化（已过期项目仅改设备池）放行；名称传空被拒；不传名称不校验")
    void editProjectValidation() {
        h.project.setProjectStatus(ProjectStatusEnum.EXECUTING);
        h.project.setStartTime(now.minusDays(2));
        h.project.setEndTime(now.minusHours(1));
        when(h.projectSvc.getById(any(java.io.Serializable.class))).thenReturn(h.project);
        cn.callfans.social.api.config.api.dto.dispatch.ProjectEditDTO dto = new cn.callfans.social.api.config.api.dto.dispatch.ProjectEditDTO();
        dto.setProjectId("100");
        dto.setEndTime(now.minusMinutes(5));
        assertThrows(BusinessException.class, () -> h.core.edit(dto));
        dto.setEndTime(h.project.getEndTime());
        dto.setStartTime(h.project.getStartTime());
        h.core.edit(dto);   // 时间未变：放行
        dto.setProjectName("");
        assertThrows(BusinessException.class, () -> h.core.edit(dto));
        dto.setProjectName(null);
        dto.setEndTime(now.plusHours(3));
        dto.setStartTime(now.plusHours(4));
        assertThrows(BusinessException.class, () -> h.core.edit(dto), "start>=end");
    }

    @Test
    @DisplayName("continueProject 状态守卫：旧=任何状态都置 EXECUTING 并重新调度 → 新=只允许 PAUSED，其它状态抛 BusinessException 且不改状态")
    void continueProjectOnlyFromPaused() {
        for (ProjectStatusEnum st : new ProjectStatusEnum[]{ProjectStatusEnum.EXECUTING,
                ProjectStatusEnum.CONFIGURING, ProjectStatusEnum.FINISHED}) {
            h.project.setProjectStatus(st);
            assertThrows(BusinessException.class, () -> h.core.continueProject("100"));
            assertEquals(st, h.project.getProjectStatus());
        }
        h.project.setProjectStatus(ProjectStatusEnum.PAUSED);
        h.project.setEndTime(now.plusHours(1));
        when(h.redis.opsForValue()).thenReturn(org.mockito.Mockito.mock(org.springframework.data.redis.core.ValueOperations.class));
        h.core.continueProject("100");
        assertEquals(ProjectStatusEnum.EXECUTING, h.project.getProjectStatus());
    }

    // ================================================================ R27 删除项目残留清理

    @Test
    @DisplayName("R27·delete 项目：旧=不清评论派单记录/话题表/SystemTask+Log/RC 保留/话题已用集合 → 新=补清理；某一项失败只记日志不中断后续")
    void deleteCleansResidue() throws Exception {
        h.project.setProjectStatus(ProjectStatusEnum.FINISHED);
        ev(1, ProjectEventStatusEnum.FINISHED, now.minusHours(2), 55);
        h.addTopic(1, "tp", 100, "c", 1);
        DispatchTopicDevice td = new DispatchTopicDevice();
        td.setEventId(1L);
        td.setDeviceId("11");
        h.topicDevices.add(td);
        DispatchJobTask t = h.addTask(1, 11, "t");
        t.setId(900L);
        t.setRpaJobId("rpa-9");
        when(h.taskSvc.list(any(Wrapper.class))).thenReturn(List.of(t));
        cn.callfans.social.api.config.api.repository.DispatchWaterLevelLogRepository logRepo =
                (cn.callfans.social.api.config.api.repository.DispatchWaterLevelLogRepository) field("dispatchWaterLevelLogRepository");
        when(logRepo.getService()).thenReturn(org.mockito.Mockito.mock(com.baomidou.mybatisplus.extension.service.IService.class));

        cn.callfans.social.api.config.api.repository.DispatchCommentRecordRepository commentRepo =
                (cn.callfans.social.api.config.api.repository.DispatchCommentRecordRepository) field("dispatchCommentRecordRepository");
        com.baomidou.mybatisplus.extension.service.IService commentSvc = org.mockito.Mockito.mock(com.baomidou.mybatisplus.extension.service.IService.class);
        when(commentRepo.getService()).thenReturn(commentSvc);
        cn.callfans.social.api.config.api.repository.SystemTaskRepository sysRepo =
                (cn.callfans.social.api.config.api.repository.SystemTaskRepository) field("systemTaskRepository");
        com.baomidou.mybatisplus.extension.service.IService sysSvc = org.mockito.Mockito.mock(com.baomidou.mybatisplus.extension.service.IService.class);
        when(sysRepo.getService()).thenReturn(sysSvc);
        cn.callfans.social.api.config.api.entities.SystemTask st = new cn.callfans.social.api.config.api.entities.SystemTask();
        st.setId("sys-1");
        when(sysSvc.list(any(Wrapper.class))).thenReturn(List.of(st));
        cn.callfans.social.api.config.api.service.ISystemTaskLogService logSvc =
                (cn.callfans.social.api.config.api.service.ISystemTaskLogService) field("systemTaskLogService");
        RcReservedDeviceRegistry rc = (RcReservedDeviceRegistry) field("rcReservedDeviceRegistry");
        // 评论记录清理失败：不影响后续各项
        when(commentSvc.remove(any(Wrapper.class))).thenThrow(new IllegalStateException("boom"));

        h.core.delete("100");

        assertTrue(h.topics.isEmpty(), "话题表已清");
        assertTrue(h.topicDevices.isEmpty(), "话题设备关联已清");
        verify(commentSvc).remove(any(Wrapper.class));
        verify(logSvc).remove(any(Wrapper.class));
        verify(sysSvc).remove(any(Wrapper.class));
        verify(rc).releaseAll(100L);
        verify(h.redis).delete("dispatch:event:screen-dominance:1");
    }
}
