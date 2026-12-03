package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.forest.vo.rpa.GetTasksVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTimeout;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 回归测试：紧急终止项目时，{@code waitRunningRpaTasksToTerminal} 必须等到所有 rpaJobId 在
 * RPA 真实端进入终态，才放行触发 {@code triggerExitScriptForActiveDevicesOnTerminate}。
 * <p>
 * 修复前：{@code rpaClient.cancelJob} 是 fire-and-forget，离场脚本与"还在跑原任务"的设备
 * 挤占执行槽位 → 离场失败。
 * <p>
 * 修复后：先轮询 {@code rpaClient.getTasks(rpaJobId)} 查询每个 rpaJobId 的真实 state，
 * 等待 state 进入终态（{@code SUCCESSFUL/FAILED/CANCELED/TIMEOUT}）后再触发离场。
 * <p>
 * 注：该方法已从 {@code DispatchCoreServiceImpl} 搬到 {@link RiskControlExitSupport}（现为 public），
 * 测试对象与反射目标同步指向新位置，用例与期望值不变。
 */
class DispatchCoreServiceTerminateExitTest {

    private RiskControlExitSupport dispatchCoreService;
    private DispatchJobTaskRepository dispatchJobTaskRepository;
    private RpaClient rpaClient;

    private IService<DispatchJobTask> jobTaskSvc;

    @BeforeEach
    void setUp() throws Exception {
        dispatchCoreService = new RiskControlExitSupport();
        dispatchJobTaskRepository = mock(DispatchJobTaskRepository.class);
        rpaClient = mock(RpaClient.class);

        setField(dispatchCoreService, "dispatchJobTaskRepository", dispatchJobTaskRepository);
        setField(dispatchCoreService, "rpaClient", rpaClient);

        jobTaskSvc = mock(IService.class);
        lenient().when(dispatchJobTaskRepository.getService()).thenReturn(jobTaskSvc);

        // MyBatis-Plus 在测试环境没有 Spring 时会因 lambda 缓存缺失而抛 RuntimeException。
        // 这里通过反射预先往 COLUMN_CACHE_MAP 注入 DispatchJobTask 实体每个字段的 ColumnCache stub,
        // 让 LambdaUtils 走缓存路径而不是去 rebuild（与 DispatchJobTaskWriterTest 一致）。
        primeLambdaCache(cn.callfans.social.api.config.api.entities.DispatchJobTask.class);
    }

    /**
     * 反射注入 MyBatis-Plus lambda 缓存:
     * 拷贝自 {@code DispatchJobTaskWriterTest#primeLambdaCache},让 unit test 不依赖 Spring 容器。
     */
    @SuppressWarnings("unchecked")
    private static void primeLambdaCache(Class<?> entity) {
        try {
            java.lang.reflect.Field cacheField = Class.forName("com.baomidou.mybatisplus.core.toolkit.LambdaUtils")
                    .getDeclaredField("COLUMN_CACHE_MAP");
            cacheField.setAccessible(true);
            java.util.Map<String, java.util.Map<String, com.baomidou.mybatisplus.core.toolkit.support.ColumnCache>> cache =
                    (java.util.Map<String, java.util.Map<String, com.baomidou.mybatisplus.core.toolkit.support.ColumnCache>>) cacheField.get(null);
            java.util.Map<String, com.baomidou.mybatisplus.core.toolkit.support.ColumnCache> inner = new java.util.HashMap<>();
            for (java.lang.reflect.Field f : entity.getDeclaredFields()) {
                String name = f.getName();
                String key = com.baomidou.mybatisplus.core.toolkit.LambdaUtils.formatKey(name);
                inner.put(key, new com.baomidou.mybatisplus.core.toolkit.support.ColumnCache(
                        name, name + " AS " + name));
            }
            cache.put(entity.getName(), inner);
        } catch (Exception ex) {
            throw new RuntimeException("反射注入 MyBatis-Plus lambda 缓存失败", ex);
        }
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private Method getWaitMethod() throws NoSuchMethodException {
        Method m = RiskControlExitSupport.class
                .getDeclaredMethod("waitRunningRpaTasksToTerminal", String.class);
        m.setAccessible(true);
        return m;
    }

    private DispatchJobTask newTask(long id, long projectId, String rpaJobId) {
        DispatchJobTask t = new DispatchJobTask();
        t.setId(id);
        t.setProjectId(projectId);
        t.setRpaJobId(rpaJobId);
        return t;
    }

    private GetTasksVo buildGetTasksVo(String state) {
        GetTasksVo vo = new GetTasksVo();
        List<GetTasksVo.RpaTask> tasks = new ArrayList<>();
        GetTasksVo.RpaTask rt = new GetTasksVo.RpaTask();
        rt.setState(state);
        tasks.add(rt);
        vo.setResults(tasks);
        return vo;
    }

    @Test
    @DisplayName("紧急终止: 项目无rpaJobId关联任务 → 立即跳过,不查RPA")
    void waitRunningRpaTasksToTerminal_noTasks_skipsImmediately() throws Exception {
        when(jobTaskSvc.list(any(Wrapper.class))).thenReturn(List.of());

        Method m = getWaitMethod();
        assertTimeout(Duration.ofSeconds(5), () -> {
            m.invoke(dispatchCoreService, "100");
        });

        // 没有rpaJobId就不应该去查RPA
        verify(rpaClient, never()).getTasks(anyString());
    }

    @Test
    @DisplayName("紧急终止: rpaJobId首次查询已CANCELED → 第一轮poll后立即放行")
    void waitRunningRpaTasksToTerminal_alreadyCanceled_exitsAfterFirstPoll() throws Exception {
        DispatchJobTask t1 = newTask(1L, 100L, "rpa-1");
        DispatchJobTask t2 = newTask(2L, 100L, "rpa-2");
        when(jobTaskSvc.list(any(Wrapper.class))).thenReturn(List.of(t1, t2));
        when(rpaClient.getTasks("rpa-1")).thenReturn(buildGetTasksVo(RunProcessVo.State.CANCELED));
        when(rpaClient.getTasks("rpa-2")).thenReturn(buildGetTasksVo(RunProcessVo.State.SUCCESSFUL));

        Method m = getWaitMethod();
        assertTimeout(Duration.ofSeconds(5), () -> {
            m.invoke(dispatchCoreService, "100");
        });

        // 第一轮 sleep 后查 1 次,所以每个rpaJobId至少被查 1 次
        verify(rpaClient, atLeastOnce()).getTasks("rpa-1");
        verify(rpaClient, atLeastOnce()).getTasks("rpa-2");
    }

    @Test
    @DisplayName("紧急终止: rpaJobId从Running变为Canceled → 多轮poll后才放行")
    void waitRunningRpaTasksToTerminal_runningThenCanceled_waitsAndExits() throws Exception {
        DispatchJobTask t1 = newTask(1L, 100L, "rpa-1");
        when(jobTaskSvc.list(any(Wrapper.class))).thenReturn(List.of(t1));
        // 第一次返回Running → pending保留;第二次返回Canceled → 移除
        when(rpaClient.getTasks("rpa-1"))
                .thenReturn(buildGetTasksVo(RunProcessVo.State.RUNNING))
                .thenReturn(buildGetTasksVo(RunProcessVo.State.CANCELED));

        Method m = getWaitMethod();
        assertTimeout(Duration.ofSeconds(5), () -> {
            m.invoke(dispatchCoreService, "100");
        });

        // 至少查 2 次:第一次Running,第二次Canceled
        verify(rpaClient, atLeast(2)).getTasks("rpa-1");
    }

    @Test
    @DisplayName("紧急终止: rpaJobId查询不到(已被RPA清理) → 视为完成,直接放行")
    void waitRunningRpaTasksToTerminal_rpaTaskNotFound_treatsAsDone() throws Exception {
        DispatchJobTask t1 = newTask(1L, 100L, "rpa-1");
        when(jobTaskSvc.list(any(Wrapper.class))).thenReturn(List.of(t1));
        when(rpaClient.getTasks("rpa-1")).thenReturn(null);

        Method m = getWaitMethod();
        assertTimeout(Duration.ofSeconds(5), () -> {
            m.invoke(dispatchCoreService, "100");
        });

        // 第一轮poll后查 1 次就发现查不到 → 放行
        verify(rpaClient, atLeastOnce()).getTasks("rpa-1");
    }

    @Test
    @DisplayName("紧急终止: rpaJobId查询异常 → 保持pending,下一轮再试")
    void waitRunningRpaTasksToTerminal_rpaThrows_keepsPolling() throws Exception {
        DispatchJobTask t1 = newTask(1L, 100L, "rpa-1");
        when(jobTaskSvc.list(any(Wrapper.class))).thenReturn(List.of(t1));
        // 第一次抛异常,第二次返回Canceled
        when(rpaClient.getTasks("rpa-1"))
                .thenThrow(new RuntimeException("RPA不可达"))
                .thenReturn(buildGetTasksVo(RunProcessVo.State.CANCELED));

        Method m = getWaitMethod();
        assertTimeout(Duration.ofSeconds(5), () -> {
            m.invoke(dispatchCoreService, "100");
        });

        // 至少查 2 次:第一次异常,第二次Canceled
        verify(rpaClient, atLeast(2)).getTasks("rpa-1");
    }

    @Test
    @DisplayName("紧急终止: projectId非Long → 解析失败,跳过等待")
    void waitRunningRpaTasksToTerminal_invalidProjectId_skips() throws Exception {
        Method m = getWaitMethod();
        assertTimeout(Duration.ofSeconds(5), () -> {
            m.invoke(dispatchCoreService, "not-a-number");
        });

        // projectId 解析失败,直接退出,不去查jobTask
        verify(jobTaskSvc, never()).list(any(Wrapper.class));
        verify(rpaClient, never()).getTasks(anyString());
    }
}
