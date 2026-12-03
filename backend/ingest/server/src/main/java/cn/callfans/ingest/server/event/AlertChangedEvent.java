package cn.callfans.ingest.server.event;

import lombok.Builder;
import lombok.Getter;

/**
 * 某个 (设备, 应用) 的未读数发生变化，供 WebSocket 层推送给前端。
 */
@Getter
@Builder
public class AlertChangedEvent {

    /** 平台设备ID（mobile_device.id）；未绑定时为 null，推送标记 bound=false */
    private final Long platformDeviceId;

    /** 设备ID（rx_device.device_id，32位hex） */
    private final String deviceId;

    /** 设备IP快照 */
    private final String deviceIp;

    /** 应用包名 */
    private final String appPackage;

    /** 应用展示名 */
    private final String appName;

    /** 应用分类 */
    private final String appCategory;

    /** 变化后的未读数（JSON 里叫 unreadCount，此处保持与库字段一致的命名） */
    private final Integer unreadCount;

    /** 本次新增的消息数（一条帧可能合并同一批次的 N 条） */
    private final Integer delta;

    /** 累计计入的消息数 */
    private final Long totalCount;

    /** 变化后的版本号 */
    private final Integer revision;

    /** 最近一条计入消息的时间（epoch ms） */
    private final Long lastEventAt;

    /** 最近一条消息摘要 */
    private final String lastSummary;
}
