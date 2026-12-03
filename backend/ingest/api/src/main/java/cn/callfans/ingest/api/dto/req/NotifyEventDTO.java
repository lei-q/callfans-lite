package cn.callfans.ingest.api.dto.req;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import static cn.callfans.ingest.api.constant.IngestConstants.EVENT_ID_REGEX;

/**
 * 单条通知事件（契约 §3.2 events 数组元素）
 * 注意：title/text/bigText/messages 可能加密（AES-256-GCM），客户端加密后直接提交密文 byte 数组 base64，
 * 服务端在解密阶段处理；DTO 层不区分明密文，统一 String 承载。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class NotifyEventDTO {

    /** 事件唯一 ID（64 位小写 hex，SHA-256 of content） */
    private String eventId;

    /** 事件 timestamp（毫秒 epoch ms，客户端上报的事件发生时间） */
    private Long timestamp;

    /** 事件来源：notification_listener / accessibility / media_projection / other */
    private String source;

    /** 事件类型：INSTANT / ONGOING / BATCHED */
    private String eventType;

    /** 事件严重级别：INFO / WARNING / ERROR / CRITICAL */
    private String severity;

    /** 事件内容摘要（最长 200 字符） */
    private String summary;

    /** 通知来源应用包名（com.example.app） */
    private String sourceApp;

    /** 通知来源应用包名（客户端字段名，sourceApp 为空时使用） */
    private String packageName;

    /** 应用名称 */
    private String appName;

    /** 应用分类（客户端本地分类结果） */
    private String appCategory;

    /** 通知唯一 key（StatusBarNotification key） */
    private String notificationKey;

    /** 通知渠道 ID */
    private String channelId;

    /** 会话标题（群聊/会话通知） */
    private String conversationTitle;

    /** 通知 title（可能 AES 加密） */
    private String title;

    /** 通知 text（可能 AES 加密） */
    private String text;

    /** 通知 bigText（可能 AES 加密） */
    private String bigText;

    /** 通知 messages（客户端 JSON 数组，可能 AES 加密后为字符串） */
    private JsonNode messages;

    /** 通知 subText */
    private String subText;

    /** 正文完整度：FULL / PARTIAL / NONE */
    private String bodyQuality;

    /** 设备内单调递增序号（同设备内排序用） */
    private Long seq;

    /** 是否群消息汇总通知 */
    private Boolean isGroupSummary;

    /** 是否常驻通知 */
    private Boolean isOngoing;

    /** 客户端本地是否判定为敏感内容 */
    private Boolean sensitive;

    /** 客户端采集时间（毫秒 epoch ms） */
    private Long capturedAt;

    /** 事件发生时的前台应用包名 */
    private String foregroundApp;

    /** 设备屏幕状态：ON / OFF / LOCKED / UNLOCKED */
    private String screenState;

    /** 事件触发时的网络类型：WIFI / MOBILE / BLUETOOTH / NONE */
    private String networkType;

    /** 客户端记录的事件发生时电源电量百分比（0-100） */
    private Integer batteryPercent;

    /** 客户端采集延迟（毫秒）：事件发生到被采集之间的延迟 */
    private Integer captureLatencyMs;

    /** 客户端给事件打的自由标签（JSON 对象） */
    private JsonNode tags;
}
