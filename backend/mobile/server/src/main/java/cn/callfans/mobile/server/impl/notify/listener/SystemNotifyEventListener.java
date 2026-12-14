package cn.callfans.mobile.server.impl.notify.listener;

import cn.callfans.mobile.api.entities.SystemNotify;
import cn.callfans.mobile.api.service.notify.ISystemNotifyService;
import cn.callfans.mobile.api.service.notify.event.SystemNotifyBatchEvent;
import cn.callfans.mobile.api.service.notify.event.SystemNotifyEvent;
import cn.callfans.mobile.server.impl.notify.NotifyPublisher;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;

/**
 * 通知事件监听器（核心）。
 * <p>
 * 监听 {@link SystemNotifyEvent} / {@link SystemNotifyBatchEvent}，在主业务事务
 * 提交后（{@code AFTER_COMMIT}）统一落库 + 广播。
 * <p>
 * 设计要点（决策 3：同步执行）：
 * <ul>
 *   <li>不加 {@code @Async}，监听器在主业务线程同步执行；</li>
 *   <li>性能预估：单条 ~7ms / 批量 50 条 ~65ms，远低于 1s SLA；</li>
 *   <li>预留口子：方法保持 public，后续如某高频场景拖慢响应，只针对该方法加 {@code @Async("social-thread")}；</li>
 *   <li>{@code fallbackExecution=true}：业务方法没在事务里时也兜底执行（兼容只读场景）。</li>
 * </ul>
 * <p>
 * 异常隔离（决策 1 的 null 防御 + 阿里规范）：
 * <ul>
 *   <li>所有 catch 块打 error 日志，不向上抛，避免影响主业务；</li>
 *   <li>落库失败仅记错误日志，不补偿（需要监控告警）；</li>
 *   <li>落库成功才广播（避免广播了但 DB 没数据导致 ACK 失败）。</li>
 * </ul>
 * <p>
 * 阿里巴巴规范：单个方法 ≤ 80 行；catch 必须有日志；类名 UpperCamelCase + EventListener 后缀。
 *
 * @author lay
 * @since 2026-08-23
 */
@Component
public class SystemNotifyEventListener {

    private static final Logger log = LoggerFactory.getLogger(SystemNotifyEventListener.class);

    @Resource
    private ISystemNotifyService systemNotifyService;

    @Resource
    private NotifyPublisher notifyPublisher;

    // ==================== 单条事件 ====================

    /**
     * 单条事件监听：AFTER_COMMIT 保证主业务事务提交后才落库+广播。
     * <p>
     * fallbackExecution=true：业务方法没在事务里时也兜底执行（兼容只读场景）。
     *
     * @param event 单条通知事件
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSingle(SystemNotifyEvent event) {
        if (event == null) return;
        String userId = event.getNotifyUser();
        if (userId == null || userId.isEmpty()) {
            log.debug("notify 事件跳过：notifyUser 为空, scene={}", event.getScene());
            return;
        }
        try {
            SystemNotify notify = event.toSystemNotify();
            // mobile_system_notify.message_content 是非空列，旧事件可能没设置
            if (notify.getMessageContent() == null) {
                notify.setMessageContent(notify.getMessageTitle() == null ? "" : notify.getMessageTitle());
            }
            // 先分配主键再落库：msg_id 依赖 notifyId，落库后再赋值会让 DB 里 msg_id 长期为 NULL，
            // 进而使 ACK、pullUndelivered 补偿、客户端去重三处锚点全部失效。
            if (notify.getNotifyId() == null) {
                notify.setNotifyId(com.baomidou.mybatisplus.core.toolkit.IdWorker.getId());
            }
            notify.ensureMsgId();
            boolean saved = systemNotifyService.save(notify);
            if (!saved) {
                log.warn("notify 落库失败（save 返回 false）, scene={}, userId={}", event.getScene(), userId);
                return;
            }
            notifyPublisher.broadcastOne(notify);
            log.debug("notify 处理成功, scene={}, userId={}, msgId={}",
                    event.getScene(), userId, notify.getMsgId());
        } catch (Exception e) {
            log.error("notify 处理异常, scene={}, userId={}", event.getScene(), userId, e);
        }
    }

    // ==================== 批量事件 ====================

    /**
     * 批量事件监听：同样 AFTER_COMMIT + fallbackExecution。
     *
     * @param event 批量通知事件（每个 userId 对应一条 notify）
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onBatch(SystemNotifyBatchEvent event) {
        if (event == null) return;
        try {
            List<SystemNotify> list = event.toList();
            for (SystemNotify notify : list) {
                if (notify.getMessageContent() == null) {
                    notify.setMessageContent(notify.getMessageTitle() == null ? "" : notify.getMessageTitle());
                }
            }
            if (list.isEmpty()) {
                log.debug("notifyBatch 事件跳过：notifyUsers 为空, scene={}", event.getScene());
                return;
            }
            // 同单条：先分配主键并派生 msg_id，再批量落库，避免 DB 里 msg_id 为 NULL
            for (SystemNotify notify : list) {
                if (notify.getNotifyId() == null) {
                    notify.setNotifyId(com.baomidou.mybatisplus.core.toolkit.IdWorker.getId());
                }
                notify.ensureMsgId();
            }
            boolean saved = systemNotifyService.saveBatch(list);
            if (!saved) {
                log.warn("notifyBatch 落库失败（saveBatch 返回 false）, scene={}, count={}",
                        event.getScene(), list.size());
                return;
            }
            notifyPublisher.broadcast(list);
            log.debug("notifyBatch 处理成功, scene={}, count={}", event.getScene(), list.size());
        } catch (Exception e) {
            log.error("notifyBatch 处理异常, scene={}", event.getScene(), e);
        }
    }
}
