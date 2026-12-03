package cn.callfans.social.api.config.server.impl.dispatch.strategy.content;

import cn.callfans.social.api.config.api.dto.dispatch.FirePlan;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DispatchTopic;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import com.baomidou.mybatisplus.extension.service.IService;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** R9：霸屏次数 = min(公式 fires, 话题文本条数)；文本用完停止，不复用（旧：池耗尽后清空 Set 复用，fires 可超过文本数）。 */
@SuppressWarnings({"unchecked", "rawtypes"})
class R9ScreenDominanceCapTest {

    private static final Long EVENT_ID = 7L;
    private Map<String, Set<Object>> redis;
    private ContentScheduleService svc;

    @BeforeEach
    void setUp() throws Exception {
        redis = new HashMap<>();
        RedisTemplate<String, Object> tpl = mock(RedisTemplate.class);
        SetOperations<String, Object> setOps = mock(SetOperations.class);
        when(tpl.opsForSet()).thenReturn(setOps);
        when(setOps.members(anyString())).thenAnswer(inv -> {
            Set<Object> v = redis.get(inv.<String>getArgument(0));
            return v == null ? new HashSet<>() : new HashSet<>(v);
        });
        when(setOps.add(anyString(), any())).thenAnswer(inv -> {
            redis.computeIfAbsent(inv.getArgument(0), k -> new HashSet<>()).add(inv.getArgument(1));
            return 1L;
        });
        DispatchEventRepository evRepo = mock(DispatchEventRepository.class);
        IService<DispatchEvent> evSvc = mock(IService.class);
        DispatchEvent event = new DispatchEvent();
        event.setId(EVENT_ID);
        event.setProjectId(100L);
        event.setEventStatus(ProjectEventStatusEnum.STARTED);
        when(evRepo.getService()).thenReturn(evSvc);
        when(evSvc.getById(any(java.io.Serializable.class))).thenReturn(event);
        TopicContentPicker picker = new TopicContentPicker();
        set(picker, "redisTemplate", tpl);
        set(picker, "dispatchEventRepository", evRepo);
        svc = new ContentScheduleService(null, null, null, null, null);
        set(svc, "topicContentPicker", picker);
        DispatchDevicePoolRepository poolRepo = mock(DispatchDevicePoolRepository.class);
        when(poolRepo.getService()).thenReturn(mock(IService.class));
        set(svc, "dispatchDevicePoolRepository", poolRepo);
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

    private List<FirePlan> build(DispatchTopic t, List<String> devices, int hardCap) throws Exception {
        Method m = ContentScheduleService.class.getDeclaredMethod("buildScreenDominancePlans",
                DispatchTopic.class, List.class, Long.class, DispatchProject.class, int.class);
        m.setAccessible(true);
        DispatchProject p = new DispatchProject();
        p.setId(100L);
        return (List<FirePlan>) m.invoke(svc, t, devices, EVENT_ID, p, hardCap);
    }

    @Test
    @DisplayName("fires 大于文本条数：封顶为文本条数；文本条数为 0 的话题（无文本约束）不封顶")
    void capByTextCount() {
        assertEquals(3, ContentScheduleService.capScreenDominanceFires(10, topic("a\nb\nc"), EVENT_ID));
        assertEquals(2, ContentScheduleService.capScreenDominanceFires(2, topic("a\nb\nc"), EVENT_ID));
        DispatchTopic empty = topic(null);
        empty.setTopicName(null);
        assertEquals(10, ContentScheduleService.capScreenDominanceFires(10, empty, EVENT_ID));
    }

    @Test
    @DisplayName("文本用完即停：硬上限大于文本数时只构造文本数条计划（旧：清空已用集合复用，构造满 hardCap）")
    void stopWhenTextExhausted() throws Exception {
        List<FirePlan> plans = build(topic("a\nb\nc"), List.of("d1", "d2"), 10);
        assertEquals(3, plans.size());
        assertEquals(List.of("a", "b", "c"), plans.stream().map(FirePlan::getDispatchContent).toList());
    }

    @Test
    @DisplayName("已用行号保留（R7）：之前已用 2 条时，霸屏只发剩余 1 条")
    void respectsUsedLines() throws Exception {
        redis.put("dispatch:topic:used:7:tp", new HashSet<>(Set.of("1", "2")));
        List<FirePlan> plans = build(topic("a\nb\nc"), List.of("d1"), 3);
        assertEquals(List.of("c"), plans.stream().map(FirePlan::getDispatchContent).toList());
    }
}
