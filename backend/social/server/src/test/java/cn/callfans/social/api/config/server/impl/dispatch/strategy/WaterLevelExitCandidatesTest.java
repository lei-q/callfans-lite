package cn.callfans.social.api.config.server.impl.dispatch.strategy;

import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.server.impl.dispatch.EventExecutionService;
import cn.callfans.social.api.config.server.mapper.DynamicFormMapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 回归测试：{@code WaterLevelTaskManager.performWaterLevelExit} 中"候选设备数"必须能正确选中
 * 当前活跃且无任何 IN_EXECUTION 任务的设备。
 *
 * <p>问题日志：{@code 水位离场: projectId=107, excess=3, exitCount=0, 候选数=0, 活动设备=1,
 * 任意任务执行中=0} —— 1 活动设备 + 0 执行中任务，但候选数=0，{@code exitCandidates} 被错误清空。
 *
 * <p>本测试复现该场景并验证修复后 {@code executeScriptsBatch} 收到 1 台设备 ID。
 */
class WaterLevelExitCandidatesTest {

    private WaterLevelTaskManager waterLevelTaskManager;

    private DispatchDevicePoolRepository dispatchDevicePoolRepository;
    private DispatchJobTaskRepository dispatchJobTaskRepository;
    private DynamicFormMapper dynamicFormMapper;
    private EventExecutionService eventExecutionService;

    private IService<DispatchDevicePool> devicePoolSvc;
    private IService<DispatchJobTask> jobTaskSvc;

    @BeforeEach
    void setUp() throws Exception {
        waterLevelTaskManager = new WaterLevelTaskManager();

        dispatchDevicePoolRepository = mock(DispatchDevicePoolRepository.class);
        dispatchJobTaskRepository = mock(DispatchJobTaskRepository.class);
        dynamicFormMapper = mock(DynamicFormMapper.class);
        eventExecutionService = mock(EventExecutionService.class);

        setField(waterLevelTaskManager, "dispatchDevicePoolRepository", dispatchDevicePoolRepository);
        setField(waterLevelTaskManager, "jobTaskRepository", dispatchJobTaskRepository);
        setField(waterLevelTaskManager, "dynamicFormMapper", dynamicFormMapper);
        setField(waterLevelTaskManager, "eventExecutionService", eventExecutionService);

        devicePoolSvc = mock(IService.class);
        jobTaskSvc = mock(IService.class);
        lenient().when(dispatchDevicePoolRepository.getService()).thenReturn(devicePoolSvc);
        lenient().when(dispatchJobTaskRepository.getService()).thenReturn(jobTaskSvc);

        primeLambdaCache(DispatchDevicePool.class);
        primeLambdaCache(DispatchJobTask.class);
        primeLambdaCache(DynamicForm.class);
    }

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

    private DispatchProject newProject() {
        DispatchProject project = new DispatchProject();
        project.setId(107L);
        project.setAppId("1");
        project.setProjectName("proj-107");
        return project;
    }

    private DispatchDevicePool newActivePool(String deviceId) {
        DispatchDevicePool p = new DispatchDevicePool();
        p.setProjectId(107L);
        p.setDeviceId(deviceId);
        p.setAccountStatus(ProjectAccountStatusEnum.ACTIVE);
        return p;
    }

    private DynamicForm newLcForm() {
        DynamicForm f = new DynamicForm();
        f.setId(1L);
        f.setProgramName("LC离场");
        f.setProgramCategory(MobileTaskCategory.LC);
        return f;
    }

    @Test
    @DisplayName("水位离场: 1 active device + 0 IN_EXECUTION 任务 → 1 候选 + executeScriptsBatch 收到 1 台")
    void oneActiveDevice_noInExecTasks_picksOneCandidate() throws Exception {
        DispatchProject project = newProject();

        lenient().when(devicePoolSvc.list(any(Wrapper.class)))
                .thenReturn(List.of(newActivePool("123")));

        lenient().when(jobTaskSvc.list(any(Wrapper.class))).thenReturn(Collections.emptyList());

        lenient().when(dynamicFormMapper.selectList(any(Wrapper.class))).thenReturn(List.of(newLcForm()));

        Method m = WaterLevelTaskManager.class.getDeclaredMethod(
                "performWaterLevelExit", DispatchProject.class, int.class, int.class);
        m.setAccessible(true);
        m.invoke(waterLevelTaskManager, project, 10, 7);

        ArgumentCaptor<List<String>> captor = ArgumentCaptor.forClass(List.class);
        verify(eventExecutionService).executeScriptsBatch(
                any(DispatchProject.class), any(DynamicForm.class), captor.capture(), any(EventTypeEnum.class));
        List<String> toExit = captor.getValue();
        assertEquals(1, toExit.size(), "1 active + 0 IN_EXECUTION 任务应至少选中 1 台设备");
        assertEquals("123", toExit.get(0));
    }

    @Test
    @DisplayName("水位离场: 1 active device + 1 IN_EXECUTION 任务 → 0 候选,不触发 executeScriptsBatch")
    void oneActiveDevice_oneInExecTask_picksZeroCandidates() throws Exception {
        DispatchProject project = newProject();

        lenient().when(devicePoolSvc.list(any(Wrapper.class)))
                .thenReturn(List.of(newActivePool("123")));

        DispatchJobTask running = new DispatchJobTask();
        running.setId(1L);
        running.setProjectId(107L);
        running.setDeviceId(123L);
        running.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
        running.setTriggerType(EventTypeEnum.EVENT);
        lenient().when(jobTaskSvc.list(any(Wrapper.class))).thenReturn(List.of(running));

        lenient().when(dynamicFormMapper.selectList(any(Wrapper.class))).thenReturn(List.of(newLcForm()));

        Method m = WaterLevelTaskManager.class.getDeclaredMethod(
                "performWaterLevelExit", DispatchProject.class, int.class, int.class);
        m.setAccessible(true);
        m.invoke(waterLevelTaskManager, project, 10, 7);

        verify(eventExecutionService, never()).executeScriptsBatch(
                any(DispatchProject.class), any(DynamicForm.class), anyList(), any(EventTypeEnum.class));
    }
}