package cn.callfans.admin.lite;

import cn.callfans.mobile.api.enums.NotifyScene;
import cn.callfans.mobile.api.service.notify.event.SystemNotifyEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** SQLite 里 mobile_system_notify.message_content 是 NOT NULL：不带正文的通知（任务开始/排队）也必须有内容，否则整条落库失败。 */
class SystemNotifyContentTest {
    @Test
    void contentFallsBackToDescThenTitle() {
        var withDesc = new SystemNotifyEvent(this, NotifyScene.TASK_STARTED, "1", "任务开始执行", "任务已获得板卡槽位，开始执行", null, null);
        assertEquals("任务已获得板卡槽位，开始执行", withDesc.toSystemNotify().getMessageContent());
        var onlyTitle = new SystemNotifyEvent(this, NotifyScene.TASK_STARTED, "1", "任务开始执行", null, null, null);
        assertEquals("任务开始执行", onlyTitle.toSystemNotify().getMessageContent());
        var explicit = new SystemNotifyEvent(this, NotifyScene.TASK_STARTED, "1", "t", "d", "正文", null);
        assertEquals("正文", explicit.toSystemNotify().getMessageContent());
    }
}
