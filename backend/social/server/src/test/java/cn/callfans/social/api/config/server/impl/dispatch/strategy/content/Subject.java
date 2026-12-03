package cn.callfans.social.api.config.server.impl.dispatch.strategy.content;

import cn.callfans.social.api.config.api.dto.dispatch.ContentScheduleConfig;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchTopic;
import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import org.springframework.data.redis.core.RedisTemplate;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

/**
 * 特征测试适配层。第 3 阶段基线时直接反射调用 ContentScheduleService 的私有方法；
 * 重构后改为调用拆出的 ContentFirePlanner / TopicContentPicker / ContentScheduleRegistry，
 * 测试方法与期望值不变。
 */
final class Subject {

    private final ContentScheduleService svc = new ContentScheduleService(null, null, null, null, null);
    private final TopicContentPicker picker = new TopicContentPicker();
    private final ContentScheduleRegistry registry = new ContentScheduleRegistry();

    Subject(RedisTemplate<String, Object> redis, DispatchEventRepository eventRepo) {
        set(picker, "redisTemplate", redis);
        set(picker, "dispatchEventRepository", eventRepo);
        set(svc, "topicContentPicker", picker);
        set(svc, "registry", registry);
    }

    private static void set(Object target, String name, Object v) {
        try {
            Field f = target.getClass().getDeclaredField(name);
            f.setAccessible(true);
            f.set(target, v);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    Object row(DispatchTopic t, DispatchTopicDevice d) {
        return new LegacyTopicRow(t, d);
    }

    String topicIdOf(Object row) {
        return ((LegacyTopicRow) row).getTopicId();
    }

    Map<String, Integer> density(ContentScheduleConfig c, List<DispatchTopic> topics, DispatchEvent e) {
        return ContentFirePlanner.computeQuantityByDensity(c, topics, e);
    }

    int single(DispatchTopic t, ContentScheduleConfig c, DispatchEvent e) {
        return ContentFirePlanner.computeSingleTopicQuantityByDensity(t, c, e);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    List<Map.Entry<String, Object>> assign(List<Object> rows, List<String> devices) {
        return (List) ContentFirePlanner.assignDevicesToTopics((List) rows, devices);
    }

    int countLines(DispatchTopic t) {
        return ContentFirePlanner.countContentLines(t);
    }

    String pick(Object row, String deviceId, Long eventId, int expansion, boolean reuse) {
        return picker.pickUnusedContentLine((LegacyTopicRow) row, deviceId, eventId, expansion, reuse);
    }

    void cancelForEvent(Long eventId) {
        svc.cancelForEvent(eventId);
    }
}
