package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.api.repository.EventStrategyRepository;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.ACTIVE;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.EXCEPTION;
import static cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum.IDLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 线索转化水位池遵循风控「排除异常设备」开关：候选筛选 + 项目级读取口径（开 / 关 / 无策略 / 读取失败）。 */
class ClueConvertWaterPoolExceptionTest {

    private static final long PROJECT = 100L;

    private ClueConvertDispatchJob job;
    private IService<DispatchEvent> eventSvc;
    private IService<EventStrategy> strategySvc;

    @BeforeAll
    static void initTables() {
        MapperBuilderAssistant a = new MapperBuilderAssistant(new MybatisConfiguration(), "clue-risk");
        for (Class<?> c : new Class<?>[]{DispatchEvent.class, EventStrategy.class}) {
            if (TableInfoHelper.getTableInfo(c) == null) TableInfoHelper.initTableInfo(a, c);
        }
    }

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() throws Exception {
        job = new ClueConvertDispatchJob();
        DispatchEventRepository eventRepo = mock(DispatchEventRepository.class);
        EventStrategyRepository strategyRepo = mock(EventStrategyRepository.class);
        eventSvc = mock(IService.class);
        strategySvc = mock(IService.class);
        when(eventRepo.getService()).thenReturn(eventSvc);
        when(strategyRepo.getService()).thenReturn(strategySvc);
        set("dispatchEventRepository", eventRepo);
        set("eventStrategyRepository", strategyRepo);
    }

    private void set(String field, Object v) throws Exception {
        Field f = ClueConvertDispatchJob.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(job, v);
    }

    private static DispatchDevicePool dev(String id, ProjectAccountStatusEnum st) {
        DispatchDevicePool d = new DispatchDevicePool();
        d.setDeviceId(id);
        d.setAccountStatus(st);
        return d;
    }

    private static DispatchEvent event(long id) {
        DispatchEvent e = new DispatchEvent();
        e.setId(id);
        e.setProjectId(PROJECT);
        return e;
    }

    private static EventStrategy risk(long eventId, Map<String, Object> content) {
        EventStrategy s = new EventStrategy();
        s.setEventId(eventId);
        s.setContent(content);
        return s;
    }

    private static Map<String, Object> excludeOff() {
        return Map.of("deviceException", Map.of("excludeEnabled", false));
    }

    private static Map<String, Object> excludeOn() {
        return Map.of("deviceException", Map.of("excludeEnabled", true));
    }

    // ---------------------------------------------------------------- 候选筛选

    private List<String> pool(boolean exclude, Set<String> busy) {
        List<DispatchDevicePool> all = List.of(dev("1", ACTIVE), dev("2", EXCEPTION), dev("3", IDLE),
                dev("4", EXCEPTION), dev("5", ACTIVE), dev(" ", ACTIVE));
        return job.selectWaterLevelPool(all, busy, exclude).stream()
                .map(DispatchDevicePool::getDeviceId).collect(Collectors.toList());
    }

    @Test
    @DisplayName("排除异常设备（默认）：水位池只有 ACTIVE 且不忙；EXCEPTION、IDLE、空设备 ID 都不在")
    void excludeOnPoolHasNoException() {
        assertEquals(List.of("1", "5"), pool(true, Set.of()));
        assertEquals(List.of("5"), pool(true, Set.of("1")));
    }

    @Test
    @DisplayName("关闭排除：水位池含不忙的 EXCEPTION（忙的 EXCEPTION 仍被排除），IDLE 仍不在水位池")
    void excludeOffPoolIncludesException() {
        assertEquals(List.of("1", "2", "4", "5"), pool(false, Set.of()));
        assertEquals(List.of("1", "4", "5"), pool(false, Set.of("2")));
    }

    // ---------------------------------------------------------------- 读取口径

    @Test
    @DisplayName("事件风控关闭排除（新键 / 旧键）→ 不排除")
    void strategyOffAllowsException() {
        when(eventSvc.list(any(Wrapper.class))).thenReturn(List.of(event(1)));
        when(strategySvc.list(any(Wrapper.class))).thenReturn(List.of(risk(1, excludeOff())));
        assertFalse(job.readExcludeException(PROJECT));
        when(strategySvc.list(any(Wrapper.class))).thenReturn(List.of(risk(1, Map.of("deviceExclusion", false))));
        assertFalse(job.readExcludeException(PROJECT));
    }

    @Test
    @DisplayName("事件风控开启排除 → 排除")
    void strategyOnExcludes() {
        when(eventSvc.list(any(Wrapper.class))).thenReturn(List.of(event(1)));
        when(strategySvc.list(any(Wrapper.class))).thenReturn(List.of(risk(1, excludeOn())));
        assertTrue(job.readExcludeException(PROJECT));
    }

    @Test
    @DisplayName("无策略（无事件 / 事件没有风控策略 / 策略无该字段）→ 默认排除")
    void noStrategyDefaultsToExclude() {
        when(eventSvc.list(any(Wrapper.class))).thenReturn(List.of());
        assertTrue(job.readExcludeException(PROJECT));

        when(eventSvc.list(any(Wrapper.class))).thenReturn(List.of(event(1)));
        when(strategySvc.list(any(Wrapper.class))).thenReturn(List.of());
        assertTrue(job.readExcludeException(PROJECT));

        when(strategySvc.list(any(Wrapper.class))).thenReturn(List.of(risk(1, Map.of("actionFailureRate", 20.0))));
        assertTrue(job.readExcludeException(PROJECT));
    }

    @Test
    @DisplayName("多事件：任一事件要求排除（含无策略的事件）即排除；全部明确允许才放行")
    void multipleEventsAnyExcludeWins() {
        when(eventSvc.list(any(Wrapper.class))).thenReturn(List.of(event(1), event(2)));
        when(strategySvc.list(any(Wrapper.class))).thenReturn(List.of(risk(1, excludeOff()), risk(2, excludeOn())));
        assertTrue(job.readExcludeException(PROJECT));

        when(strategySvc.list(any(Wrapper.class))).thenReturn(List.of(risk(1, excludeOff())));  // 事件 2 无策略
        assertTrue(job.readExcludeException(PROJECT));

        when(strategySvc.list(any(Wrapper.class))).thenReturn(List.of(risk(1, excludeOff()), risk(2, excludeOff())));
        assertFalse(job.readExcludeException(PROJECT));
    }

    @Test
    @DisplayName("读取失败（查事件 / 查策略抛异常）→ 默认排除，不向外抛")
    void readFailureDefaultsToExclude() {
        when(eventSvc.list(any(Wrapper.class))).thenThrow(new RuntimeException("db down"));
        assertTrue(job.readExcludeException(PROJECT));

        when(eventSvc.list(any(Wrapper.class))).thenReturn(List.of(event(1)));
        when(strategySvc.list(any(Wrapper.class))).thenThrow(new RuntimeException("db down"));
        assertTrue(job.readExcludeException(PROJECT));
    }
}
