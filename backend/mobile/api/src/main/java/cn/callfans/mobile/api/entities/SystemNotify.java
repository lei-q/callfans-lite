package cn.callfans.mobile.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import cn.callfans.mobile.api.enums.MessageState;
import cn.callfans.mobile.api.enums.MessageType;
import cn.callfans.mobile.api.enums.NotifyType;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import cn.callfans.mobile.api.enums.NotifyBusinessDomain;
import cn.callfans.mobile.api.serializer.LongAsStringSerializer;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.alibaba.fastjson2.annotation.JSONField;
import java.util.Date;

/**
 * <p>
 * 云手机消息通知表
 * </p>
 *
 * @author zhuyakang
 * @since 2024-04-22
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("mobile_system_notify")
public class SystemNotify extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**消息主键*/
    @TableId(value = "notify_id", type = IdType.ASSIGN_ID)
    @JSONField(serializeUsing = LongAsStringSerializer.class)
    private Long notifyId;

    /**消息发布者*/
    private String author;

    /**消息标题*/
    private String messageTitle;

    /**消息简介*/
    private String messageDesc;

    /**消息正文*/
    private String messageContent;

    /**消息状态 READ:已读 UNREAD:未读*/
    private MessageState messageState;

    /**消息类型 system:系统 user: 用户*/
    private MessageType messageType;

    /**通知方式，local:本地通知 email：邮件通知 sms：短信通知*/
    private NotifyType notifyType;

    /**被通知人*/
    private String notifyUser;

    /**发布时间*/
    private Date pushTime;

    // ============ 以下字段属于 【实时消息推送改造第一步 DDL:21-add-system-notify-ws-ack-columns.sql】 ============

    /**
     * 端到端送达标记（由客户端回 ACK 后置位）：
     * 0 = 未送达（默认）
     * 1 = 已送达
     * 用于「上线时拉未送达消息补偿」的核心过滤条件。
     */
    @TableField("delivered")
    private Integer delivered;

    /**
     * 业务附带结构化数据（JSON）。
     * 例：{"taskId":"","eventId":"","appName":"","projectId":""}
     * 客户端可根据该 payload 做页面跳转、二次查询等增强。
     */
    @TableField("payload_json")
    private String payloadJson;

    /**
     * 幂等 ID：默认取 notify_id 的字符串化（save 时自动填充）。
     * 作为 ACK 回调、客户端去重、补偿拉取的共同锚点。
     * 数据库层有 UNIQUE INDEX uk_msg_id 防止重复。
     */
    @TableField(value = "msg_id")
    private String msgId;

    /**
     * 便捷方法：取 msgId（若未设置则用 notifyId 字符串化兜底）。
     * 注意：返回 Long，主要给 DeliveryGuarantor.onAck 等数字 ID 场景用。
     */
    public Long resolveMsgIdLong() {
        if (msgId != null && !msgId.isEmpty()) {
            try { return Long.parseLong(msgId); } catch (NumberFormatException ignored) { /* fallback */ }
        }
        return notifyId;
    }

    /**
     * 便捷方法：save 之前若没显式设置 msgId，默认用 notifyId 字符串化。
     * 调用场景：MobileDeviceServiceImpl 等入口构建 SystemNotify 时。
     */
    public String ensureMsgId() {
        if (msgId == null || msgId.isEmpty()) {
            msgId = notifyId == null ? null : notifyId.toString();
        }
        return msgId;
    }

    // ============ 以下字段属于 【统一通知 WS 端点 /ws/notify】：transient，不落库 ============

    /**
     * 场景 code（对应 {@link cn.callfans.mobile.api.enums.NotifyScene#getCode()}）。
     * <p>
     * 仅用于 WebSocket 推送帧，不入 DDL：通过 {@code @TableField(exist = false)}
     * 告知 MyBatis-Plus 该字段不存在数据库列，save 时不会写、select 时不会查；
     * 但 FastJSON 序列化时会带上，前端可据此做具体场景路由（如 task_completed 弹完成提示）。
     */
    @TableField(exist = false)
    private String sceneCode;

    /**
     * 业务域（{@link NotifyBusinessDomain}）：task / device / report。
     * <p>
     * 同 {@link #sceneCode}，仅推送帧用，不落库；前端按此字段把消息分流到
     * 任务面板 / 设备面板 / 报表面板。
     */
    @TableField(exist = false)
    private NotifyBusinessDomain businessDomain;

    /**
     * 结果中文描述（对应 {@link cn.callfans.mobile.api.enums.NotifyScene#getResultText()}）。
     * <p>
     * 仅推送帧用，不落库；前端直接展示该字段（如「安装成功」「执行失败」），
     * 无需自行根据 sceneCode 做中文映射。
     */
    @TableField(exist = false)
    private String resultText;

    public String getSceneCode() {
        return sceneCode;
    }

    public SystemNotify setSceneCode(String sceneCode) {
        this.sceneCode = sceneCode;
        return this;
    }

    public NotifyBusinessDomain getBusinessDomain() {
        return businessDomain;
    }

    public SystemNotify setBusinessDomain(NotifyBusinessDomain businessDomain) {
        this.businessDomain = businessDomain;
        return this;
    }

    public String getResultText() {
        return resultText;
    }

    public SystemNotify setResultText(String resultText) {
        this.resultText = resultText;
        return this;
    }
}
