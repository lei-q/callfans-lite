package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.framework.job.req.JobInfo;
import cn.callfans.social.api.config.api.dto.plan.PlanUpdDTO;
import cn.callfans.social.api.config.api.entities.SystemTaskSchedule;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.MessageSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link SystemTaskScheduleRepositoryImpl#updateScheduleParams} 单元测试。
 * <p>
 * 核心回归点：
 * <ul>
 *   <li>批量改名称时 {@code schedule_name} 与 {@code title} 必须一起更新（列表页读前者、执行读后者）；</li>
 *   <li>未传 {@code delayTimeRange} 时不能把库里配置刷成实体默认的 0；</li>
 *   <li>延后时间确实变更时，必须重排 cron / next_time 并同步 job 平台。</li>
 * </ul>
 */
class SystemTaskScheduleRepositoryImplUpdateParamsTest {

    private static final Long SCHEDULE_ID = 2125057848074100736L;
    private static final Integer JOB_ID = 88;
    /** 远期执行时间：保证重排后的触发点一定在未来 */
    private static final LocalDateTime EXECUTION_TIME = LocalDateTime.of(2099, 1, 1, 8, 0);

    private SystemTaskScheduleRepositoryImpl repository;
    private CallfansJobService callfansJobService;

    @BeforeEach
    void setUp() {
        repository = spy(new SystemTaskScheduleRepositoryImpl());
        // programId=0 时 handleTemplateTaskDate 直接返回，不会用到表单
        ReflectionTestUtils.setField(repository, "dynamicFormService", mock(IDynamicFormService.class));
        MessageSource messageSource = mock(MessageSource.class);
        when(messageSource.getMessage(anyString(), any(), anyString(), any(Locale.class)))
                .thenAnswer(inv -> "i18n:" + inv.getArgument(0));
        ReflectionTestUtils.setField(repository, "messageSource", messageSource);

        callfansJobService = mock(CallfansJobService.class);
        ReflectionTestUtils.setField(repository, "callfansJobService", callfansJobService);
        ReflectionTestUtils.setField(repository, "jobGroup", 1);

        doReturn(1).when(repository).updateById(any(SystemTaskSchedule.class));

        // buildBatchUpdateJobInfo 会取登录用户做 job 的 author
        LoginUser loginUser = new LoginUser();
        SysUser user = new SysUser();
        user.setNickName("tester");
        loginUser.setUser(user);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(loginUser, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("同时传 title/scheduleName: 两列都更新为新名称")
    void updatesBothNameColumns() {
        repository.updateScheduleParams(org(), payload("新名称", "新名称", null));

        SystemTaskSchedule update = captureUpdate();
        assertEquals(SCHEDULE_ID, update.getId());
        assertEquals("新名称", update.getTitle());
        assertEquals("新名称", update.getScheduleName());
        // 时间字段原样回填，不能被 updateById 的 ALWAYS 策略清空
        assertEquals(org().getEndTime(), update.getEndTime());
        assertEquals(org().getNextTime(), update.getNextTime());
        // 没改延后时间：不动 job 平台
        verify(callfansJobService, never()).update(any(JobInfo.class));
        verify(callfansJobService, never()).start(anyInt());
    }

    @Test
    @DisplayName("只传 scheduleName: title 同步成同一名称")
    void scheduleNameOnly_syncsTitle() {
        repository.updateScheduleParams(org(), payload(null, "只传日程名", null));

        SystemTaskSchedule update = captureUpdate();
        assertEquals("只传日程名", update.getScheduleName());
        assertEquals("只传日程名", update.getTitle());
    }

    @Test
    @DisplayName("只传 title: scheduleName 同步成同一名称")
    void titleOnly_syncsScheduleName() {
        repository.updateScheduleParams(org(), payload("只传任务名", null, null));

        SystemTaskSchedule update = captureUpdate();
        assertEquals("只传任务名", update.getTitle());
        assertEquals("只传任务名", update.getScheduleName());
    }

    @Test
    @DisplayName("只改任务参数: 名称两列都不动")
    void paramsOnly_leavesNameUntouched() {
        Map<String, Object> taskData = new LinkedHashMap<>();
        taskData.put("content", "新的发帖内容");

        repository.updateScheduleParams(org(), payload(null, null, taskData));

        SystemTaskSchedule update = captureUpdate();
        assertNull(update.getTitle());
        assertNull(update.getScheduleName());
        assertEquals("新的发帖内容", update.getTaskData().get("content"));
    }

    @Test
    @DisplayName("没有任何可更新内容: 不触发 updateById")
    void nothingToUpdate_skipsDb() {
        repository.updateScheduleParams(org(), payload(null, null, null));

        verify(repository, never()).updateById(any(SystemTaskSchedule.class));
    }

    @Test
    @DisplayName("延后时间变更: 重算 next_time/cron 并同步 job 平台")
    void delayChanged_rebuildsJob() {
        PlanUpdDTO.UpTaskSchedule params = payload(null, null, null);
        params.put("delayTimeRange", 30);

        repository.updateScheduleParams(org(), params);

        SystemTaskSchedule update = captureUpdate();
        assertEquals(30, update.getDelayTimeRange());
        // 下一次触发点：以 execution_time 为锚点 + [1,30] 分钟随机延后
        LocalDateTime nextTime = update.getNextTime();
        assertNotNull(nextTime);
        assertEquals(EXECUTION_TIME.toLocalDate(), nextTime.toLocalDate());
        assertTrue(!nextTime.isBefore(EXECUTION_TIME.plusMinutes(1))
                && !nextTime.isAfter(EXECUTION_TIME.plusMinutes(30)), "延后分钟数应落在 [1,30] 区间");
        assertEquals(update.getCronExpr(), cn.callfans.commons.utils.CronUtils.toCronExpression(nextTime));
        assertEquals(0, update.getIsActive());

        // job 平台：先停、再更新 cron、再启动
        verify(callfansJobService).stop(JOB_ID);
        ArgumentCaptor<JobInfo> jobCaptor = ArgumentCaptor.forClass(JobInfo.class);
        verify(callfansJobService).update(jobCaptor.capture());
        assertEquals(update.getCronExpr(), jobCaptor.getValue().getScheduleConf());
        assertEquals(String.valueOf(SCHEDULE_ID), jobCaptor.getValue().getExecutorParam());
        verify(callfansJobService).start(JOB_ID);
        // 执行时间/重复设置不参与更新
        assertNull(update.getExecutionTime());
        assertNull(update.getScheduleType());
        assertNull(update.getRepeatInterval());
    }

    @Test
    @DisplayName("当前这一期还没到点: 重排后只叠加延后，不被推到下一期")
    void currentPeriodStillFuture_keepsCurrentOccurrence() {
        SystemTaskSchedule org = org();
        LocalDateTime executionTime = LocalDateTime.now().plusMinutes(5).withSecond(0).withNano(0);
        org.setExecutionTime(executionTime);

        PlanUpdDTO.UpTaskSchedule params = payload(null, null, null);
        params.put("delayTimeRange", 30);
        repository.updateScheduleParams(org, params);

        LocalDateTime nextTime = captureUpdate().getNextTime();
        // 延后 [1,30] 分钟叠加在当前期上，不应按 DAY 周期跳到下一天
        assertTrue(nextTime.isAfter(executionTime));
        assertTrue(!nextTime.isAfter(executionTime.plusMinutes(30)));
        assertTrue(nextTime.isBefore(executionTime.plusHours(1)));
    }

    @Test
    @DisplayName("延后时间未传: 保留原值，且不动 job 平台")
    void noDelayKey_keepsOriginalDelay() {
        SystemTaskSchedule org = org();
        org.setDelayTimeRange(5);

        repository.updateScheduleParams(org, payload("新名称", null, null));

        SystemTaskSchedule update = captureUpdate();
        assertEquals(5, update.getDelayTimeRange());
        assertEquals(org.getNextTime(), update.getNextTime());
        assertNull(update.getCronExpr());
        verify(callfansJobService, never()).update(any(JobInfo.class));
        verify(callfansJobService, never()).start(anyInt());
    }

    @Test
    @DisplayName("延后时间与原值相同: 不重排 job 平台")
    void sameDelay_skipsJobRebuild() {
        SystemTaskSchedule org = org();
        org.setDelayTimeRange(15);
        PlanUpdDTO.UpTaskSchedule params = payload(null, null, null);
        params.put("delayTimeRange", 15);

        repository.updateScheduleParams(org, params);

        SystemTaskSchedule update = captureUpdate();
        assertEquals(15, update.getDelayTimeRange());
        assertEquals(org.getNextTime(), update.getNextTime());
        verify(callfansJobService, never()).update(any(JobInfo.class));
    }

    @Test
    @DisplayName("日程已结束: 只更新配置，不重启 job")
    void endedSchedule_doesNotRestartJob() {
        SystemTaskSchedule org = org();
        org.setEndTime(LocalDateTime.of(2020, 1, 1, 0, 0));
        org.setIsActive(1);
        PlanUpdDTO.UpTaskSchedule params = payload(null, null, null);
        params.put("delayTimeRange", 10);

        repository.updateScheduleParams(org, params);

        SystemTaskSchedule update = captureUpdate();
        assertEquals(1, update.getIsActive());
        verify(callfansJobService, never()).start(anyInt());
    }

    @Test
    @DisplayName("执行时间为空: 无法推算触发点，只写延后时间不动 job")
    void noExecutionTime_skipsJobSync() {
        SystemTaskSchedule org = org();
        org.setExecutionTime(null);
        PlanUpdDTO.UpTaskSchedule params = payload(null, null, null);
        params.put("delayTimeRange", 10);

        repository.updateScheduleParams(org, params);

        SystemTaskSchedule update = captureUpdate();
        assertEquals(10, update.getDelayTimeRange());
        assertNull(update.getCronExpr());
        verify(callfansJobService, never()).update(any(JobInfo.class));
        verify(callfansJobService, never()).start(anyInt());
    }

    @Test
    @DisplayName("delayTimeRange 非法(负数): 抛国际化业务异常, 不落库")
    void invalidDelayRange_throwsI18nException() {
        PlanUpdDTO.UpTaskSchedule params = payload(null, null, null);
        params.put("delayTimeRange", "-5");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> repository.updateScheduleParams(org(), params));

        assertTrue(ex.getMessage().contains("schedule.batch.update.delay.range.invalid"));
        verify(repository, never()).updateById(any(SystemTaskSchedule.class));
    }

    // ==================== helpers ====================

    private SystemTaskSchedule captureUpdate() {
        ArgumentCaptor<SystemTaskSchedule> captor = ArgumentCaptor.forClass(SystemTaskSchedule.class);
        verify(repository).updateById(captor.capture());
        return captor.getValue();
    }

    private SystemTaskSchedule org() {
        SystemTaskSchedule org = new SystemTaskSchedule();
        org.setId(SCHEDULE_ID);
        org.setTitle("原任务名");
        org.setExecutionTime(EXECUTION_TIME);
        org.setScheduleType("DAY");
        org.setRepeatInterval(5);
        org.setDurationTime(10);
        org.setJobId(JOB_ID);
        org.setIsActive(0);
        org.setEndTime(LocalDateTime.of(2099, 12, 31, 23, 59));
        org.setNextTime(LocalDateTime.of(2099, 1, 1, 8, 0));
        return org;
    }

    private PlanUpdDTO.UpTaskSchedule payload(String title, String scheduleName, Map<String, Object> taskData) {
        PlanUpdDTO.UpTaskSchedule ts = new PlanUpdDTO.UpTaskSchedule();
        // programId=0：当作无动态表单的任务，避免依赖表单解析
        ts.put("programId", 0L);
        if (title != null) {
            ts.setTitle(title);
        }
        if (scheduleName != null) {
            ts.put("scheduleName", scheduleName);
        }
        if (taskData != null) {
            ts.setTaskData(taskData);
        }
        return ts;
    }
}