package cn.callfans.social.api.config.server.job;

import cn.callfans.mobile.api.entities.NoticeCenterDO;
import cn.callfans.mobile.api.service.notice.INoticeCenterService;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeCenterMapper;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.SystemPlan;
import cn.callfans.social.api.config.api.entities.SystemTaskSchedule;
import cn.callfans.social.api.config.api.enums.PlanState;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.MaterialLibraryRepository;
import cn.callfans.social.api.config.api.repository.SystemPlanRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskScheduleRepository;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NoticeN9ScanJobTest {
    @InjectMocks private NoticeN9ScanJob job;
    @Mock private SystemPlanRepository plans;
    @Mock private SystemTaskScheduleRepository schedules;
    @Mock private AccountRepository accounts;
    @Mock(answer = Answers.RETURNS_DEEP_STUBS) private MaterialLibraryRepository materials;
    @Mock private NoticeCenterMapper notices;
    @Mock private INoticeCenterService noticeService;

    @Test
    void detachingDeviceResolvesOnlyDeviceDependentAlerts() {
        List<String> reasons = List.of("ACCOUNT_DEVICE_LOCKED", "ACCOUNT_CONCURRENCY_FULL", "ACCOUNT_APP_NOT_INSTALLED",
                "ACCOUNT_NO_DEVICE", "ACCOUNT_NO_PROXY", "ACCOUNT_NO_APP");
        when(plans.list(ArgumentMatchers.<Wrapper<SystemPlan>>any())).thenReturn(List.of());
        when(accounts.getById(11L)).thenReturn(new Account());
        when(notices.selectList(ArgumentMatchers.<Wrapper<NoticeCenterDO>>any())).thenReturn(reasons.stream()
                .map(reason -> new NoticeCenterDO().setBizType("account").setReasonCode(reason)
                        .setAggregationKey("N9:account:11:" + reason.substring("ACCOUNT_".length())))
                .toList());

        job.scanIncompletePlan();

        ArgumentCaptor<NoticeReportParam> reports = ArgumentCaptor.forClass(NoticeReportParam.class);
        verify(noticeService, times(3)).reconcile(reports.capture());
        assertEquals(reasons.subList(0, 3), reports.getAllValues().stream().map(NoticeReportParam::getReasonCode).toList());
    }

    @Test
    void rechecksActiveMaterialBatchOutsideDiscoveryRangeAndResolvesOnlyRepairedMember() {
        String key = "BATCH:N9:MATERIAL_DELETED:2026121112";
        when(plans.list(ArgumentMatchers.<Wrapper<SystemPlan>>any())).thenReturn(List.of());
        when(notices.selectList(ArgumentMatchers.<Wrapper<NoticeCenterDO>>any())).thenReturn(List.of(
                new NoticeCenterDO().setAggregationKey(key).setReasonCode("MATERIAL_DELETED")
                        .setBizType("schedule").setBizIds("[\"11\",\"12\"]")));
        SystemTaskSchedule repaired = new SystemTaskSchedule();
        repaired.setPlanId(5L);
        repaired.setFileUrl("");
        SystemTaskSchedule broken = new SystemTaskSchedule();
        broken.setPlanId(5L);
        broken.setFileUrl("missing.mp4");
        SystemPlan published = new SystemPlan();
        published.setPlanState(PlanState.PUBLISH);
        when(schedules.getById(11L)).thenReturn(repaired);
        when(schedules.getById(12L)).thenReturn(broken);
        when(plans.getById(5L)).thenReturn(published);
        when(materials.getService().count(any())).thenReturn(0L);

        job.scanIncompletePlan();

        ArgumentCaptor<NoticeReportParam> report = ArgumentCaptor.forClass(NoticeReportParam.class);
        verify(noticeService).reconcile(report.capture());
        assertEquals("resolve", report.getValue().getPhase());
        assertEquals(key, report.getValue().getAggregationKey());
        assertEquals("11", report.getValue().getBizId());
    }
}
