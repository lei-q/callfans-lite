package cn.callfans.mobile.server.impl.notice;

import cn.callfans.mobile.api.entities.NoticeCenterDO;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeCenterMapper;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeEventMapper;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeRecipientMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NoticeCenterReconcileTest {
    @Mock private NoticeCenterMapper noticeCenterMapper;
    @Mock private NoticeEventMapper events;
    @Mock private NoticeRecipientMapper recipients;
    @Spy @InjectMocks private NoticeCenterServiceImpl service;

    @BeforeAll
    static void registerMapping() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "notice"), NoticeCenterDO.class);
    }

    @Test
    void skipsUnchangedActiveSnapshot() {
        NoticeReportParam param = snapshot("open");
        when(noticeCenterMapper.exists(any())).thenReturn(true);

        service.reconcile(param);

        verify(service, never()).report(param);
    }

    @Test
    void canReopenAfterResolution() {
        NoticeReportParam param = snapshot("open");
        doNothing().when(service).report(param);

        service.reconcile(param);

        verify(service).report(param);
    }

    @Test
    void resolvesAnObjectAlreadyMergedIntoABatch() {
        NoticeReportParam param = snapshot("resolve");
        when(noticeCenterMapper.selectList(org.mockito.ArgumentMatchers.<Wrapper<NoticeCenterDO>>any()))
                .thenReturn(List.of(new NoticeCenterDO().setBizIds("[\"123\",\"456\"]")));
        doNothing().when(service).report(param);

        service.reconcile(param);

        verify(service).report(param);
    }

    @Test
    void resolvingMemberByBatchKeyKeepsOtherMembersActive() {
        NoticeReportParam param = snapshot("resolve");
        param.setAggregationKey("BATCH:N9:ACCOUNT_NO_DEVICE:2026121112");
        NoticeCenterDO batch = new NoticeCenterDO().setId(7L).setStatus("ACTIVE")
                .setNoticeType("N9").setBizIds("[\"123\",\"456\"]");
        when(events.insertIgnore(anyLong(), anyString(), anyString(), anyString(), anyString(), any())).thenReturn(1);
        when(noticeCenterMapper.selectOne(any())).thenReturn(batch);

        service.report(param);

        assertEquals("[\"456\"]", batch.getBizIds());
        assertEquals("ACTIVE", batch.getStatus());
        verify(noticeCenterMapper).updateById(batch);
    }

    private static NoticeReportParam snapshot(String phase) {
        NoticeReportParam param = new NoticeReportParam();
        param.setNoticeType("N9");
        param.setAggregationKey("N9:account:123:NO_DEVICE");
        param.setBizId("123");
        param.setReasonCode("ACCOUNT_NO_DEVICE");
        param.setPhase(phase);
        return param;
    }
}
