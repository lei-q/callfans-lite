package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.EventStrategyRepository;
import cn.callfans.social.api.config.server.event.task.SyncTaskStatusListen;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.ScanOptions;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** R7：霸屏结束后不清空话题已用行号（旧：scan 删除 dispatch:topic:used:{eventId}:*）。 */
@SuppressWarnings({"unchecked", "rawtypes"})
class R7ScreenDominanceEndTest {

    private static void set(Object o, String name, Object v) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(o, v);
    }

    @Test
    @DisplayName("霸屏任务全部终态：只清霸屏标记 key，不扫描删除话题已用集合")
    void keepTopicUsedSets() throws Exception {
        SyncTaskStatusListen l = new SyncTaskStatusListen();
        IService<DispatchEvent> eventSvc = mock(IService.class);
        IService<DispatchJobTask> taskSvc = mock(IService.class);
        IService<EventStrategy> strategySvc = mock(IService.class);
        DispatchEventRepository eventRepo = mock(DispatchEventRepository.class);
        DispatchJobTaskRepository taskRepo = mock(DispatchJobTaskRepository.class);
        EventStrategyRepository strategyRepo = mock(EventStrategyRepository.class);
        when(eventRepo.getService()).thenReturn(eventSvc);
        when(taskRepo.getService()).thenReturn(taskSvc);
        when(strategyRepo.getService()).thenReturn(strategySvc);
        DispatchEvent ev = new DispatchEvent();
        ev.setId(1L);
        ev.setProjectId(100L);
        ev.setEventStatus(ProjectEventStatusEnum.STARTED);
        when(eventSvc.getById(any(java.io.Serializable.class))).thenReturn(ev);
        DispatchJobTask t = new DispatchJobTask();
        t.setEventId(1L);
        t.setTriggerType(EventTypeEnum.EVENT);
        t.setTaskStatus(TaskStatusEnum.SUCCESS);
        when(taskSvc.list(any(Wrapper.class))).thenReturn(List.of(t));
        EventStrategy cs = new EventStrategy();
        cs.setEventId(1L);
        cs.setStrategyType(EventStrategyEnum.CONTENT_STRATEGY);
        cs.setIsFullScreen(true);
        when(strategySvc.getOne(any(Wrapper.class))).thenReturn(cs);
        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        SetOperations<String, Object> setOps = mock(SetOperations.class);
        when(redis.opsForSet()).thenReturn(setOps);
        when(setOps.members(any())).thenReturn(java.util.Set.of());
        set(l, "dispatchEventRepository", eventRepo);
        set(l, "dispatchJobTaskRepository", taskRepo);
        set(l, "eventStrategyRepository", strategyRepo);
        set(l, "redisTemplate", redis);
        set(l, "eventExecutionService", mock(cn.callfans.social.api.config.server.impl.dispatch.EventExecutionService.class));
        set(l, "contentScheduleService", mock(cn.callfans.social.api.config.server.impl.dispatch.strategy.content.ContentScheduleService.class));

        Method m = SyncTaskStatusListen.class.getDeclaredMethod("signalIfEventAllDone", Long.class, Long.class);
        m.setAccessible(true);
        m.invoke(l, 1L, 100L);

        verify(redis).delete("dispatch:event:screen-dominance:1");
        verify(redis, never()).scan(any(ScanOptions.class));
        org.junit.jupiter.api.Assertions.assertFalse(Boolean.TRUE.equals(cs.getIsFullScreen()));
    }
}
