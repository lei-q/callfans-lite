package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.SystemTaskLogRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskRepository;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 回归 {@link MatrixQueryServiceImpl} 的任务状态筛选({@code filterDevicesByTaskStatus})。
 *
 * <p>口径:
 * <ul>
 *   <li>只看<b>最近 7 天</b>内的任务(create_time >= now - 7d),7 天之前的历史任务不参与;</li>
 *   <li>数据源是主表 {@code social_system_task} + 日志表 {@code social_system_task_log}
 *       两条路径合并 —— saveSystemTask 等链路只在日志表写 device_id / task_status,
 *       只查主表会漏掉这部分设备;</li>
 *   <li>语义仍是"设备下任一命中即保留",命中状态不要求是设备最近一条任务。</li>
 * </ul>
 *
 * @author lja
 * @since 2026-11-18
 */
class MatrixQueryServiceImplTaskStatusFilterTest {

    private MatrixQueryServiceImpl service;
    private SystemTaskRepository systemTaskRepository;
    private SystemTaskLogRepository systemTaskLogRepository;

    @BeforeEach
    void setUp() {
        service = new MatrixQueryServiceImpl();
        systemTaskRepository = mock(SystemTaskRepository.class);
        systemTaskLogRepository = mock(SystemTaskLogRepository.class);
        ReflectionTestUtils.setField(service, "systemTaskRepository", systemTaskRepository);
        ReflectionTestUtils.setField(service, "systemTaskLogRepository", systemTaskLogRepository);
        // 纯单测环境没有 Spring,MP 的 lambda 列名缓存不会自动初始化,
        // 手工注册实体元数据,否则构造 Wrapper 时报 "can not find lambda cache"。
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "matrix-test");
        assistant.setCurrentNamespace("matrix-test");
        TableInfoHelper.initTableInfo(assistant, SystemTask.class);
        TableInfoHelper.initTableInfo(assistant, SystemTaskLog.class);
    }

    @Test
    @DisplayName("主表命中:最近 7 天内有 FAIL 任务的设备被保留,其它设备被剔除")
    void keepsDeviceWithMatchingTask() {
        SystemTask task = new SystemTask();
        task.setDeviceId("1");
        task.setTaskStatus(TaskStatusEnum.FAIL);
        when(systemTaskRepository.list(any(Wrapper.class))).thenReturn(List.of(task));
        when(systemTaskLogRepository.list(any(Wrapper.class))).thenReturn(List.of());

        Map<Long, List<MobileDevice>> filtered = ReflectionTestUtils.invokeMethod(
                service, "filterDevicesByTaskStatus",
                Map.of(1L, List.of(device(1L), device(2L))), TaskStatusEnum.FAIL);

        assertEquals(List.of(1L), filtered.get(1L).stream().map(MobileDevice::getId).toList());
    }

    @Test
    @DisplayName("日志表命中(主表 device_id 为 NULL 的链路):设备同样被保留")
    void keepsDeviceMatchedByTaskLog() {
        SystemTaskLog log = new SystemTaskLog();
        log.setDeviceId("2");
        log.setTaskStatus(TaskStatusEnum.FAIL);
        when(systemTaskRepository.list(any(Wrapper.class))).thenReturn(List.of());
        when(systemTaskLogRepository.list(any(Wrapper.class))).thenReturn(List.of(log));

        Map<Long, List<MobileDevice>> filtered = ReflectionTestUtils.invokeMethod(
                service, "filterDevicesByTaskStatus",
                Map.of(1L, List.of(device(1L), device(2L))), TaskStatusEnum.FAIL);

        assertEquals(List.of(2L), filtered.get(1L).stream().map(MobileDevice::getId).toList());
    }

    @Test
    @DisplayName("无任何命中任务:结果为空")
    void noMatchDropsAllDevices() {
        when(systemTaskRepository.list(any(Wrapper.class))).thenReturn(List.of());
        when(systemTaskLogRepository.list(any(Wrapper.class))).thenReturn(List.of());

        Map<Long, List<MobileDevice>> filtered = ReflectionTestUtils.invokeMethod(
                service, "filterDevicesByTaskStatus",
                Map.of(1L, List.of(device(1L))), TaskStatusEnum.FAIL);

        assertTrue(filtered.isEmpty());
    }

    @Test
    @DisplayName("查询带 7 天时间窗:主表与日志表都按 create_time >= now-7d 过滤")
    void scopesQueryToLastSevenDays() {
        when(systemTaskRepository.list(any(Wrapper.class))).thenReturn(List.of());
        when(systemTaskLogRepository.list(any(Wrapper.class))).thenReturn(List.of());

        ReflectionTestUtils.invokeMethod(
                service, "filterDevicesByTaskStatus",
                Map.of(1L, List.of(device(1L))), TaskStatusEnum.FAIL);

        ArgumentCaptor<Wrapper> taskCaptor = ArgumentCaptor.forClass(Wrapper.class);
        verify(systemTaskRepository).list(taskCaptor.capture());
        assertSevenDayCutoff(capturedCutoff(taskCaptor.getValue()), "主表");

        ArgumentCaptor<Wrapper> logCaptor = ArgumentCaptor.forClass(Wrapper.class);
        verify(systemTaskLogRepository).list(logCaptor.capture());
        assertSevenDayCutoff(capturedCutoff(logCaptor.getValue()), "日志表");
    }

    /**
     * 从查询条件的绑定参数里取出时间下界。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private LocalDateTime capturedCutoff(Wrapper wrapper) {
        // 参数是渲染 SQL 片段时才格式化并落到 paramNameValuePairs,先触发一次渲染
        wrapper.getSqlSegment();
        Map<String, Object> params = ((AbstractWrapper<?, ?, ?>) wrapper).getParamNameValuePairs();
        return params.values().stream()
                .filter(LocalDateTime.class::isInstance)
                .map(LocalDateTime.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("查询条件里没有时间下界(create_time >= now-7d)"));
    }

    /** 断言时间下界落在 now-7d 附近(容忍执行耗时)。 */
    private void assertSevenDayCutoff(LocalDateTime cutoff, String which) {
        LocalDateTime expected = LocalDateTime.now().minusDays(7);
        assertTrue(Math.abs(Duration.between(expected, cutoff).toSeconds()) <= 120,
                which + "的时间下界应为 now-7d,实际=" + cutoff);
    }

    private MobileDevice device(Long id) {
        return MobileDevice.builder().id(id).nodeId(1L).build();
    }
}
