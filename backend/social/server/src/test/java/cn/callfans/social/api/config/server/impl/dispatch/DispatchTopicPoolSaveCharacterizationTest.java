package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.entities.DispatchTopic;
import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.AccountTagOrgRepository;
import cn.callfans.social.api.config.api.repository.DispatchTopicDeviceRepository;
import cn.callfans.social.api.config.api.repository.DispatchTopicRepository;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * DispatchCoreServiceImpl.saveTopicPoolsToNewTables 特征测试（第 3 阶段改动前基线）：
 * 前端 topics[] -> social_dispatch_topic / social_dispatch_topic_device 的字段映射与规整规则。
 */
class DispatchTopicPoolSaveCharacterizationTest {

    private DispatchCoreServiceImpl core;
    private IService<DispatchTopic> topicSvc;
    private IService<DispatchTopicDevice> deviceSvc;
    private final List<DispatchTopic> savedTopics = new ArrayList<>();

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() throws Exception {
        core = new DispatchCoreServiceImpl();
        DispatchTopicRepository topicRepo = mock(DispatchTopicRepository.class);
        DispatchTopicDeviceRepository deviceRepo = mock(DispatchTopicDeviceRepository.class);
        topicSvc = mock(IService.class);
        deviceSvc = mock(IService.class);
        lenient().when(topicRepo.getService()).thenReturn(topicSvc);
        lenient().when(deviceRepo.getService()).thenReturn(deviceSvc);
        lenient().when(topicSvc.getOne(any(Wrapper.class))).thenReturn(null);
        lenient().when(topicSvc.save(any())).thenAnswer(inv -> {
            DispatchTopic t = inv.getArgument(0);
            t.setId(500L + savedTopics.size());
            savedTopics.add(t);
            return true;
        });
        set("dispatchTopicRepository", topicRepo);
        set("dispatchTopicDeviceRepository", deviceRepo);
        set("accountTagOrgRepository", mock(AccountTagOrgRepository.class));
        set("accountRepository", mock(AccountRepository.class));
    }

    private void set(String name, Object value) throws Exception {
        Field f = DispatchCoreServiceImpl.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(core, value);
    }

    private void save(Long eventId, List<Map<String, Object>> topics) throws Exception {
        Method m = DispatchCoreServiceImpl.class.getDeclaredMethod("saveTopicPoolsToNewTables", Long.class, List.class);
        m.setAccessible(true);
        m.invoke(core, eventId, topics);
    }

    private static Map<String, Object> topic(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @SuppressWarnings("unchecked")
    private List<DispatchTopicDevice> savedDevices() {
        ArgumentCaptor<List<DispatchTopicDevice>> c = ArgumentCaptor.forClass(List.class);
        verify(deviceSvc).saveBatch(c.capture());
        return c.getValue();
    }

    @Test
    @DisplayName("空 / null 话题列表：什么都不写")
    void emptyIsNoop() throws Exception {
        save(7L, null);
        save(7L, List.of());
        verify(topicSvc, never()).save(any());
        verify(deviceSvc, never()).saveBatch(anyList());
    }

    @Test
    @DisplayName("字段映射：id->topicId、name、percentage->weight、topicRatio 缺失回退 weight、contentPool 用 \\n 连接、字符串数字转 Integer")
    void fieldMapping() throws Exception {
        save(7L, List.of(topic(
                "id", "tp-1", "name", "话题一", "percentage", 40, "expansionMode", "CONTINUOUS_RANDOM",
                "expansionCount", "3", "presetTopicPoolContent", "preset", "presetTopicPoolMode", "m",
                "contentPool", List.of("a", "b", "c"), "interactionIntimacy", 2)));
        assertEquals(1, savedTopics.size());
        DispatchTopic t = savedTopics.get(0);
        assertEquals(7L, t.getEventId());
        assertEquals("tp-1", t.getTopicId());
        assertEquals("话题一", t.getTopicName());
        assertEquals(40, t.getWeight());
        assertEquals(40, t.getTopicRatio());          // topicRatio 缺失 -> 回退 weight
        assertEquals("CONTINUOUS_RANDOM", t.getExpansionMode());
        assertEquals(3, t.getExpansionCount());       // "3" -> 3
        assertEquals("a\nb\nc", t.getContent());      // contentPool 优先于 preset
        assertEquals("preset", t.getPresetTopicPoolContent());
        assertEquals("m", t.getPresetTopicPoolMode());
        assertEquals(2, t.getInteractionIntimacy());
        verify(deviceSvc, never()).saveBatch(anyList());
    }

    @Test
    @DisplayName("显式 topicRatio 优先于 percentage；无 contentPool 时 content 回退 presetTopicPoolContent；无法解析的数字为 null")
    void ratioAndContentFallbacks() throws Exception {
        save(7L, List.of(topic("id", "tp", "percentage", 10, "topicRatio", 60,
                "presetTopicPoolContent", "p1\np2", "expansionCount", "abc")));
        DispatchTopic t = savedTopics.get(0);
        assertEquals(10, t.getWeight());
        assertEquals(60, t.getTopicRatio());
        assertEquals("p1\np2", t.getContent());
        assertNull(t.getExpansionCount());
    }

    @Test
    @DisplayName("deviceType 列表：过滤空白后用逗号连接写入话题；全空则不设置")
    void deviceTypePersisted() throws Exception {
        save(7L, List.of(topic("id", "a", "deviceType", List.of("11", " ", 22L)),
                topic("id", "b", "deviceType", List.of(" "))));
        assertEquals("11,22", savedTopics.get(0).getDeviceType());
        assertNull(savedTopics.get(1).getDeviceType());
    }

    @Test
    @DisplayName("devices[] -> 设备关联行：带话题主键/业务 id/事件 id/ip/账号名/tagId(Number)")
    void devicesPersisted() throws Exception {
        Map<String, Object> d1 = new HashMap<>();
        d1.put("deviceId", 11);
        d1.put("deviceIp", "10.0.0.11");
        d1.put("accountName", "acc");
        d1.put("tagId", 9);
        Map<String, Object> d2 = new HashMap<>();
        d2.put("deviceId", "12");
        d2.put("tagId", "notnumber");
        save(7L, List.of(topic("id", "tp", "devices", List.of(d1, d2))));
        List<DispatchTopicDevice> rows = savedDevices();
        assertEquals(2, rows.size());
        DispatchTopicDevice r = rows.get(0);
        assertEquals(500L, r.getTopicPkId());
        assertEquals("tp", r.getTopicId());
        assertEquals(7L, r.getEventId());
        assertEquals("11", r.getDeviceId());
        assertEquals("10.0.0.11", r.getDeviceIp());
        assertEquals("acc", r.getAccountName());
        assertEquals(9L, r.getTagId());
        assertEquals("12", rows.get(1).getDeviceId());
        assertNull(rows.get(1).getTagId());
    }

    @Test
    @DisplayName("没有业务 id 的话题：生成 topic-xxxxxxxxxxxxxxxx 业务 id 并入库，但它的设备关联被丢弃")
    void missingBizIdGeneratedDevicesDropped() throws Exception {
        save(7L, List.of(topic("name", "无ID", "devices", List.of(Map.of("deviceId", "1")))));
        assertEquals(1, savedTopics.size());
        String id = savedTopics.get(0).getTopicId();
        assertNotNull(id);
        assertTrue(id.matches("topic-[0-9a-f]{16}"), id);
        verify(deviceSvc, never()).saveBatch(anyList());
    }

    @Test
    @DisplayName("库中已有同 eventId+topicId：复用其主键、不再 save，设备挂到已有主键上")
    void reuseExistingTopic() throws Exception {
        DispatchTopic existing = new DispatchTopic();
        existing.setId(99L);
        existing.setTopicId("tp");
        lenient().when(topicSvc.getOne(any(Wrapper.class))).thenReturn(existing);
        save(7L, List.of(topic("id", "tp", "devices", List.of(Map.of("deviceId", "1")))));
        verify(topicSvc, never()).save(any());
        assertEquals(99L, savedDevices().get(0).getTopicPkId());
    }

    @Test
    @DisplayName("同一业务 id 出现两次：话题只落一行（后者生效），两份设备都挂到这一行")
    void duplicateBizIdMergesDevices() throws Exception {
        save(7L, List.of(
                topic("id", "tp", "name", "first", "devices", List.of(Map.of("deviceId", "1"))),
                topic("id", "tp", "name", "second", "devices", List.of(Map.of("deviceId", "2")))));
        assertEquals(1, savedTopics.size());
        assertEquals("second", savedTopics.get(0).getTopicName());
        List<DispatchTopicDevice> rows = savedDevices();
        assertEquals(2, rows.size());
        assertEquals(500L, rows.get(0).getTopicPkId());
        assertEquals(500L, rows.get(1).getTopicPkId());
    }

    @Test
    @DisplayName("deviceType 标签解析不出设备（标签 id 非数字）：不产生设备行")
    void deviceTypeUnresolvable() throws Exception {
        save(7L, List.of(topic("id", "tp", "deviceType", List.of("abc"))));
        verify(deviceSvc, never()).saveBatch(anyList());
    }

    @Test
    @DisplayName("写库异常被吞掉：不向上抛（避免 addEvent 500）")
    void exceptionSwallowed() throws Exception {
        org.mockito.Mockito.doThrow(new RuntimeException("db down")).when(topicSvc).save(any());
        save(7L, List.of(topic("id", "tp")));
        verify(deviceSvc, never()).saveBatch(anyList());
    }
}
