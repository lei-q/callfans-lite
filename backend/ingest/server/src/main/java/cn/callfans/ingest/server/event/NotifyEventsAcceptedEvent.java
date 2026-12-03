package cn.callfans.ingest.server.event;

import cn.callfans.ingest.server.dao.entity.RxEventDO;
import lombok.Getter;

import java.util.List;

/**
 * 一批通知事件成功入库后发布（事务内发布，由监听方在提交后处理）。
 *
 * <p>只在 {@code accepted > 0} 时发布，携带的列表是真正落库成功的那批，
 * 避免 duplicates / rejected 把统计数字刷虚。
 */
@Getter
public class NotifyEventsAcceptedEvent {

    /** 设备ID（rx_device.device_id） */
    private final String deviceId;

    /** 本次上送的源 IP，作为统计行的 device_ip 快照 */
    private final String sourceIp;

    /** 真正入库成功的事件 */
    private final List<RxEventDO> events;

    public NotifyEventsAcceptedEvent(String deviceId, String sourceIp, List<RxEventDO> events) {
        this.deviceId = deviceId;
        this.sourceIp = sourceIp;
        this.events = events;
    }
}
