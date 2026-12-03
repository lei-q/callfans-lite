package cn.callfans.admin.ingest.resp;

import lombok.Data;

import java.util.List;

/**
 * 通知未读汇总（GET /notify-alert/summary 的 data，也是 WS snapshot 帧的载荷）
 */
@Data
public class NotifyAlertSummaryResp {

    /** 生成时间（epoch ms） */
    private Long generatedAt;

    /** 全部设备未读总数 */
    private Integer totalUnread;

    /** 设备分组 */
    private List<DeviceGroup> devices;

    @Data
    public static class DeviceGroup {

        /**
         * 平台设备ID（{@code mobile_device.id}，bigint 的字符串形式）。
         * <p>前端只认这个 ID。未绑定平台设备时为 null，此时只能靠 {@link #ingestDeviceId} 定位。</p>
         * <p>用 String 输出是为了避开 JS {@code Number} 对 19 位雪花的精度丢失。</p>
         */
        private String deviceId;

        /** 采集端设备ID（App 自生成的 32 位 hex），仅作未绑定设备的兜底与排查 */
        private String ingestDeviceId;

        /** 是否已绑定平台设备（{@code rx_device.platform_device_id} 非空） */
        private Boolean bound;

        /** 设备IP（展示用，取统计行快照或 rx_device.last_ingest_ip） */
        private String deviceIp;

        /** 设备名称 */
        private String deviceName;

        /** 该设备未读总数 */
        private Integer totalUnread;

        /** 应用明细 */
        private List<AppItem> apps;
    }

    @Data
    public static class AppItem {

        private String appPackage;

        private String appName;

        private String appCategory;

        private Integer unreadCount;

        private Long totalCount;

        /** 最近一条消息时间（epoch ms） */
        private Long lastEventAt;

        private String lastSummary;

        /** 版本号，前端据此丢弃过期帧 */
        private Integer revision;
    }
}
