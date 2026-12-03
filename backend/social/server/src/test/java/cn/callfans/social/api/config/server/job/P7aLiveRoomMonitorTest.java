package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.ProjectBusinessEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceBusyPolicy;
import cn.callfans.social.api.config.server.impl.dispatch.DeviceStatusService;
import cn.callfans.social.api.config.server.impl.dispatch.RpaExecutionService;
import cn.callfans.social.api.config.server.impl.dispatch.WaterLevelPolicy;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.WaterLevelLogPersistenceService;
import cn.callfans.social.api.config.server.mapper.DynamicFormMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.service.IService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ListOperations;
import org.springframework.data.redis.core.RedisTemplate;

import java.lang.reflect.Field;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** R6：缓存过期 + 入场排队/待执行/执行中 → 不再重复发 RC 入场；无未结束入场时仍会发。 */
class P7aLiveRoomMonitorTest {

    private final cn.callfans.social.api.config.server.impl.dispatch.LambdaCacheSandbox lambdaCache =
            new cn.callfans.social.api.config.server.impl.dispatch.LambdaCacheSandbox();

    @org.junit.jupiter.api.AfterEach
    void restoreLambdaCache() {
        lambdaCache.restore();
    }

    LiveRoomViewerMonitorJobHandler handler;
    IService<DispatchJobTask> taskSvc;
    IService<DispatchDevicePool> poolSvc;
    RpaExecutionService rpa;
    DynamicFormMapper formMapper;
    DispatchProject project;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() throws Exception {
        lambdaCache.install(DispatchJobTask.class, DispatchDevicePool.class, DynamicForm.class, DispatchProject.class);
        handler = new LiveRoomViewerMonitorJobHandler();
        project = new DispatchProject();
        project.setId(100L);
        project.setAppId("5");
        project.setBusiness(ProjectBusinessEnum.LIVE_ROOM_OPERATION);
        project.setProjectStatus(ProjectStatusEnum.EXECUTING);

        DispatchProjectRepository pr = mock(DispatchProjectRepository.class);
        IService<DispatchProject> ps = mock(IService.class);
        lenient().when(pr.getService()).thenReturn(ps);
        lenient().when(ps.getById(any(java.io.Serializable.class))).thenReturn(project);

        DispatchJobTaskRepository tr = mock(DispatchJobTaskRepository.class);
        taskSvc = mock(IService.class);
        lenient().when(tr.getService()).thenReturn(taskSvc);

        DispatchDevicePoolRepository dr = mock(DispatchDevicePoolRepository.class);
        poolSvc = mock(IService.class);
        lenient().when(dr.getService()).thenReturn(poolSvc);

        RedisTemplate<String, Object> redis = mock(RedisTemplate.class);
        ListOperations<String, Object> lo = mock(ListOperations.class);
        lenient().when(redis.opsForList()).thenReturn(lo);
        // 缓存最新一条是 5 分钟前（已过期，超过 1 分钟）
        String stale = "{\"viewerCount\":10,\"timestamp\":" + (System.currentTimeMillis() - 300_000L) + "}";
        lenient().when(lo.range(any(), org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyLong()))
                .thenReturn(List.of(stale));

        rpa = mock(RpaExecutionService.class);
        formMapper = mock(DynamicFormMapper.class);
        DynamicForm rc = new DynamicForm();
        rc.setId(1L);
        rc.setProgramCategory(MobileTaskCategory.RC);
        lenient().when(formMapper.selectList(any(Wrapper.class))).thenReturn(List.of(rc));

        DeviceBusyPolicy busy = mock(DeviceBusyPolicy.class);
        lenient().when(busy.excludeBusy(any())).thenAnswer(i -> i.getArgument(0));

        set("dispatchProjectRepository", pr);
        set("dispatchJobTaskRepository", tr);
        set("dispatchDevicePoolRepository", dr);
        set("redisTemplate", redis);
        set("objectMapper", new ObjectMapper());
        set("rpaExecutionService", rpa);
        set("dynamicFormMapper", formMapper);
        set("deviceBusyPolicy", busy);
        set("deviceStatusService", mock(DeviceStatusService.class));
        set("waterLevelPolicy", mock(WaterLevelPolicy.class));
        set("waterLevelLogPersistenceService", mock(WaterLevelLogPersistenceService.class));

        DispatchDevicePool d = new DispatchDevicePool();
        d.setDeviceId("11");
        d.setAccountStatus(ProjectAccountStatusEnum.IDLE);
        lenient().when(poolSvc.list(any(Wrapper.class))).thenReturn(List.of(d));
    }

    private void set(String name, Object v) throws Exception {
        Field f = LiveRoomViewerMonitorJobHandler.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(handler, v);
    }

    @Test
    @DisplayName("R6 缓存过期 + 上一次入场仍在排队/待执行/执行中 → 本轮不再发入场（旧：守卫被注释，每分钟再发）")
    void pendingEntrySkipsDispatch() {
        when(taskSvc.count(any(Wrapper.class))).thenReturn(1L);   // hasPendingEntryTask → true
        handler.executeCheck(100L);
        verify(rpa, never()).executeEntryScript(any(), any(), any());
    }

    @Test
    @DisplayName("R6 无未结束入场（排队/待执行/执行中均为 0）→ 缓存过期时照常发一次入场")
    void noPendingEntryDispatches() {
        when(taskSvc.count(any(Wrapper.class))).thenReturn(0L);
        handler.executeCheck(100L);
        verify(rpa, times(1)).executeEntryScript(any(), any(), any());
    }

    @Test
    @DisplayName("R6 RC 并发上限 2 仍保留：守卫放行但 IN_EXECUTION 的 RC 已达 2 → 不发")
    void rcUpperLimitStillApplies() {
        when(taskSvc.count(any(Wrapper.class))).thenReturn(0L, 2L); // 第一次 pending=0，第二次 executingRc=2
        handler.executeCheck(100L);
        verify(rpa, never()).executeEntryScript(any(), any(), any());
    }
}
