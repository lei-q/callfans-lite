package cn.callfans.social.api.config.server.impl.task;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.plan.PlanUpdDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleBatchUpdDTO;
import cn.callfans.social.api.config.api.entities.SystemTaskSchedule;
import cn.callfans.social.api.config.api.enums.TaskCategory;
import cn.callfans.social.api.config.api.repository.SystemTaskScheduleRepository;
import com.baomidou.mybatisplus.extension.service.IService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.MessageSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link SystemTaskScheduleAdminServiceImpl#batchUpdateSchedules} 单元测试。
 * <p>
 * 核心回归点：
 * <ul>
 *   <li>批量修改只改任务参数（taskData/title），执行时间等调度字段一律不改；</li>
 *   <li>所选日程任务类型必须一致（programId 优先，programId 为空/0 时退化为 taskType + taskCategory），
 *       不一致抛国际化业务异常且一条都不改。</li>
 * </ul>
 */
class SystemTaskScheduleAdminServiceImplBatchUpdateTest {

    private static final String EXEC_TIME = "2026-12-01 10:00:00";

    private SystemTaskScheduleAdminServiceImpl service;
    private SystemTaskScheduleRepository scheduleRepository;
    private IService<SystemTaskSchedule> scheduleService;
    private MessageSource messageSource;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        service = new SystemTaskScheduleAdminServiceImpl();
        scheduleRepository = mock(SystemTaskScheduleRepository.class);
        scheduleService = mock(IService.class);
        messageSource = mock(MessageSource.class);

        when(scheduleRepository.getService()).thenReturn(scheduleService);
        when(scheduleRepository.findExecutingScheduleIds(anyList())).thenReturn(Collections.emptySet());
        // 国际化文案：测试里直接用 "i18n:<key>" 标识，便于断言走的是哪条 key
        when(messageSource.getMessage(anyString(), any(), anyString(), any(Locale.class)))
                .thenAnswer(inv -> "i18n:" + inv.getArgument(0));

        ReflectionTestUtils.setField(service, "scheduleRepository", scheduleRepository);
        ReflectionTestUtils.setField(service, "messageSource", messageSource);
    }

    @Test
    @DisplayName("日程ID为空: 抛国际化异常, 不查库")
    void emptyIds_throwsI18nException() {
        ScheduleBatchUpdDTO dto = dto(Collections.emptyList());

        BusinessException ex = assertThrows(BusinessException.class, () -> service.batchUpdateSchedules(dto));

        assertTrue(ex.getMessage().contains("schedule.batch.update.ids.required"));
        verify(scheduleRepository, never()).getService();
    }

    @Test
    @DisplayName("只传时间/调度字段: 抛国际化异常, 一条都不改")
    void onlyScheduleFields_throwsI18nException() {
        stubSchedules(schedule(1L, 7L, "LIKE", TaskCategory.NORMAL));

        PlanUpdDTO.UpTaskSchedule ts = new PlanUpdDTO.UpTaskSchedule();
        ts.put("executionTime", EXEC_TIME);
        ts.put("scheduleType", "SINGLE");
        ScheduleBatchUpdDTO dto = new ScheduleBatchUpdDTO();
        dto.setScheduleIds(List.of("1"));
        dto.setTaskSchedule(ts);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.batchUpdateSchedules(dto));

        assertTrue(ex.getMessage().contains("schedule.batch.update.content.required"));
        verify(scheduleRepository, never()).updateScheduleParams(any(), any());
    }

    @Test
    @DisplayName("只传执行延后时间: 允许批量修改")
    void delayRangeOnly_isAllowed() {
        stubSchedules(schedule(1L, 7L, "LIKE", TaskCategory.NORMAL));

        PlanUpdDTO.UpTaskSchedule ts = new PlanUpdDTO.UpTaskSchedule();
        ts.put("delayTimeRange", 10);
        ScheduleBatchUpdDTO dto = new ScheduleBatchUpdDTO();
        dto.setScheduleIds(List.of("1"));
        dto.setTaskSchedule(ts);

        service.batchUpdateSchedules(dto);

        ArgumentCaptor<PlanUpdDTO.UpTaskSchedule> captor = ArgumentCaptor.forClass(PlanUpdDTO.UpTaskSchedule.class);
        verify(scheduleRepository).updateScheduleParams(any(), captor.capture());
        assertEquals(10, captor.getValue().get("delayTimeRange"));
    }

    @Test
    @DisplayName("部分日程不存在: 抛国际化异常, 一条都不改")
    void scheduleNotFound_throwsI18nException() {
        stubSchedules(schedule(1L, 7L, "LIKE", TaskCategory.NORMAL));

        ScheduleBatchUpdDTO dto = dto(Arrays.asList("1", "2"));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.batchUpdateSchedules(dto));

        assertTrue(ex.getMessage().contains("schedule.batch.update.not.found"));
        verify(scheduleRepository, never()).updateScheduleParams(any(), any());
    }

    @Test
    @DisplayName("任务类型不一致(programId 不同): 抛国际化异常, 一条都不改")
    void differentProgramId_throwsI18nException() {
        stubSchedules(
                schedule(1L, 7L, "LIKE", TaskCategory.NORMAL),
                schedule(2L, 8L, "LIKE", TaskCategory.NORMAL));

        ScheduleBatchUpdDTO dto = dto(Arrays.asList("1", "2"));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.batchUpdateSchedules(dto));

        assertTrue(ex.getMessage().contains("schedule.batch.update.task.type.mismatch"));
        verify(scheduleRepository, never()).updateScheduleParams(any(), any());
    }

    @Test
    @DisplayName("programId 为 0 时按 taskType + taskCategory 比较: 不同类型拦截")
    void zeroProgramId_fallsBackToTaskType() {
        stubSchedules(
                schedule(1L, 0L, "LIKE", TaskCategory.NORMAL),
                schedule(2L, 0L, "COMMENT", TaskCategory.NORMAL));

        ScheduleBatchUpdDTO dto = dto(Arrays.asList("1", "2"));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.batchUpdateSchedules(dto));

        assertTrue(ex.getMessage().contains("schedule.batch.update.task.type.mismatch"));
        verify(scheduleRepository, never()).updateScheduleParams(any(), any());
    }

    @Test
    @DisplayName("taskCategory 不同(普通任务/设备重启): 即使 programId 相同也拦截")
    void differentTaskCategory_throwsI18nException() {
        stubSchedules(
                schedule(1L, 7L, "LIKE", TaskCategory.NORMAL),
                schedule(2L, 7L, "LIKE", TaskCategory.DEVICE_RESTART));

        ScheduleBatchUpdDTO dto = dto(Arrays.asList("1", "2"));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.batchUpdateSchedules(dto));

        assertTrue(ex.getMessage().contains("schedule.batch.update.task.type.mismatch"));
    }

    @Test
    @DisplayName("有执行中日程: 抛国际化异常, 一条都不改")
    void executingSchedule_throwsI18nException() {
        stubSchedules(
                schedule(1L, 7L, "LIKE", TaskCategory.NORMAL),
                schedule(2L, 7L, "LIKE", TaskCategory.NORMAL));
        when(scheduleRepository.findExecutingScheduleIds(anyList())).thenReturn(Set.of(2L));

        ScheduleBatchUpdDTO dto = dto(Arrays.asList("1", "2"));

        BusinessException ex = assertThrows(BusinessException.class, () -> service.batchUpdateSchedules(dto));

        assertTrue(ex.getMessage().contains("in.execution.schedule.cannot.delete"));
        verify(scheduleRepository, never()).updateScheduleParams(any(), any());
    }

    @Test
    @DisplayName("同类型批量修改: 逐条提交任务参数, 时间/身份字段被过滤, programId/appId 取库里值")
    void sameType_updatesParamsEachSchedule() {
        SystemTaskSchedule s1 = schedule(1L, 7L, "LIKE", TaskCategory.NORMAL);
        s1.setAppId(70L);
        SystemTaskSchedule s2 = schedule(2L, 7L, "LIKE", TaskCategory.NORMAL);
        s2.setAppId(70L);
        stubSchedules(s1, s2);

        service.batchUpdateSchedules(dto(Arrays.asList("1", "2")));

        ArgumentCaptor<SystemTaskSchedule> orgCaptor = ArgumentCaptor.forClass(SystemTaskSchedule.class);
        ArgumentCaptor<PlanUpdDTO.UpTaskSchedule> paramCaptor = ArgumentCaptor.forClass(PlanUpdDTO.UpTaskSchedule.class);
        verify(scheduleRepository, times(2)).updateScheduleParams(orgCaptor.capture(), paramCaptor.capture());

        assertEquals(1L, orgCaptor.getAllValues().get(0).getId());
        assertEquals(2L, orgCaptor.getAllValues().get(1).getId());

        for (PlanUpdDTO.UpTaskSchedule params : paramCaptor.getAllValues()) {
            // 任务参数生效
            assertEquals("批量改后的任务名", params.getTitle());
            assertEquals("新的发帖内容", params.getTaskData().get("content"));
            // 时间/调度字段被丢弃：批量修改不改执行时间
            assertFalse(params.containsKey("executionTime"));
            assertFalse(params.containsKey("scheduleType"));
            assertFalse(params.containsKey("planId"));
            // 执行延后时间允许批量修改
            assertEquals(15, params.get("delayTimeRange"));
            // 任务身份以库里为准
            assertEquals(7L, params.get("programId"));
            assertEquals(70L, params.get("appId"));
        }
    }

    // ==================== helpers ====================

    private ScheduleBatchUpdDTO dto(List<String> ids) {
        PlanUpdDTO.UpTaskSchedule ts = new PlanUpdDTO.UpTaskSchedule();
        ts.setTitle("批量改后的任务名");
        Map<String, Object> taskData = new LinkedHashMap<>();
        taskData.put("content", "新的发帖内容");
        ts.setTaskData(taskData);
        // 执行延后时间属于可批量修改字段
        ts.put("delayTimeRange", 15);
        // 前端可能把时间/身份字段一起带上来，服务端必须忽略
        ts.put("executionTime", EXEC_TIME);
        ts.put("scheduleType", "SINGLE");
        ts.put("programId", "999");
        ts.put("planId", 123L);

        ScheduleBatchUpdDTO dto = new ScheduleBatchUpdDTO();
        dto.setScheduleIds(ids);
        dto.setTaskSchedule(ts);
        return dto;
    }

    private SystemTaskSchedule schedule(Long id, Long programId, String taskType, TaskCategory category) {
        SystemTaskSchedule s = new SystemTaskSchedule();
        s.setId(id);
        s.setProgramId(programId);
        s.setTaskType(taskType);
        s.setTaskCategory(category);
        s.setAccountId(id * 100);
        return s;
    }

    private void stubSchedules(SystemTaskSchedule... schedules) {
        Map<Long, SystemTaskSchedule> map = new LinkedHashMap<>();
        for (SystemTaskSchedule s : schedules) {
            map.put(s.getId(), s);
        }
        when(scheduleService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(new ArrayList<>(map.values()));
    }
}
