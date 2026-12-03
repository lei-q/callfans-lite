package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchJobTaskLog;
import cn.callfans.social.api.config.api.enums.JobTaskLogOperationEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskLogRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link DispatchJobTaskWriter} 写入门面单测：
 * 1) save 一定写 1 条 CREATE 日志
 * 2) updateById 状态变更才记日志
 * 3) updateById 仅 rpaJobId 回填（状态不变）不记日志
 * 4) batchCancelByIds 为每条记 UPDATE 且 taskStatus=CANCEL
 * 5) 日志写入失败不影响主表（不冒泡）
 * 6) removeByWrapper 连同软删日志
 */
class DispatchJobTaskWriterTest {

    private DispatchJobTaskWriter writer;
    private DispatchJobTaskRepository jobTaskRepository;
    private DispatchJobTaskLogRepository jobTaskLogRepository;

    private BaseMapper<DispatchJobTask> jobTaskMapper;
    private IService<DispatchJobTask> jobTaskSvc;
    private BaseMapper<DispatchJobTaskLog> logMapper;
    private IService<DispatchJobTaskLog> logSvc;

    @BeforeEach
    void setUp() throws Exception {
        writer = new DispatchJobTaskWriter();
        jobTaskRepository = mock(DispatchJobTaskRepository.class);
        jobTaskLogRepository = mock(DispatchJobTaskLogRepository.class);

        setField(writer, "dispatchJobTaskRepository", jobTaskRepository);
        setField(writer, "dispatchJobTaskLogRepository", jobTaskLogRepository);

        jobTaskMapper = mock(BaseMapper.class);
        jobTaskSvc = mock(IService.class);
        logMapper = mock(BaseMapper.class);
        logSvc = mock(IService.class);
        lenient().when(jobTaskRepository.getMapper()).thenReturn(jobTaskMapper);
        lenient().when(jobTaskRepository.getService()).thenReturn(jobTaskSvc);
        lenient().when(jobTaskLogRepository.getMapper()).thenReturn(logMapper);
        lenient().when(jobTaskLogRepository.getService()).thenReturn(logSvc);

        // 主表写成功默认（mock(DispatchJobTaskRepository.class) 会直接拦截 save/updateById/delById，
        // 不走 BaseRepositoryImpl 的实现 —— 必须直接 stub 仓库方法）
        lenient().when(jobTaskRepository.save(any())).thenReturn(1);
        lenient().when(jobTaskRepository.updateById(any())).thenReturn(1);
        lenient().when(jobTaskRepository.delById(any())).thenReturn(1);
        lenient().when(jobTaskRepository.list(any(Wrapper.class))).thenReturn(new ArrayList<>());
        // mapper / service mock 也照样 stub，方便验证内部确实走到了 mapper.insert / service.saveBatch
        lenient().when(jobTaskMapper.insert(any())).thenReturn(1);
        lenient().when(jobTaskMapper.updateById(any())).thenReturn(1);
        lenient().when(jobTaskMapper.deleteById(any())).thenReturn(1);
        lenient().when(jobTaskSvc.saveBatch(anyList())).thenReturn(true);
        lenient().when(jobTaskSvc.remove(any(Wrapper.class))).thenReturn(true);
        lenient().when(jobTaskSvc.getById(any())).thenReturn(null);

        // 日志写成功默认 —— 同样直接 stub 仓库方法
        lenient().when(jobTaskLogRepository.save(any())).thenReturn(1);
        lenient().when(jobTaskLogRepository.saveBatch(anyList())).thenReturn(true);
        lenient().when(jobTaskLogRepository.delBatch(any(Wrapper.class))).thenReturn(true);
        lenient().when(logMapper.insert(any())).thenReturn(1);
        lenient().when(logSvc.saveBatch(anyList())).thenReturn(true);
        lenient().when(logSvc.remove(any(Wrapper.class))).thenReturn(true);

        // MyBatis-Plus 在测试环境没有 Spring 时会因 lambda 缓存缺失而抛 RuntimeException。
        // 这里通过反射预先往 COLUMN_CACHE_MAP 注入两个实体每个字段的 ColumnCache stub，
        // 让 LambdaUtils 走缓存路径而不是去 rebuild（生产路径里由 MybatisPlus 的 Spring 引导自动填充）。
        try {
            java.lang.reflect.Field cacheField = Class.forName("com.baomidou.mybatisplus.core.toolkit.LambdaUtils")
                    .getDeclaredField("COLUMN_CACHE_MAP");
            cacheField.setAccessible(true);
            @SuppressWarnings("unchecked")
            java.util.Map<String, java.util.Map<String, com.baomidou.mybatisplus.core.toolkit.support.ColumnCache>> cache =
                    (java.util.Map<String, java.util.Map<String, com.baomidou.mybatisplus.core.toolkit.support.ColumnCache>>) cacheField.get(null);
            primeLambdaCache(cache, cn.callfans.social.api.config.api.entities.DispatchJobTask.class);
            primeLambdaCache(cache, cn.callfans.social.api.config.api.entities.DispatchJobTaskLog.class);
        } catch (Exception ex) {
            throw new RuntimeException("反射注入 MyBatis-Plus lambda 缓存失败", ex);
        }
    }

    private static void primeLambdaCache(
            java.util.Map<String, java.util.Map<String, com.baomidou.mybatisplus.core.toolkit.support.ColumnCache>> cache,
            Class<?> entity) {
        java.util.Map<String, com.baomidou.mybatisplus.core.toolkit.support.ColumnCache> inner = new java.util.HashMap<>();
        for (java.lang.reflect.Field f : entity.getDeclaredFields()) {
            String name = f.getName();
            // MyBatis-Plus 把字段名格式化为大写作为 map 的 key
            String key = com.baomidou.mybatisplus.core.toolkit.LambdaUtils.formatKey(name);
            // stub 1:1 映射（column 名 = field 名，columnSelect = column + " AS " + column）
            inner.put(key, new com.baomidou.mybatisplus.core.toolkit.support.ColumnCache(
                    name, name + " AS " + name));
        }
        cache.put(entity.getName(), inner);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private DispatchJobTask newTask(Long id, TaskStatusEnum status) {
        DispatchJobTask t = new DispatchJobTask();
        t.setId(id);
        t.setProjectId(100L);
        t.setTaskName("task-" + id);
        t.setTaskStatus(status);
        t.setTriggerType(cn.callfans.social.api.config.api.enums.EventTypeEnum.EVENT);
        t.setTriggerTime(LocalDateTime.now());
        return t;
    }

    @Test
    void save_shouldAppendCreateLog() {
        DispatchJobTask t = newTask(null, TaskStatusEnum.IN_EXECUTION);

        int rows = writer.save(t);

        assertEquals(1, rows);
        ArgumentCaptor<DispatchJobTaskLog> captor = ArgumentCaptor.forClass(DispatchJobTaskLog.class);
        verify(jobTaskLogRepository, times(1)).save(captor.capture());
        DispatchJobTaskLog logRow = captor.getValue();
        assertEquals(JobTaskLogOperationEnum.CREATE, logRow.getOperationType());
        assertNull(logRow.getBeforeStatus(), "CREATE 日志的 beforeStatus 应为 null");
        assertEquals(TaskStatusEnum.IN_EXECUTION, logRow.getTaskStatus());
        assertEquals(Long.valueOf(100L), logRow.getProjectId());
    }

    @Test
    void updateById_withStatusChange_shouldAppendUpdateLog() {
        // 库中现值 IN_EXECUTION
        when(jobTaskRepository.getById(10L)).thenReturn(newTask(10L, TaskStatusEnum.IN_EXECUTION));

        DispatchJobTask t = newTask(10L, TaskStatusEnum.SUCCESS);
        int rows = writer.updateById(t);

        assertEquals(1, rows);
        ArgumentCaptor<DispatchJobTaskLog> captor = ArgumentCaptor.forClass(DispatchJobTaskLog.class);
        verify(jobTaskLogRepository, times(1)).save(captor.capture());
        DispatchJobTaskLog logRow = captor.getValue();
        assertEquals(JobTaskLogOperationEnum.UPDATE, logRow.getOperationType());
        assertEquals(TaskStatusEnum.IN_EXECUTION, logRow.getBeforeStatus());
        assertEquals(TaskStatusEnum.SUCCESS, logRow.getTaskStatus());
    }

    @Test
    void updateById_statusUnchanged_shouldNotAppendLog() {
        // 库中现值 IN_EXECUTION，回写仅 rpaJobId —— 状态不变
        when(jobTaskRepository.getById(20L)).thenReturn(newTask(20L, TaskStatusEnum.IN_EXECUTION));

        DispatchJobTask t = newTask(20L, TaskStatusEnum.IN_EXECUTION);
        t.setRpaJobId("rpa-xyz");
        int rows = writer.updateById(t);

        assertEquals(1, rows);
        verify(jobTaskLogRepository, never()).save(any(DispatchJobTaskLog.class));
    }

    @Test
    void updateById_explicitBeforeSameAsAfter_shouldNotAppendLog() {
        DispatchJobTask t = newTask(30L, TaskStatusEnum.IN_EXECUTION);
        t.setRpaJobId("rpa-zzz");
        int rows = writer.updateById(t, TaskStatusEnum.IN_EXECUTION);

        assertEquals(1, rows);
        // 显式给 before 且与 after 一致 → 不记日志，且省掉回读
        verify(jobTaskRepository, never()).getById(any());
        verify(jobTaskLogRepository, never()).save(any(DispatchJobTaskLog.class));
    }

    @Test
    void updateById_logWriteThrows_shouldNotPropagate() {
        when(jobTaskRepository.getById(40L)).thenReturn(newTask(40L, TaskStatusEnum.IN_EXECUTION));
        doThrow(new RuntimeException("log table down")).when(jobTaskLogRepository).save(any(DispatchJobTaskLog.class));

        DispatchJobTask t = newTask(40L, TaskStatusEnum.FAIL);

        int rows = writer.updateById(t); // 必须不抛

        assertEquals(1, rows, "主表写入仍应成功，日志失败被吞掉");
    }

    @Test
    void batchCancelByIds_shouldAppendUpdateLogPerRow() {
        // 快照：2 条 IN_EXECUTION + 1 条 BE_EXECUTED
        DispatchJobTask a = newTask(1L, TaskStatusEnum.IN_EXECUTION);
        DispatchJobTask b = newTask(2L, TaskStatusEnum.IN_EXECUTION);
        DispatchJobTask c = newTask(3L, TaskStatusEnum.BE_EXECUTED);
        when(jobTaskRepository.list(any(Wrapper.class)))
                .thenReturn(new ArrayList<>(List.of(a, b, c)));

        LocalDateTime now = LocalDateTime.now();
        writer.batchCancelByIds(List.of(1L, 2L, 3L), now);

        ArgumentCaptor<List<DispatchJobTaskLog>> captor = ArgumentCaptor.forClass(List.class);
        verify(jobTaskLogRepository, times(1)).saveBatch(captor.capture());
        List<DispatchJobTaskLog> logs = captor.getValue();
        assertEquals(3, logs.size());
        for (DispatchJobTaskLog logRow : logs) {
            assertEquals(JobTaskLogOperationEnum.UPDATE, logRow.getOperationType());
            assertEquals(TaskStatusEnum.CANCEL, logRow.getTaskStatus());
            assertEquals(now, logRow.getFinishTime());
            assertNotNull(logRow.getBeforeStatus(), "每条日志都必须有准确的 beforeStatus");
            assertTrue(logRow.getBeforeStatus() == TaskStatusEnum.IN_EXECUTION
                    || logRow.getBeforeStatus() == TaskStatusEnum.BE_EXECUTED);
        }
    }

    @Test
    void removeById_shouldSoftDeleteLogs() {
        int rows = writer.removeById(99L);

        assertEquals(1, rows);
        // log delBatch 应被调用一次（清理由该 jobTaskId 的日志）
        verify(jobTaskLogRepository, times(1)).delBatch(any(Wrapper.class));
    }

    @Test
    void removeByWrapper_shouldDeleteMainAndSoftDeleteLogs() {
        // 快照：2 个 id
        DispatchJobTask a = newTask(11L, TaskStatusEnum.IN_EXECUTION);
        DispatchJobTask b = newTask(22L, TaskStatusEnum.IN_EXECUTION);
        when(jobTaskRepository.list(any(Wrapper.class)))
                .thenReturn(new ArrayList<>(List.of(a, b)));

        boolean removed = writer.removeByWrapper(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, 100L));

        assertTrue(removed);
        // 主表 remove 调过一次（通过 IService）
        verify(jobTaskSvc, times(1)).remove(any(Wrapper.class));
        // 日志 delBatch 调过一次（2 个 id 在一批内）
        verify(jobTaskLogRepository, times(1)).delBatch(any(Wrapper.class));
    }
}