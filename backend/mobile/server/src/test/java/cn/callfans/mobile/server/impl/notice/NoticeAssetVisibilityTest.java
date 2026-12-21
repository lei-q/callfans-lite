package cn.callfans.mobile.server.impl.notice;

import cn.callfans.mobile.api.entities.NoticeCenterDO;
import cn.callfans.mobile.api.entities.NoticeRecipientDO;
import cn.callfans.mobile.api.entities.SystemNotify;
import cn.callfans.mobile.api.service.notice.param.NoticeReportParam;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeCenterMapper;
import cn.callfans.mobile.server.impl.notice.mapper.NoticeRecipientMapper;
import cn.callfans.mobile.server.impl.notify.NotifyPublisher;
import cn.callfans.mobile.server.impl.notify.mapper.SystemNotifyMapper;
import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NoticeAssetVisibilityTest {
    @Mock private NoticeCenterMapper notices;
    @Mock private NoticeRecipientMapper recipients;
    @Mock private NoticeRecipientResolver resolver;
    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> redisValues;
    @Mock private SystemNotifyMapper frames;
    @Mock private NotifyPublisher publisher;
    @InjectMocks private NoticeCenterServiceImpl service;

    @Test
    void hiddenRefreshLeavesVisiblePushCooldownAvailable() {
        String userId = "42";
        NoticeCenterDO notice = new NoticeCenterDO().setId(7L).setBizType("account").setBizIds("[\"123\"]")
                .setAggregationKey("N1:account:123").setNoticeType("N1").setStatus("ACTIVE").setLevel("RED");
        NoticeRecipientDO recipient = new NoticeRecipientDO().setNoticeId(7L).setUserId(userId)
                .setBadgeFlag(1).setVisibleBizIds("[\"123\"]");
        when(recipients.selectList(ArgumentMatchers.<Wrapper<NoticeRecipientDO>>any())).thenReturn(List.of(recipient));
        when(resolver.currentAssets(eq(userId), any())).thenReturn(Map.of("account", Set.of()),
                Map.of("account", Set.of("123")));
        when(redis.opsForValue()).thenReturn(redisValues);
        when(redisValues.setIfAbsent("notice:refresh:7:42:RED", "1", Duration.ofHours(24))).thenReturn(true);
        when(redisValues.setIfAbsent("notice:push:7:42:RED", "1", Duration.ofHours(24))).thenReturn(true);

        NoticeReportParam param = new NoticeReportParam();
        param.setPhase("open");
        ReflectionTestUtils.invokeMethod(service, "pushNotice", notice, param);
        ReflectionTestUtils.invokeMethod(service, "pushNotice", notice, param);

        ArgumentCaptor<SystemNotify> pushed = ArgumentCaptor.forClass(SystemNotify.class);
        verify(publisher, times(2)).broadcastOne(pushed.capture());
        assertEquals(Map.of("frameType", "noticeCenter"), JSON.parseObject(pushed.getAllValues().get(0).getPayloadJson()));
        assertEquals("7", JSON.parseObject(pushed.getAllValues().get(1).getPayloadJson()).getString("noticeId"));
    }

    @Test
    void resolvedNotificationsAreReadInBothPageAndTabCounts() {
        String userId = "42";
        List<NoticeCenterDO> noticeRows = new ArrayList<>();
        List<NoticeRecipientDO> recipientRows = new ArrayList<>();
        for (long id = 1; id <= 8; id++) {
            noticeRows.add(new NoticeCenterDO().setId(id).setNoticeType("N3")
                    .setStatus(id <= 6 ? "ACTIVE" : "RESOLVED").setLevel("AMBER"));
            recipientRows.add(new NoticeRecipientDO().setNoticeId(id).setUserId(userId)
                    .setBadgeFlag(1).setReadFlag(id == 6 || id == 8 ? 1 : 0));
        }
        when(notices.selectList(ArgumentMatchers.<Wrapper<NoticeCenterDO>>any())).thenReturn(noticeRows);
        when(recipients.selectList(ArgumentMatchers.<Wrapper<NoticeRecipientDO>>any())).thenReturn(recipientRows);
        when(resolver.currentAssets(eq(userId), any())).thenReturn(Map.of());

        var records = service.page(userId, null).getRecords();
        assertEquals(8, records.size());
        assertEquals(2L, records.stream().filter(item -> "AUTO".equals(item.getSection())
                && Integer.valueOf(1).equals(item.getReadFlag())).count());
        assertEquals(5L, records.stream().filter(item -> Integer.valueOf(0).equals(item.getReadFlag())).count());
        assertEquals(Map.of("all", 8L, "unread", 5L, "read", 3L, "badge", 6L), service.tabCounts(userId));
        assertEquals(0, recipientRows.get(6).getReadFlag());
    }

    @Test
    void assetRevocationRemovesPreviouslyDeliveredNoticeFromPageDetailAndBadge() {
        String userId = "42";
        NoticeCenterDO notice = new NoticeCenterDO().setBizType("account").setBizIds("[\"123\"]")
                .setAggregationKey("N1:account:123").setNoticeType("N1").setStatus("ACTIVE").setLevel("RED");
        notice.setId(7L);
        NoticeRecipientDO recipient = new NoticeRecipientDO().setNoticeId(7L).setUserId(userId)
                .setBadgeFlag(1).setVisibleBizIds("[\"123\"]");
        when(notices.selectList(ArgumentMatchers.<Wrapper<NoticeCenterDO>>any())).thenReturn(List.of(notice));
        when(recipients.selectList(ArgumentMatchers.<Wrapper<NoticeRecipientDO>>any())).thenReturn(List.of(recipient));
        when(notices.selectById(7L)).thenReturn(notice);
        when(recipients.selectOne(any())).thenReturn(recipient);
        when(resolver.currentAssets(eq(userId), any())).thenReturn(Map.of("account", Set.of("123")));

        assertNotNull(service.detail(userId, 7L));
        assertEquals(1L, service.page(userId, null).getTotal());
        assertEquals(1L, service.count(userId));

        when(resolver.currentAssets(eq(userId), any())).thenReturn(Map.of("account", Set.of()));

        assertNull(service.detail(userId, 7L));
        assertEquals(0L, service.page(userId, null).getTotal());
        assertEquals(0L, service.count(userId));
        assertEquals(0L, service.tabCounts(userId).get("unread"));
        assertFalse(service.markRead(userId, 7L));
    }
}
