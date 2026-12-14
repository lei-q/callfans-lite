package cn.callfans.mobile.server.impl.notify;

import cn.callfans.mobile.api.entities.SystemNotify;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class NoticeCenterReplayVisibilityTest {
    @Test
    void oldNoticeCenterMessagesOnlyTriggerRefreshForOperators() {
        SystemNotify historical = new SystemNotify()
                .setPayloadJson("{\"frameType\": \"noticeCenter\", \"noticeId\": \"42\"}")
                .setMessageTitle("Previously assigned account")
                .setMessageDesc("Account detail")
                .setMessageContent("Account operation");
        SystemNotify other = new SystemNotify().setMessageTitle("Other notification");

        SystemNotifyServiceImpl.maskNoticeCenterMessages("1", List.of(historical));
        assertEquals("Previously assigned account", historical.getMessageTitle());

        SystemNotifyServiceImpl.maskNoticeCenterMessages("99", List.of(historical, other));
        assertEquals("通知已更新", historical.getMessageTitle());
        assertEquals("请打开通知中心查看", historical.getMessageContent());
        assertNull(historical.getMessageDesc());
        assertEquals("Other notification", other.getMessageTitle());
    }
}
