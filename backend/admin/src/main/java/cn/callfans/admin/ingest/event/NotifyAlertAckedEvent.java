package cn.callfans.admin.ingest.event;

import cn.callfans.admin.ingest.resp.NotifyAlertAckResp;
import lombok.Builder;
import lombok.Getter;

import java.util.List;

/**
 * 未读被消除，供 WebSocket 层广播 {@code acked} 帧。
 */
@Getter
@Builder
public class NotifyAlertAckedEvent {

    /** APP / DEVICE / ALL */
    private final String scope;

    /** 操作人（后台登录名，可空） */
    private final String operator;

    /** 被清零的统计行 */
    private final List<NotifyAlertAckResp.Affected> affected;
}
