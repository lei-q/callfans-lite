package cn.callfans.mobile.api.service.notify.event;

import cn.callfans.mobile.api.entities.SystemNotify;
import cn.callfans.mobile.api.enums.MessageState;
import cn.callfans.mobile.api.enums.NotifyBusinessDomain;
import cn.callfans.mobile.api.enums.NotifyScene;
import cn.callfans.mobile.api.enums.NotifyType;
import com.alibaba.fastjson2.JSON;
import lombok.Getter;
import org.springframework.context.ApplicationEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 批量通知事件（一次操作影响多用户，每人一条 notify）。
 * <p>
 * 由 {@code NotifyFacade.notifyBatch(...)} 发布，由 {@code SystemNotifyEventListener.onBatch} 监听。
 * <p>
 * 设计要点：
 * <ul>
 *   <li>每个 userId 对应一条 SystemNotify（便于独立 ACK / 已读管理 / 离线补偿）；</li>
 *   <li>{@link #toList()} 转成 List<SystemNotify> 后调 saveBatch + broadcast；</li>
 *   <li>所有 notify 共享同一 title/desc/content/payload，仅 notifyUser 不同。</li>
 * </ul>
 * <p>
 * 决策依据（决策 2）：每人一条是唯一不破坏 ACK / 已读 / 离线补偿语义的方案。
 *
 * @author lay
 * @since 2026-08-23
 */
@Getter
public class SystemNotifyBatchEvent extends ApplicationEvent {

    private static final long serialVersionUID = 1L;

    /** 通知场景 */
    private final NotifyScene scene;

    /** 被通知人 userId 列表（每个 user 会落一条 notify） */
    private final List<String> notifyUsers;

    /** 消息标题 */
    private final String title;

    /** 消息简介 */
    private final String desc;

    /** 消息正文 */
    private final String content;

    /** 业务附带结构化数据，可为 null */
    private final Map<String, Object> payload;

    public SystemNotifyBatchEvent(Object source, NotifyScene scene, List<String> notifyUsers,
                                   String title, String desc, String content,
                                   Map<String, Object> payload) {
        super(source);
        this.scene = scene;
        // 防御性拷贝，避免外部修改
        this.notifyUsers = notifyUsers == null ? Collections.emptyList() : new ArrayList<>(notifyUsers);
        this.title = title;
        this.desc = desc;
        this.content = content;
        this.payload = payload == null ? null : Collections.unmodifiableMap(payload);
    }

    /**
     * 转成 List<SystemNotify>（每个 user 一条），便于 saveBatch + broadcast。
     * <p>
     * 默认填充规则同 {@link SystemNotifyEvent#toSystemNotify()}：
     * messageType=scene.messageType / messageState=UNREAD / notifyType=LOCALHOST /
     * pushTime=now() / delivered=0。
     *
     * @return 转换后的列表（notifyUsers 为空时返回空列表）
     */
    public List<SystemNotify> toList() {
        if (notifyUsers.isEmpty()) return Collections.emptyList();
        String payloadJson = (payload == null || payload.isEmpty()) ? null : JSON.toJSONString(payload);
        // 推送帧业务信息（不落库，@TableField(exist=false)）：所有 notify 共享同一场景
        String sceneCode = scene.getCode();
        NotifyBusinessDomain businessDomain = scene.getBusinessDomain();
        String resultText = scene.getResultText();
        List<SystemNotify> list = new ArrayList<>(notifyUsers.size());
        for (String userId : notifyUsers) {
            SystemNotify notify = new SystemNotify();
            notify.setMessageType(scene.getMessageType());
            notify.setMessageTitle(title);
            notify.setMessageDesc(desc);
            notify.setMessageContent(content);
            notify.setNotifyUser(userId);
            notify.setMessageState(MessageState.UNREAD);
            notify.setNotifyType(NotifyType.LOCALHOST);
            notify.setPushTime(new Date());
            notify.setDelivered(0);
            if (payloadJson != null) {
                notify.setPayloadJson(payloadJson);
            }
            notify.setSceneCode(sceneCode);
            notify.setBusinessDomain(businessDomain);
            notify.setResultText(resultText);
            list.add(notify);
        }
        return list;
    }
}
