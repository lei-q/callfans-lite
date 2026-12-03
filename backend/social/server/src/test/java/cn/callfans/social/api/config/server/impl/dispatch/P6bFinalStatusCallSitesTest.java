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
import cn.callfans.social.api.config.server.impl.dispatch.strategy.content.ContentScheduleService;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * B8：三处事件终态判定调用点统一使用 {@link EventFinalStatusPolicy}（失败率≥阈值才 FAILED，排除 CANCEL，全 CANCEL → CANCELLED）。
 */
@SuppressWarnings({"unchecked", "rawtypes"})
class P6bFinalStatusCallSitesTest {

    private IService<DispatchEvent> eventSvc;
    private IService<DispatchJobTask> taskSvc;
    private IService<EventStrategy> strategySvc;
    private DispatchEventRepository eventRepo;
    private DispatchJobTaskRepository taskRepo;
    private EventStrategyRepository strategyRepo;
    private DispatchEvent event;
    private List<DispatchJobTask> tasks;
    private Map<String, Object> riskContent;

    @BeforeEach
    void setUp() {
        eventSvc = mock(IService.class);
        taskSvc = mock(IService.class);
        strategySvc = mock(IService.class);
        eventRepo = mock(DispatchEventRepository.class);
        taskRepo = mock(DispatchJobTaskRepository.class);
        strategyRepo = mock(EventStrategyRepository.class);
        when(eventRepo.getService()).thenReturn(eventSvc);
        when(taskRepo.getService()).thenReturn(taskSvc);
        when(strategyRepo.getService()).thenReturn(strategySvc);
        event = new DispatchEvent();
        event.setId(1L);
        event.setProjectId(100L);
        event.setEventStatus(ProjectEventStatusEnum.STARTED);
        event.setTotalDevices(10);
        tasks = new ArrayList<>();
        riskContent = new LinkedHashMap<>();
        when(eventSvc.getById(any(java.io.Serializable.class))).thenReturn(event);
        when(taskSvc.list(any(Wrapper.class))).thenAnswer(inv -> new ArrayList<>(tasks));
        when(strategySvc.list(any(Wrapper.class))).thenAnswer(inv -> {
            EventStrategy es = new EventStrategy();
            es.setEventId(1L);
            es.setStrategyType(EventStrategyEnum.RISK_STRATEGY);
            es.setContent(riskContent);
            return riskContent == null ? List.of() : List.of(es);
        });
    }

    private <T> T build(Class<T> type) throws Exception {
        T o = type == ContentScheduleService.class
                ? (T) new ContentScheduleService(null, null, null, null, null)
                : type.getDeclaredConstructor().newInstance();
        for (Field f : type.getDeclaredFields()) {
            if ((f.isAnnotationPresent(Resource.class) || f.isAnnotationPresent(org.springframework.beans.factory.annotation.Autowired.class))
                    && !f.getType().isPrimitive()) {
                f.setAccessible(true);
                f.set(o, mock(f.getType()));
            }
        }
        for (Field f : type.getDeclaredFields()) {
            f.setAccessible(true);
            if (f.getType() == DispatchEventRepository.class) f.set(o, eventRepo);
            if (f.getType() == DispatchJobTaskRepository.class) f.set(o, taskRepo);
            if (f.getType() == EventStrategyRepository.class) f.set(o, strategyRepo);
        }
        return o;
    }

    private void tasks(int success, int fail, int timeout, int cancel) {
        tasks.clear();
        add(TaskStatusEnum.SUCCESS, success);
        add(TaskStatusEnum.FAIL, fail);
        add(TaskStatusEnum.TIMEOUT, timeout);
        add(TaskStatusEnum.CANCEL, cancel);
    }

    private void add(TaskStatusEnum st, int n) {
        for (int i = 0; i < n; i++) {
            DispatchJobTask t = new DispatchJobTask();
            t.setEventId(1L);
            t.setTriggerType(EventTypeEnum.EVENT);
            t.setTaskName("task");
            t.setTaskStatus(st);
            tasks.add(t);
        }
    }

    private void listenFinal() throws Exception {
        SyncTaskStatusListen l = build(SyncTaskStatusListen.class);
        Method m = SyncTaskStatusListen.class.getDeclaredMethod("updateEventFinalStatus", DispatchEvent.class, List.class);
        m.setAccessible(true);
        m.invoke(l, event, new ArrayList<>(tasks));
    }

    @Test
    @DisplayName("B8·SyncTaskStatusListen.updateEventFinalStatus：旧「>50% 失败才 FAILED」→ 新「失败率 ≥ 阈值(默认0.2)」")
    void listenerUpdateFinalStatus() throws Exception {
        riskContent = new LinkedHashMap<>();
        tasks(9, 1, 0, 0);
        listenFinal();
        assertEquals(ProjectEventStatusEnum.FINISHED, event.getEventStatus(), "10% < 20%");

        event.setEventStatus(ProjectEventStatusEnum.STARTED);
        tasks(8, 2, 0, 0);
        listenFinal();
        assertEquals(ProjectEventStatusEnum.FAILED, event.getEventStatus(), "20% >= 20%（旧口径 20% < 50% 会是 FINISHED）");

        event.setEventStatus(ProjectEventStatusEnum.STARTED);
        riskContent = new LinkedHashMap<>(Map.of("actionFailureRate", 50));
        tasks(7, 3, 0, 0);
        listenFinal();
        assertEquals(ProjectEventStatusEnum.FINISHED, event.getEventStatus(), "自定义阈值 50%");
    }

    @Test
    @DisplayName("B8·SyncTaskStatusListen.handleEventAfterTaskCancelled：旧「任一失败即 FAILED」→ 新口径；CANCEL 不进分母；全 CANCEL → CANCELLED")
    void listenerCancelPath() throws Exception {
        SyncTaskStatusListen l = build(SyncTaskStatusListen.class);
        tasks(9, 1, 0, 0);
        l.handleEventAfterTaskCancelled(1L, 100L);
        assertEquals(ProjectEventStatusEnum.FINISHED, event.getEventStatus(), "旧：1 个失败即 FAILED");

        event.setEventStatus(ProjectEventStatusEnum.STARTED);
        tasks(2, 1, 1, 50);
        l.handleEventAfterTaskCancelled(1L, 100L);
        assertEquals(ProjectEventStatusEnum.FAILED, event.getEventStatus(), "2/4=50%，50 个 CANCEL 不进分母");

        event.setEventStatus(ProjectEventStatusEnum.STARTED);
        tasks(0, 0, 0, 5);
        l.handleEventAfterTaskCancelled(1L, 100L);
        assertEquals(ProjectEventStatusEnum.CANCELLED, event.getEventStatus());
    }

    @Test
    @DisplayName("B8·ContentScheduleService.tryMaintainEventFinalStatus：旧「任一失败即 FAILED」→ 新口径")
    void contentScheduleFinalStatus() throws Exception {
        ContentScheduleService s = build(ContentScheduleService.class);
        tasks(9, 1, 0, 0);
        s.tryMaintainEventFinalStatus(1L);
        assertEquals(ProjectEventStatusEnum.FINISHED, event.getEventStatus());

        event.setEventStatus(ProjectEventStatusEnum.STARTED);
        tasks(3, 1, 1, 2);
        s.tryMaintainEventFinalStatus(1L);
        assertEquals(ProjectEventStatusEnum.FAILED, event.getEventStatus(), "2/5=40% >= 20%，CANCEL 不计");
    }

    @Test
    @DisplayName("B8·EventExecutionService.checkEventCompletionAfterExit：旧「任一失败即 FAILED」→ 新口径")
    void exitCompletionFinalStatus() throws Exception {
        EventExecutionService svc = build(EventExecutionService.class);
        Method m = EventExecutionService.class.getDeclaredMethod("checkEventCompletionAfterExit", DispatchEvent.class);
        m.setAccessible(true);
        tasks(9, 1, 0, 0);
        m.invoke(svc, event);
        assertEquals(ProjectEventStatusEnum.FINISHED, event.getEventStatus());

        event.setEventStatus(ProjectEventStatusEnum.STARTED);
        tasks(7, 3, 0, 0);
        m.invoke(svc, event);
        assertEquals(ProjectEventStatusEnum.FAILED, event.getEventStatus());
    }
}
