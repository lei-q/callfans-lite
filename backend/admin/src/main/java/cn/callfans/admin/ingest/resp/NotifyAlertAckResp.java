package cn.callfans.admin.ingest.resp;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * 点击消除未读响应
 */
@Data
public class NotifyAlertAckResp {

    /** 本次消除的未读条数 */
    private Integer cleared;

    /** 被清零的统计行（供前端本地归零 + revision 对齐） */
    private List<Affected> affected;

    @Data
    @Builder
    public static class Affected {
        /**
         * 平台设备ID（{@code mobile_device.id} 的字符串形式）；未绑定时为 null。
         * <p>String 输出避免 JS 对 19 位雪花 ID 的精度丢失。</p>
         */
        private String deviceId;

        /** 采集端设备ID（32 位 hex），未绑定设备的兜底定位 */
        private String ingestDeviceId;

        /** 是否已绑定平台设备 */
        private Boolean bound;

        private String appPackage;
        private Integer unreadCount;
        private Integer revision;
    }
}
