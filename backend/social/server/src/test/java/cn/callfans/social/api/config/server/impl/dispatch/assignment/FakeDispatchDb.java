package cn.callfans.social.api.config.server.impl.dispatch.assignment;

import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.entities.DispatchEventDevice;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DispatchTopicDevice;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.enums.EventStrategyEnum;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceBusyPolicy;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceStatusService;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchEventDeviceRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.repository.DispatchTopicDeviceRepository;
import cn.callfans.social.api.config.api.repository.EventStrategyRepository;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.apache.ibatis.builder.MapperBuilderAssistant;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 内存版「设备池 / 任务 / 绑定 / 话题设备 / 策略」假库。
 * <p>
 * 通过解析 MyBatis-Plus Wrapper 生成的 SQL 片段（=、&lt;&gt;、IN、IS NOT NULL、&gt;、ORDER BY）来模拟 {@code list} 查询，
 * 并模拟 {@code update(wrapper)} 对 account_status 的更新，使特征测试可以走真实的查询构造代码而无需数据库。
 */
final class FakeDispatchDb {

    static {
        MapperBuilderAssistant a = new MapperBuilderAssistant(new MybatisConfiguration(), "fake");
        for (Class<?> c : new Class<?>[]{DispatchDevicePool.class, DispatchJobTask.class,
                DispatchEventDevice.class, DispatchTopicDevice.class, EventStrategy.class}) {
            if (TableInfoHelper.getTableInfo(c) == null) {
                TableInfoHelper.initTableInfo(a, c);
            }
        }
    }

    static final long PROJECT_ID = 100L;
    static final long EVENT_ID = 7L;

    private static final Map<String, Function<Object, Object>> POOL_COLS = Map.of(
            "id", d -> ((DispatchDevicePool) d).getId(),
            "project_id", d -> ((DispatchDevicePool) d).getProjectId(),
            "device_id", d -> ((DispatchDevicePool) d).getDeviceId(),
            "account_id", d -> ((DispatchDevicePool) d).getAccountId(),
            "account_status", d -> ((DispatchDevicePool) d).getAccountStatus());

    final List<DispatchDevicePool> pool = new ArrayList<>();
    final List<DispatchJobTask> tasks = new ArrayList<>();
    final List<DispatchEventDevice> bindings = new ArrayList<>();
    final List<DispatchTopicDevice> topicDevices = new ArrayList<>();
    final List<EventStrategy> strategies = new ArrayList<>();
    /** update(wrapper) 调用次数 / 最近一次命中行数。 */
    int updateCalls;
    int lastUpdateAffected;
    /** 每次 update(wrapper) 的记录：deviceIds -> 目标状态名 */
    final List<Map.Entry<List<String>, String>> statusUpdates = new ArrayList<>();

    final DispatchDevicePoolRepository poolRepo = mock(DispatchDevicePoolRepository.class);
    final DispatchJobTaskRepository taskRepo = mock(DispatchJobTaskRepository.class);
    final DispatchEventDeviceRepository bindingRepo = mock(DispatchEventDeviceRepository.class);
    final DispatchTopicDeviceRepository topicRepo = mock(DispatchTopicDeviceRepository.class);
    final EventStrategyRepository strategyRepo = mock(EventStrategyRepository.class);
    final DispatchProjectRepository projectRepo = mock(DispatchProjectRepository.class);

    /** DeviceStatusService 的 UPDATE 走 getMapper().update(null, wrapper)（取受影响行数），与 poolSvc.update 共用同一套内存实现。 */
    final BaseMapper<DispatchDevicePool> poolMapper = mock(BaseMapper.class);
    final IService<DispatchDevicePool> poolSvc = mock(IService.class);
    final IService<DispatchJobTask> taskSvc = mock(IService.class);
    final IService<DispatchEventDevice> bindingSvc = mock(IService.class);
    final IService<DispatchTopicDevice> topicSvc = mock(IService.class);
    final IService<EventStrategy> strategySvc = mock(IService.class);
    final IService<DispatchProject> projectSvc = mock(IService.class);

    @SuppressWarnings({"unchecked", "rawtypes"})
    FakeDispatchDb() {
        when(poolRepo.getService()).thenReturn(poolSvc);
        when(poolRepo.getMapper()).thenReturn(poolMapper);
        when(poolMapper.update(any(), any(Wrapper.class))).thenAnswer(inv -> {
            applyStatusUpdate(inv.getArgument(1));
            return lastUpdateAffected;
        });
        when(taskRepo.getService()).thenReturn(taskSvc);
        when(bindingRepo.getService()).thenReturn(bindingSvc);
        when(topicRepo.getService()).thenReturn(topicSvc);
        when(strategyRepo.getService()).thenReturn(strategySvc);
        when(projectRepo.getService()).thenReturn(projectSvc);

        when(poolSvc.list(any(Wrapper.class))).thenAnswer(inv -> query(pool, inv.getArgument(0), POOL_COLS));
        when(poolSvc.getOne(any(Wrapper.class))).thenAnswer(inv ->
                query(pool, inv.getArgument(0), POOL_COLS).stream().findFirst().orElse(null));
        when(poolSvc.updateById(any(DispatchDevicePool.class))).thenReturn(true);
        when(taskSvc.list(any(Wrapper.class))).thenAnswer(inv -> query(tasks, inv.getArgument(0), Map.of(
                "project_id", d -> ((DispatchJobTask) d).getProjectId(),
                "event_id", d -> ((DispatchJobTask) d).getEventId(),
                "device_id", d -> ((DispatchJobTask) d).getDeviceId(),
                "task_status", d -> ((DispatchJobTask) d).getTaskStatus(),
                "program_category", d -> ((DispatchJobTask) d).getProgramCategory(),
                "finish_time", d -> ((DispatchJobTask) d).getFinishTime(),
                "trigger_time", d -> ((DispatchJobTask) d).getTriggerTime())));
        when(bindingSvc.list(any(Wrapper.class))).thenAnswer(inv -> query(bindings, inv.getArgument(0), Map.of(
                "project_id", d -> ((DispatchEventDevice) d).getProjectId(),
                "event_id", d -> ((DispatchEventDevice) d).getEventId(),
                "device_id", d -> ((DispatchEventDevice) d).getDeviceId())));
        when(bindingSvc.count(any(Wrapper.class))).thenAnswer(inv ->
                (long) query(bindings, inv.getArgument(0), Map.of(
                        "event_id", d -> ((DispatchEventDevice) d).getEventId(),
                        "device_id", d -> ((DispatchEventDevice) d).getDeviceId())).size());
        when(topicSvc.list(any(Wrapper.class))).thenAnswer(inv -> query(topicDevices, inv.getArgument(0), Map.of(
                "event_id", d -> ((DispatchTopicDevice) d).getEventId(),
                "device_id", d -> ((DispatchTopicDevice) d).getDeviceId())));
        when(strategySvc.list(any(Wrapper.class))).thenAnswer(inv -> query(strategies, inv.getArgument(0), Map.of(
                "event_id", d -> ((EventStrategy) d).getEventId(),
                "strategy_type", d -> ((EventStrategy) d).getStrategyType())));
        when(projectSvc.getById(any(java.io.Serializable.class))).thenAnswer(inv -> project());
        when(poolSvc.update(any(Wrapper.class))).thenAnswer(inv -> {
            LambdaUpdateWrapper<DispatchDevicePool> w = inv.getArgument(0);
            applyStatusUpdate(w);
            return lastUpdateAffected > 0;
        });
    }

    // ---------------------------------------------------------------- 构造数据的便捷方法

    DispatchDevicePool addDevice(long id, ProjectAccountStatusEnum status, int opNum) {
        DispatchDevicePool d = new DispatchDevicePool();
        d.setProjectId(PROJECT_ID);
        d.setDeviceId(String.valueOf(id));
        d.setDeviceIp("10.0.0." + id);
        d.setAccountStatus(status);
        d.setOperationNum(opNum);
        pool.add(d);
        return d;
    }

    DispatchJobTask addTask(long deviceId, Long eventId, TaskStatusEnum status, LocalDateTime trigger, LocalDateTime finish) {
        DispatchJobTask t = new DispatchJobTask();
        t.setProjectId(PROJECT_ID);
        t.setEventId(eventId);
        t.setDeviceId(deviceId);
        t.setDeviceIp("10.0.0." + deviceId);
        t.setTaskStatus(status);
        t.setTriggerTime(trigger);
        t.setFinishTime(finish);
        tasks.add(t);
        return t;
    }

    void bind(long deviceId) {
        DispatchEventDevice b = new DispatchEventDevice();
        b.setEventId(EVENT_ID);
        b.setProjectId(PROJECT_ID);
        b.setDeviceId(deviceId);
        bindings.add(b);
    }

    void topicBind(long deviceId) {
        DispatchTopicDevice t = new DispatchTopicDevice();
        t.setEventId(EVENT_ID);
        t.setDeviceId(String.valueOf(deviceId));
        topicDevices.add(t);
    }

    void strategy(EventStrategyEnum type, Map<String, Object> content) {
        EventStrategy s = new EventStrategy();
        s.setEventId(EVENT_ID);
        s.setStrategyType(type);
        s.setContent(content);
        strategies.add(s);
    }

    DispatchEvent event(EventTypeEnum triggerType) {
        DispatchEvent e = new DispatchEvent();
        e.setId(EVENT_ID);
        e.setProjectId(PROJECT_ID);
        e.setTriggerType(triggerType);
        return e;
    }

    DispatchProject project() {
        DispatchProject p = new DispatchProject();
        p.setId(PROJECT_ID);
        p.setProjectName("p");
        return p;
    }

    ProjectAccountStatusEnum statusOf(long id) {
        return pool.stream().filter(d -> d.getDeviceId().equals(String.valueOf(id)))
                .findFirst().orElseThrow().getAccountStatus();
    }

    /** 指向本假库任务表的「设备是否忙」统一入口。 */
    DeviceBusyPolicy busyPolicy() {
        DeviceBusyPolicy p = new DeviceBusyPolicy();
        inject(p, "dispatchJobTaskRepository", taskRepo);
        return p;
    }

    /** 设备状态统一入口（重构后使用）；publisher 用来断言推送。 */
    DeviceStatusService statusService(org.springframework.context.ApplicationEventPublisher publisher) {
        DeviceStatusService s = new DeviceStatusService();
        inject(s, "dispatchDevicePoolRepository", poolRepo);
        inject(s, "eventPublisher", publisher);
        return s;
    }

    static void inject(Object target, String field, Object value) {
        try {
            Field f = target.getClass().getDeclaredField(field);
            f.setAccessible(true);
            f.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------------------------------------------------------------- Wrapper 解释器

    private static final Pattern PARAM = Pattern.compile("MPGENVAL\\d+");
    private static final Pattern COND = Pattern.compile(
            "(\\w+) (=|<>|>|IN|IS NOT NULL)(?: #\\{[^}]*?(MPGENVAL\\d+)\\}| \\(([^)]*)\\))?");

    @SuppressWarnings({"unchecked", "rawtypes"})
    private <T> List<T> query(List<T> source, Wrapper<?> w, Map<String, Function<Object, Object>> cols) {
        AbstractWrapper aw = (AbstractWrapper) w;
        String seg = aw.getSqlSegment();
        Map<String, Object> params = aw.getParamNameValuePairs();
        String orderBy = null;
        int ob = seg.indexOf("ORDER BY");
        if (ob >= 0) {
            orderBy = seg.substring(ob + "ORDER BY".length()).trim();
            seg = seg.substring(0, ob);
        }
        List<T> out = new ArrayList<>(source);
        Matcher m = COND.matcher(seg);
        while (m.find()) {
            String col = m.group(1);
            String op = m.group(2);
            Function<Object, Object> getter = cols.get(col);
            if (getter == null) {
                throw new IllegalStateException("FakeDispatchDb 不支持列 " + col + " 于 " + seg);
            }
            switch (op) {
                case "=" -> {
                    String expect = String.valueOf(params.get(m.group(3)));
                    out = out.stream().filter(d -> expect.equals(String.valueOf(getter.apply(d)))).collect(Collectors.toList());
                }
                case "<>" -> {
                    String expect = String.valueOf(params.get(m.group(3)));
                    out = out.stream().filter(d -> !expect.equals(String.valueOf(getter.apply(d)))).collect(Collectors.toList());
                }
                case ">" -> {
                    Comparable expect = (Comparable) params.get(m.group(3));
                    out = out.stream().filter(d -> {
                        Object v = getter.apply(d);
                        return v != null && ((Comparable) v).compareTo(expect) > 0;
                    }).collect(Collectors.toList());
                }
                case "IS NOT NULL" -> out = out.stream().filter(d -> getter.apply(d) != null).collect(Collectors.toList());
                case "IN" -> {
                    Set<String> in = PARAM.matcher(m.group(4)).results()
                            .map(r -> String.valueOf(params.get(r.group())))
                            .collect(Collectors.toSet());
                    out = out.stream().filter(d -> in.contains(String.valueOf(getter.apply(d)))).collect(Collectors.toList());
                }
                default -> throw new IllegalStateException(op);
            }
        }
        if (orderBy != null) {
            String[] parts = orderBy.split(" ");
            Function<Object, Object> getter = cols.get(parts[0]);
            Comparator<T> cmp = Comparator.comparing(d -> (Comparable) getter.apply(d));
            if (orderBy.endsWith("DESC")) cmp = cmp.reversed();
            out.sort(cmp);
        }
        return out;
    }

    /** 按 update wrapper 里的 where 条件（project_id / device_id / account_id / id / account_status）模拟 UPDATE ... SET account_status。 */
    private void applyStatusUpdate(LambdaUpdateWrapper<DispatchDevicePool> w) {
        Map<String, Object> params = w.getParamNameValuePairs();
        Matcher set = Pattern.compile("account_status=#\\{[^}]*?(MPGENVAL\\d+)\\}").matcher(w.getSqlSet());
        if (!set.find()) throw new IllegalStateException("update 缺少 account_status set: " + w.getSqlSet());
        String status = String.valueOf(params.get(set.group(1)));
        List<DispatchDevicePool> matched = new ArrayList<>(query(pool, w, POOL_COLS));
        List<String> ids = new ArrayList<>();
        for (DispatchDevicePool d : matched) ids.add(d.getDeviceId());
        updateCalls++;
        statusUpdates.add(new LinkedHashMap.SimpleEntry<>(ids, status));
        for (DispatchDevicePool d : matched) {
            d.setAccountStatus(ProjectAccountStatusEnum.valueOf(status));
        }
        lastUpdateAffected = matched.size();
    }
}
