package cn.callfans.mobile.api.service.notify.event;

import cn.callfans.mobile.api.entities.SystemNotify;
import cn.callfans.mobile.api.enums.MessageState;
import cn.callfans.mobile.api.enums.MessageType;
import cn.callfans.mobile.api.enums.NotifyScene;
import cn.callfans.mobile.api.enums.NotifyType;
import com.alibaba.fastjson2.JSON;
import lombok.Getter;
import org.springframework.context.ApplicationEvent;

import java.util.Collections;
import java.util.Date;
import java.util.Map;

/**
 * 单条通知事件（承载动态 payload）。
 * <p>
 * 由 {@code NotifyFacade.notify(...)} 发布，由 {@code SystemNotifyEventListener.onSingle} 监听。
 * 监听器在事务提交后（{@code AFTER_COMMIT}）把本事件转成 {@link SystemNotify} 落库 + Redis 广播。
 * <p>
 * 设计要点：
 * <ul>
 *   <li>payload 是 {@code Map<String, Object>}，监听器用 FastJSON 序列化为 {@code payload_json} 字段；</li>
 *   <li>{@link #toSystemNotify()} 内部默认填充 delivered=0 / messageState=UNREAD /
 *       notifyType=LOCALHOST / pushTime=now()，业务方无需关心；</li>
 *   <li>继承 {@link ApplicationEvent}，支持 Spring 事件机制；</li>
 *   <li>不可变对象（除父类 source 外所有字段 final），线程安全。</li>
 * </ul>
 * <p>
 * 阿里巴巴规范：类名使用 UpperCamelCase + Event 后缀；魔法值禁止；方法 ≤ 80 行。
 *
 * @author lay
 * @since 2026-08-23
 */
@Getter
public class SystemNotifyEvent extends ApplicationEvent {

    private static final long serialVersionUID = 1L;

    /** 通知场景（决定 messageType 和日志前缀） */
    private final NotifyScene scene;

    /** 被通知人 userId（字符串类型，与 SystemNotify.notifyUser 对齐） */
    private final String notifyUser;

    /** 消息标题 */
    private final String title;

    /** 消息简介 */
    private final String desc;

    /** 消息正文 */
    private final String content;

    /** 业务附带结构化数据（自动序列化为 payload_json），可为 null */
    private final Map<String, Object> payload;

    public SystemNotifyEvent(Object source, NotifyScene scene, String notifyUser,
                             String title, String desc, String content,
                             Map<String, Object> payload) {
        super(source);
        this.scene = scene;
        this.notifyUser = notifyUser;
        this.title = title;
        this.desc = desc;
        this.content = content;
        // 包装为不可变 Map，避免外部修改
        this.payload = payload == null ? null : Collections.unmodifiableMap(payload);
    }

    /**
     * 把事件对象转成 SystemNotify 实体（落库用）。
     * <p>
     * 默认填充：
     * <ul>
     *   <li>messageType 取自 scene.messageType；</li>
     *   <li>messageState = UNREAD；</li>
     *   <li>notifyType = LOCALHOST；</li>
     *   <li>pushTime = new Date()；</li>
     *   <li>delivered = 0（未送达，等客户端 ACK）；</li>
     *   <li>payloadJson 由 payload 序列化而来（payload 为空则不设置）。</li>
     * </ul>
     *
     * @return 已填好默认值的 SystemNotify 实体，调用方 save 后会自动填充 notifyId
     */
    public SystemNotify toSystemNotify() {
        SystemNotify notify = new SystemNotify();
        notify.setMessageType(scene.getMessageType());
        notify.setMessageTitle(title);
        notify.setMessageDesc(desc);
        // message_content 在 SQLite 表里是 NOT NULL；4 参数的 notify(...) 重载不带正文，用简介/标题兜底，否则通知整条落库失败
        notify.setMessageContent(content != null ? content : (desc != null ? desc : (title != null ? title : "")));
        notify.setNotifyUser(notifyUser);
        notify.setMessageState(MessageState.UNREAD);
        notify.setNotifyType(NotifyType.LOCALHOST);
        notify.setPushTime(new Date());
        notify.setDelivered(0);
        if (payload != null && !payload.isEmpty()) {
            notify.setPayloadJson(JSON.toJSONString(payload));
        }
        // 推送帧业务信息（不落库，@TableField(exist=false)）：前端按 sceneCode/businessDomain 分流
        notify.setSceneCode(scene.getCode());
        notify.setBusinessDomain(scene.getBusinessDomain());
        // 结果中文描述（前端直接展示，如「安装成功」「执行失败」）
        notify.setResultText(scene.getResultText());
        return notify;
    }
}
