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
 * 事件上送明细表（rx_event）
 * 主键 event_id（64 位 SHA-256 hex），唯一；同一事件被不同批次重复上送只入库一次（后续批次记 duplicates）。
 * title/text/big_text/messages 四列支持 AES-256-GCM 加密存储，encrypted=true 时为密文 base64。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("rx_event")
public class RxEventDO extends BaseDO {

    /** 事件唯一 ID（64 位小写 hex，主键 + 唯一键） */
    @TableId(value = "event_id", type = IdType.INPUT)
    private String eventId;

    /** 设备 ID */
    private String deviceId;

    /** 批次 ID（first_seen 批次） */
    private String batchId;

    /** 事件 timestamp（客户端上报的毫秒 epoch ms 转换） */
    private LocalDateTime eventTs;

    /** 事件来源：notification_listener / accessibility / media_projection / other */
    private String source;

    /** 事件类型：INSTANT / ONGOING / BATCHED */
    private String eventType;

    /** 事件严重级别 */
    private String severity;

    /** 事件内容摘要 */
    private String summary;

    /** 通知来源应用包名 */
    private String sourceApp;

    /** 应用名称 */
    private String appName;

    /** 应用分类 */
    private String appCategory;

    /** 通知唯一 key */
    private String notificationKey;

    /** 通知渠道 ID */
    private String channelId;

    /** 会话标题 */
    private String conversationTitle;

    /** 客户端正文完整度：FULL / PARTIAL / NONE */
    private String bodyQuality;

    /** 设备内单调递增序号 */
    @TableField("event_seq")
    private Long seq;

    /** 是否群消息汇总通知 */
    @TableField("is_group_summary")
    private Boolean isGroupSummary;

    /** 是否常驻通知 */
    @TableField("is_ongoing")
    private Boolean isOngoing;

    /** 客户端本地是否判定为敏感内容（sensitive 是 MySQL 8 保留字，列名必须加反引号） */
    @TableField("`sensitive`")
    private Boolean sensitive;

    /** 客户端采集时间 */
    private LocalDateTime capturedAt;

    /** 通知 title（可能 AES 加密） */
    private String title;

    /** 通知 text（可能 AES 加密） */
    private String text;

    /** 通知 bigText（可能 AES 加密） */
    private String bigText;

    /** 通知 messages（可能 AES 加密，JSON 数组字符串） */
    private String messages;

    /** 通知 subText */
    private String subText;

    /** 事件发生时前台应用包名 */
    private String foregroundApp;

    /** 设备屏幕状态 */
    private String screenState;

    /** 网络类型 */
    private String networkType;

    /** 电量百分比 */
    private Integer batteryPercent;

    /** 客户端采集延迟（毫秒） */
    private Integer captureLatencyMs;

    /** 客户端自由标签（JSON 字符串） */
    private String tags;

    /** 是否 AES 加密存储：true = title/text/big_text/messages 为密文 base64 */
    private Boolean encrypted;

    /** AES 版本号（1 字节，预留） */
    private Integer aesVersion;

    /** 入库时间 */
    private LocalDateTime createdAt;

    /** 已读时间；NULL = 未读（逐条已读标记的唯一依据） */
    private LocalDateTime ackedAt;

    /** 关联出来的平台 bigint 设备 ID（rx_device.platform_device_id），非表字段 */
    @TableField(exist = false)
    private Long platformDeviceId;
}
