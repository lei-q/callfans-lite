package cn.callfans.ingest.server.dao.entity;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 设备通知未读统计（rx_notify_alert_stat）
 *
 * <p>聚合键为 (device_id, app_package)，device_ip 仅做展示与筛选，不参与主键。
 * <p>未读模型：{@code unread_count = total_count - acked_count}，两者都只增不减，
 * 消除即把 acked_count 追平到 total_count。这样增量与消除的顺序无关，
 * 也不会出现「消除后迟到的推送又把角标点亮」。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("rx_notify_alert_stat")
public class RxNotifyAlertStatDO extends BaseDO {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 设备ID（rx_device.device_id，32位hex） */
    private String deviceId;

    /** 应用包名（空值归一为 unknown） */
    private String appPackage;

    /** 应用展示名 */
    private String appName;

    /** 应用分类 */
    private String appCategory;

    /** 设备IP快照（仅展示/筛选） */
    private String deviceIp;

    /** 累计计入的新消息数 */
    private Long totalCount;

    /** 已消除的累计数 */
    private Long ackedCount;

    /** 未读数 */
    private Integer unreadCount;

    /** 版本号，每次写入 +1 */
    private Integer revision;

    /** 最近一条计入消息的时间（UTC） */
    private LocalDateTime lastEventAt;

    /** 最近一次消除时间（UTC） */
    private LocalDateTime lastReadAt;

    /** 最近一条消息摘要 */
    private String lastSummary;

    /** 设备名称（来自 rx_device，非本表字段，仅查询回填） */
    @TableField(exist = false)
    private String deviceName;

    /** 平台设备ID（来自 rx_device.platform_device_id，非本表字段；空 = 未绑定） */
    @TableField(exist = false)
    private Long platformDeviceId;
}
