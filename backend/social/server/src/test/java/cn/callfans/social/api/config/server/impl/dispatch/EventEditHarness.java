package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.framework.job.req.JobInfo;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchEventDevice;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DispatchTopic;
import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.ProjectEventStatusEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventDeviceRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.repository.DispatchTopicDeviceRepository;
import cn.callfans.social.api.config.api.repository.DispatchTopicRepository;
import cn.callfans.social.api.config.api.repository.EventStrategyRepository;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.content.ContentScheduleService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.service.IService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xxl.job.core.biz.model.ReturnT;
import jakarta.annotation.Resource;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisTemplate;

import java.io.Serializable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 事件编辑（addEvent / updateEvent / batchUpdateEvent / queryEventList）特征测试用的内存假库。
 * 所有 Repository 为 Mockito 假对象 + 内存列表；按 Wrapper 的参数值（eventId / projectId / deviceId）做近似过滤。
 * 重构前后均通过反射按字段名注入；新增的协作者字段（若存在）由 {@link #wireOptional} 自动补齐。
 */
@SuppressWarnings({"unchecked", "rawtypes"})
final class EventEditHarness {

    static {
        MapperBuilderAssistant a = new MapperBuilderAssistant(new MybatisConfiguration(), "event-edit-fake");
        for (Class<?> c : new Class<?>[]{DispatchEvent.class, EventStrategy.class, DispatchEventDevice.class,
                DispatchJobTask.class, DispatchTopic.class, DispatchTopicDevice.class, DispatchProject.class,
                DispatchDevicePool.class, Account.class, DynamicForm.class}) {
            if (TableInfoHelper.getTableInfo(c) == null) {
                TableInfoHelper.initTableInfo(a, c);
            }
        }
    }

    static final long PROJECT_ID = 100L;
    static final int JOB_GROUP = 9;

    final DispatchCoreServiceImpl core = new DispatchCoreServiceImpl();

    // ---- 内存数据 ----
    final Map<Long, DispatchEvent> events = new LinkedHashMap<>();
    final List<EventStrategy> strategies = new ArrayList<>();
    final List<DispatchEventDevice> bindings = new ArrayList<>();
    final List<DispatchJobTask> tasks = new ArrayList<>();
    final List<DispatchTopic> topics = new ArrayList<>();
    final List<DispatchTopicDevice> topicDevices = new ArrayList<>();
    final List<String> poolDeviceIds = new ArrayList<>();
    final List<Account> accounts = new ArrayList<>();
    final List<DynamicForm> forms = new ArrayList<>();
    final DispatchProject project = new DispatchProject();

    // ---- 副作用记录 ----
    final List<Object> published = new ArrayList<>();
    final List<JobInfo> jobAdds = new ArrayList<>();
    final List<JobInfo> jobUpdates = new ArrayList<>();
    final List<Integer> jobStarts = new ArrayList<>();
    final List<Integer> jobStops = new ArrayList<>();
    final List<Long> executedEvents = new ArrayList<>();
    /** redis undo 栈：key -> json 列表（leftPush 记录）。 */
    final Map<String, List<Object>> redisLists = new LinkedHashMap<>();
    /** 删除调用记录："<表>|<sql片段>|<参数值>"。 */
    final List<String> removes = new ArrayList<>();
    final List<List<DispatchEvent>> eventUpdateBatches = new ArrayList<>();
    final List<DispatchEvent> eventUpdateById = new ArrayList<>();
    final List<String> restoredIds = new ArrayList<>();
    final List<List<DispatchEventDevice>> bindingBatchUpdates = new ArrayList<>();
    final List<List<DispatchEventDevice>> bindingSaveBatches = new ArrayList<>();

    final AtomicLong idSeq = new AtomicLong(1000);
    /** save 到 topic 表时抛异常（模拟话题池落库失败）。 */
    boolean failTopicSave;
    /** 仅这些事件的话题落库抛异常（批量场景：第 N 个事件失败）。 */
    final java.util.Set<Long> failTopicSaveEventIds = new java.util.HashSet<>();

    final IService<DispatchEvent> eventSvc = mock(IService.class);
    final IService<EventStrategy> strategySvc = mock(IService.class);
    final IService<DispatchEventDevice> bindingSvc = mock(IService.class);
    final IService<DispatchJobTask> taskSvc = mock(IService.class);
    final IService<DispatchTopic> topicSvc = mock(IService.class);
    final IService<DispatchTopicDevice> topicDeviceSvc = mock(IService.class);
    final IService<DispatchProject> projectSvc = mock(IService.class);
    final IService<DispatchDevicePool> poolSvc = mock(IService.class);
    final DispatchEventRepository eventRepo = mock(DispatchEventRepository.class);
    final EventStrategyRepository strategyRepo = mock(EventStrategyRepository.class);
    final CallfansJobService jobService = mock(CallfansJobService.class);
    final EventExecutionService eventExecutionService = mock(EventExecutionService.class);
    final ContentScheduleService contentScheduleService = mock(ContentScheduleService.class);
    final RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
    final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    final IDynamicFormService dynamicFormService = mock(IDynamicFormService.class);
    final AccountRepository accountRepo = mock(AccountRepository.class);

    EventEditHarness() {
        resetI18n();
        project.setId(PROJECT_ID);
        project.setProjectName("p");
        project.setProjectStatus(ProjectStatusEnum.EXECUTING);
        try {
            // 1) 所有 @Resource 字段先塞 mock，保证未特别关心的协作者不为 null
            for (Field f : DispatchCoreServiceImpl.class.getDeclaredFields()) {
                if (f.isAnnotationPresent(Resource.class) && !f.getType().isPrimitive()) {
                    f.setAccessible(true);
                    f.set(core, mock(f.getType()));
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        set("jobGroup", JOB_GROUP);
        set("objectMapper", new ObjectMapper().findAndRegisterModules());
        set("callfansJobService", jobService);
        set("eventExecutionService", eventExecutionService);
        set("eventPublisher", publisher);
        set("redisTemplate", redis);
        set("dynamicFormService", dynamicFormService);
        set("accountRepository", accountRepo);

        DispatchTopicRepository topicRepo = mock(DispatchTopicRepository.class);
        DispatchTopicDeviceRepository topicDeviceRepo = mock(DispatchTopicDeviceRepository.class);
        DispatchEventDeviceRepository bindingRepo = mock(DispatchEventDeviceRepository.class);
        DispatchJobTaskRepository taskRepo = mock(DispatchJobTaskRepository.class);
        DispatchProjectRepository projectRepo = mock(DispatchProjectRepository.class);
        DispatchDevicePoolRepository poolRepo = mock(DispatchDevicePoolRepository.class);
        when(eventRepo.getService()).thenReturn(eventSvc);
        when(strategyRepo.getService()).thenReturn(strategySvc);
        when(topicRepo.getService()).thenReturn(topicSvc);
        when(topicDeviceRepo.getService()).thenReturn(topicDeviceSvc);
        when(bindingRepo.getService()).thenReturn(bindingSvc);
        when(taskRepo.getService()).thenReturn(taskSvc);
        when(projectRepo.getService()).thenReturn(projectSvc);
        when(poolRepo.getService()).thenReturn(poolSvc);
        set("dispatchEventRepository", eventRepo);
        set("eventStrategyRepository", strategyRepo);
        set("dispatchTopicRepository", topicRepo);
        set("dispatchTopicDeviceRepository", topicDeviceRepo);
        set("dispatchEventDeviceRepository", bindingRepo);
        set("dispatchJobTaskRepository", taskRepo);
        set("dispatchProjectRepository", projectRepo);
        set("dispatchDevicePoolRepository", poolRepo);

        for (String n : new String[]{"dispatchWaterLevelConfigRepository", "dispatchWaterLevelConfigDetRepository"}) {
            Object repo = get(n);
            when(((cn.callfans.social.api.config.api.repository.BaseRepository) repo).getService()).thenReturn(mock(IService.class));
        }
        wireEvents(eventRepo);
        wireStrategies(strategyRepo);
        wireBindings();
        wireTopics();
        wireMisc(projectRepo);
        wireRedisAndJobs();
        // 2) 重构后新增的协作者（若存在）
        wireOptional();
    }

    /** I18nUtils 持有静态 MessageSource，其它测试可能留下 mock；这里还原为 null（getMessage 回退为 key 本身）以保证隔离。 */
    private static void resetI18n() {
        try {
            Field f = cn.callfans.commons.utils.I18nUtils.class.getDeclaredField("messageSource");
            f.setAccessible(true);
            f.set(null, null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ wiring

    private void wireEvents(DispatchEventRepository repo) {
        when(repo.getById(any(Serializable.class))).thenAnswer(inv -> events.get(Long.valueOf(String.valueOf((Object) inv.getArgument(0)))));
        when(eventSvc.getById(any(Serializable.class))).thenAnswer(inv -> events.get(Long.valueOf(String.valueOf((Object) inv.getArgument(0)))));
        when(eventSvc.list(any(Wrapper.class))).thenAnswer(inv -> {
            Collection<Object> vals = values(inv.getArgument(0));
            return events.values().stream()
                    .filter(e -> vals.isEmpty() || hit(vals, e.getId()) || hit(vals, e.getProjectId()))
                    .collect(Collectors.toList());
        });
        when(eventSvc.save(any(DispatchEvent.class))).thenAnswer(inv -> {
            DispatchEvent e = inv.getArgument(0);
            if (e.getId() == null) e.setId(idSeq.incrementAndGet());
            events.put(e.getId(), e);
            return true;
        });
        when(eventSvc.saveBatch(any(Collection.class))).thenAnswer(inv -> {
            for (DispatchEvent e : (Collection<DispatchEvent>) inv.getArgument(0)) {
                if (e.getId() == null) e.setId(idSeq.incrementAndGet());
                events.put(e.getId(), e);
            }
            return true;
        });
        when(eventSvc.updateById(any(DispatchEvent.class))).thenAnswer(inv -> {
            eventUpdateById.add(snapshot(inv.getArgument(0)));
            return true;
        });
        when(eventSvc.updateBatchById(any(Collection.class))).thenAnswer(inv -> {
            eventUpdateBatches.add(new ArrayList<>((Collection<DispatchEvent>) inv.getArgument(0)));
            return true;
        });
        when(eventSvc.removeById(any(DispatchEvent.class))).thenAnswer(inv -> {
            DispatchEvent e = inv.getArgument(0);
            events.remove(e.getId());
            return true;
        });
        when(eventSvc.removeBatchByIds(any(Collection.class))).thenAnswer(inv -> {
            for (Object o : (Collection<Object>) inv.getArgument(0)) {
                events.remove(o instanceof DispatchEvent e ? e.getId() : Long.valueOf(String.valueOf(o)));
            }
            return true;
        });
        when(eventSvc.listByIds(any(Collection.class))).thenAnswer(inv -> {
            Collection<Object> ids = inv.getArgument(0);
            return events.values().stream().filter(e -> hit(ids, e.getId())).collect(Collectors.toList());
        });
        when(eventSvc.remove(any(Wrapper.class))).thenAnswer(inv -> {
            Collection<Object> vals = values(inv.getArgument(0));
            events.keySet().removeIf(id -> hit(vals, id));
            return true;
        });
        BaseMapper<DispatchEvent> mapper = mock(BaseMapper.class);
        when(repo.getMapper()).thenReturn(mapper);
        when(mapper.update(any(), any(Wrapper.class))).thenAnswer(inv -> {
            restoredIds.add(String.valueOf(values(inv.getArgument(1))));
            return 1;
        });
    }

    private void wireStrategies(EventStrategyRepository repo) {
        when(strategySvc.getOne(any(Wrapper.class))).thenAnswer(inv -> strategyQuery(inv.getArgument(0)).stream().findFirst().orElse(null));
        when(strategySvc.list(any(Wrapper.class))).thenAnswer(inv -> strategyQuery(inv.getArgument(0)));
        when(repo.list(any(Wrapper.class))).thenAnswer(inv -> strategyQuery(inv.getArgument(0)));
        when(strategySvc.save(any(EventStrategy.class))).thenAnswer(inv -> {
            EventStrategy s = inv.getArgument(0);
            if (s.getId() == null) s.setId(idSeq.incrementAndGet());
            strategies.add(s);
            return true;
        });
        when(strategySvc.saveBatch(any(Collection.class))).thenAnswer(inv -> {
            for (EventStrategy s : (Collection<EventStrategy>) inv.getArgument(0)) {
                if (s.getId() == null) s.setId(idSeq.incrementAndGet());
                strategies.add(s);
            }
            return true;
        });
        when(strategySvc.updateById(any(EventStrategy.class))).thenReturn(true);
        when(strategySvc.remove(any(Wrapper.class))).thenAnswer(inv -> {
            Wrapper<?> w = inv.getArgument(0);
            record("strategy", w);
            Collection<Object> vals = values(w);
            strategies.removeIf(st -> hit(vals, st.getEventId()));
            return true;
        });
    }

    private List<EventStrategy> strategyQuery(Wrapper<?> w) {
        Collection<Object> vals = values(w);
        boolean hasType = vals.stream().anyMatch(v -> v instanceof EventStrategyEnum);
        return strategies.stream()
                .filter(s -> hit(vals, s.getEventId()))
                .filter(s -> !hasType || vals.contains(s.getStrategyType()))
                .collect(Collectors.toList());
    }

    private void wireBindings() {
        when(bindingSvc.list(any(Wrapper.class))).thenAnswer(inv -> {
            Wrapper<?> w = inv.getArgument(0);
            Collection<Object> vals = values(w);
            boolean byEvent = sql(w).contains("event_id");
            boolean byDevice = sql(w).contains("device_id");
            return bindings.stream()
                    .filter(b -> byEvent ? hit(vals, b.getEventId()) : (!byDevice || hit(vals, b.getDeviceId())))
                    .filter(b -> !byEvent || !byDevice || hit(vals, b.getDeviceId()))
                    .collect(Collectors.toList());
        });
        when(bindingSvc.remove(any(Wrapper.class))).thenAnswer(inv -> {
            Wrapper<?> w = inv.getArgument(0);
            record("binding", w);
            Collection<Object> vals = values(w);
            boolean byDevice = sql(w).contains("device_id");
            boolean byEvent = sql(w).contains("event_id");
            bindings.removeIf(b -> (!byEvent || hit(vals, b.getEventId())) && (!byDevice || hit(vals, b.getDeviceId())));
            return true;
        });
        when(bindingSvc.saveBatch(any(Collection.class))).thenAnswer(inv -> {
            List<DispatchEventDevice> l = new ArrayList<>((Collection<DispatchEventDevice>) inv.getArgument(0));
            bindingSaveBatches.add(l);
            bindings.addAll(l);
            return true;
        });
        when(bindingSvc.updateBatchById(any(Collection.class))).thenAnswer(inv -> {
            bindingBatchUpdates.add(new ArrayList<>((Collection<DispatchEventDevice>) inv.getArgument(0)));
            return true;
        });
        when(taskSvc.list(any(Wrapper.class))).thenAnswer(inv -> {
            Wrapper<?> w = inv.getArgument(0);
            Collection<Object> vals = values(w);
            boolean byDevice = sql(w).contains("device_id");
            return tasks.stream().filter(t -> hit(vals, t.getEventId()) && (!byDevice || hit(vals, t.getDeviceId())))
                    .collect(Collectors.toList());
        });
        when(poolSvc.list(any(Wrapper.class))).thenAnswer(inv -> {
            Collection<Object> vals = values(inv.getArgument(0));
            List<DispatchDevicePool> out = new ArrayList<>();
            for (String id : poolDeviceIds) {
                if (hit(vals, id)) {
                    DispatchDevicePool p = new DispatchDevicePool();
                    p.setProjectId(PROJECT_ID);
                    p.setDeviceId(id);
                    out.add(p);
                }
            }
            return out;
        });
    }

    private void wireTopics() {
        when(topicSvc.list(any(Wrapper.class))).thenAnswer(inv -> {
            Collection<Object> vals = values(inv.getArgument(0));
            return topics.stream().filter(t -> hit(vals, t.getEventId())).collect(Collectors.toList());
        });
        when(topicSvc.getOne(any(Wrapper.class))).thenAnswer(inv -> {
            Collection<Object> vals = values(inv.getArgument(0));
            return topics.stream().filter(t -> hit(vals, t.getEventId()) && hit(vals, t.getTopicId())).findFirst().orElse(null);
        });
        when(topicSvc.remove(any(Wrapper.class))).thenAnswer(inv -> {
            Wrapper<?> w = inv.getArgument(0);
            record("topic", w);
            Collection<Object> vals = values(w);
            topics.removeIf(t -> hit(vals, t.getEventId()));
            return true;
        });
        when(topicSvc.save(any(DispatchTopic.class))).thenAnswer(inv -> {
            if (failTopicSave) throw new IllegalStateException("topic save boom");
            DispatchTopic t = inv.getArgument(0);
            if (failTopicSaveEventIds.contains(t.getEventId())) throw new IllegalStateException("topic save boom");
            if (t.getId() == null) t.setId(idSeq.incrementAndGet());
            topics.add(t);
            return true;
        });
        when(topicDeviceSvc.remove(any(Wrapper.class))).thenAnswer(inv -> {
            record("topicDevice", inv.getArgument(0));
            Collection<Object> vals = values(inv.getArgument(0));
            topicDevices.removeIf(d -> hit(vals, d.getEventId()));
            return true;
        });
        when(topicDeviceSvc.saveBatch(any(Collection.class))).thenAnswer(inv -> {
            topicDevices.addAll((Collection<DispatchTopicDevice>) inv.getArgument(0));
            return true;
        });
        when(topicDeviceSvc.list(any(Wrapper.class))).thenAnswer(inv -> {
            Collection<Object> vals = values(inv.getArgument(0));
            return topicDevices.stream().filter(d -> vals.isEmpty() || hit(vals, d.getEventId())).collect(Collectors.toList());
        });
    }

    private void wireMisc(DispatchProjectRepository projectRepo) {
        when(projectSvc.getById(any(Serializable.class))).thenAnswer(inv -> project);
        when(dynamicFormService.list(any(Wrapper.class))).thenAnswer(inv -> new ArrayList<>(forms));
        when(accountRepo.list(any(Wrapper.class))).thenAnswer(inv -> new ArrayList<>(accounts));
    }

    private void wireRedisAndJobs() {
        ListOperations<String, Object> listOps = mock(ListOperations.class);
        when(redis.opsForList()).thenReturn(listOps);
        when(listOps.leftPush(any(String.class), any())).thenAnswer(inv -> {
            redisLists.computeIfAbsent(inv.getArgument(0), k -> new ArrayList<>()).add(inv.getArgument(1));
            return 1L;
        });
        // 栈语义：leftPush 追加到末尾，leftPop 弹末尾（LIFO）
        when(listOps.leftPop(any(String.class))).thenAnswer(inv -> {
            List<Object> l = redisLists.get(inv.getArgument(0));
            return l == null || l.isEmpty() ? null : l.remove(l.size() - 1);
        });
        when(redis.delete(any(String.class))).thenAnswer(inv -> {
            redisLists.remove(inv.getArgument(0));
            return true;
        });
        when(jobService.add(any(JobInfo.class))).thenAnswer(inv -> {
            jobAdds.add(inv.getArgument(0));
            ReturnT<String> r = new ReturnT<>(ReturnT.SUCCESS_CODE, null);
            r.setContent(String.valueOf(500 + jobAdds.size()));
            return r;
        });
        when(jobService.update(any(JobInfo.class))).thenAnswer(inv -> {
            jobUpdates.add(inv.getArgument(0));
            return new ReturnT<String>(ReturnT.SUCCESS_CODE, null);
        });
        when(jobService.start(anyInt())).thenAnswer(inv -> {
            jobStarts.add(inv.getArgument(0));
            return new ReturnT<String>(ReturnT.SUCCESS_CODE, null);
        });
        when(jobService.stop(anyInt())).thenAnswer(inv -> {
            jobStops.add(inv.getArgument(0));
            return new ReturnT<String>(ReturnT.SUCCESS_CODE, null);
        });
        doAnswer(inv -> {
            executedEvents.add(inv.getArgument(0));
            return null;
        }).when(eventExecutionService).executeEvent(any(Long.class), any(EventTypeEnum.class));
        doAnswer(inv -> {
            published.add(inv.getArgument(0));
            return null;
        }).when(publisher).publishEvent(any(Object.class));
    }

    /** 重构后 Core 上新增的协作者字段（EventSideEffects / DispatchCacheRepository 等）：存在才补，且用真实实例接到上面的 mock。 */
    private void wireOptional() {
        for (Field f : DispatchCoreServiceImpl.class.getDeclaredFields()) {
            String n = f.getName();
            try {
                f.setAccessible(true);
                switch (n) {
                    case "dispatchCacheRepository" -> f.set(core, cache());
                    case "eventSideEffects" -> {
                        Object fx = newInstance("cn.callfans.social.api.config.server.impl.dispatch.event.EventSideEffects");
                        inject(fx, "callfansJobService", jobService);
                        inject(fx, "eventExecutionService", eventExecutionService);
                        inject(fx, "eventPublisher", publisher);
                        inject(fx, "dispatchEventRepository", eventRepo);
                        inject(fx, "contentScheduleService", contentScheduleService);
                        inject(fx, "objectMapper", get("objectMapper"));
                        inject(fx, "eventStrategyRepository", strategyRepo);
                        inject(fx, "dispatchEventDeviceRepository", get("dispatchEventDeviceRepository"));
                        inject(fx, "dispatchCacheRepository", cache());
                        inject(fx, "dispatchTopicRepository", get("dispatchTopicRepository"));
                        inject(fx, "dispatchTopicDeviceRepository", get("dispatchTopicDeviceRepository"));
                        inject(fx, "jobGroup", JOB_GROUP);
                        f.set(core, fx);
                    }
                    default -> { }
                }
            } catch (Exception e) {
                throw new IllegalStateException("wire " + n, e);
            }
        }
    }

    private Object cacheRepo;

    private Object cache() throws Exception {
        if (cacheRepo == null) {
            cacheRepo = newInstance("cn.callfans.social.api.config.server.impl.dispatch.event.DispatchCacheRepository");
            inject(cacheRepo, "redisTemplate", redis);
        }
        return cacheRepo;
    }

    private static Object newInstance(String cn) throws Exception {
        var c = Class.forName(cn).getDeclaredConstructor();
        c.setAccessible(true);
        return c.newInstance();
    }

    private static void inject(Object target, String field, Object v) {
        try {
            Field f = target.getClass().getDeclaredField(field);
            f.setAccessible(true);
            f.set(target, v);
        } catch (NoSuchFieldException ignore) {
            // 该协作者不需要此字段
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private Object get(String name) {
        try {
            Field f = DispatchCoreServiceImpl.class.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(core);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private void set(String name, Object v) {
        try {
            Field f = DispatchCoreServiceImpl.class.getDeclaredField(name);
            f.setAccessible(true);
            f.set(core, v);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ helpers

    private static Collection<Object> values(Wrapper<?> w) {
        if (w instanceof AbstractWrapper aw) {
            aw.getSqlSegment();   // 参数在拼 SQL 片段时才惰性登记
            return new ArrayList<>(aw.getParamNameValuePairs().values());
        }
        return List.of();
    }

    private static String sql(Wrapper<?> w) {
        return w instanceof AbstractWrapper aw ? aw.getSqlSegment() : "";
    }

    private void record(String table, Wrapper<?> w) {
        removes.add(table + "|" + sql(w).replaceAll("#\\{[^}]*\\}", "?") + "|" + values(w));
    }

    private static boolean hit(Collection<Object> vals, Object key) {
        if (key == null) return false;
        String k = String.valueOf(key);
        for (Object v : vals) {
            if (k.equals(String.valueOf(v))) return true;
        }
        return false;
    }

    static DispatchEvent snapshot(DispatchEvent e) {
        DispatchEvent c = new DispatchEvent();
        cn.hutool.core.bean.BeanUtil.copyProperties(e, c);
        return c;
    }

    // ------------------------------------------------------------------ 数据构造

    DispatchEvent addEvent(long id, ProjectEventStatusEnum status, LocalDateTime start, LocalDateTime end,
                           Integer jobId, Integer totalDevices) {
        DispatchEvent e = new DispatchEvent();
        e.setId(id);
        e.setProjectId(PROJECT_ID);
        e.setEventName("evt-" + id);
        e.setEventStatus(status);
        e.setStartTime(start);
        e.setEndTime(end);
        e.setJobId(jobId);
        e.setTotalDevices(totalDevices);
        e.setProgramId("prog-1");
        e.setTriggerType(EventTypeEnum.EVENT);
        events.put(id, e);
        return e;
    }

    EventStrategy addStrategy(long eventId, EventStrategyEnum type, Map<String, Object> content) {
        EventStrategy s = new EventStrategy();
        s.setId(idSeq.incrementAndGet());
        s.setEventId(eventId);
        s.setStrategyType(type);
        s.setContent(new LinkedHashMap<>(content));
        strategies.add(s);
        return s;
    }

    DispatchTopic addTopic(long eventId, String bizId, int ratio, String content, int expansion) {
        DispatchTopic t = new DispatchTopic();
        t.setId(idSeq.incrementAndGet());
        t.setEventId(eventId);
        t.setTopicId(bizId);
        t.setTopicName("name-" + bizId);
        t.setTopicRatio(ratio);
        t.setContent(content);
        t.setExpansionCount(expansion);
        topics.add(t);
        return t;
    }

    DispatchEventDevice addBinding(long eventId, long deviceId) {
        DispatchEventDevice b = new DispatchEventDevice();
        b.setId(idSeq.incrementAndGet());
        b.setEventId(eventId);
        b.setProjectId(PROJECT_ID);
        b.setDeviceId(deviceId);
        b.setDeviceIp("10.0.0." + deviceId);
        bindings.add(b);
        return b;
    }

    DispatchJobTask addTask(long eventId, long deviceId, String taskName) {
        DispatchJobTask t = new DispatchJobTask();
        t.setEventId(eventId);
        t.setDeviceId(deviceId);
        t.setTaskName(taskName);
        tasks.add(t);
        return t;
    }

    List<EventStrategy> strategiesOf(long eventId, EventStrategyEnum type) {
        return strategies.stream().filter(s -> s.getEventId() == eventId && s.getStrategyType() == type)
                .collect(Collectors.toList());
    }

    Map<String, Object> strategyContent(long eventId, EventStrategyEnum type) {
        List<EventStrategy> l = strategiesOf(eventId, type);
        return l.isEmpty() ? null : l.get(0).getContent();
    }

    List<DispatchEventChangedEvent> changedEvents() {
        return published.stream().filter(DispatchEventChangedEvent.class::isInstance)
                .map(DispatchEventChangedEvent.class::cast).collect(Collectors.toList());
    }

    Object invokePrivate(String name, Class<?>[] types, Object... args) throws Exception {
        Method m = DispatchCoreServiceImpl.class.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m.invoke(core, args);
    }
}
