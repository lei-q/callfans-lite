package cn.callfans.admin.websocket.common;

import cn.callfans.mobile.api.entities.SystemNotify;
import cn.callfans.mobile.api.service.notify.ISystemNotifyService;
import com.alibaba.fastjson2.JSON;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.io.Serializable;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;

/**
 * 端到端 ACK 追踪 + 超时清理 + 兜底补偿。
 * <p>
 * 行为：
 * <ol>
 *   <li>{@link #sendAndTrack(userId, session, notify)}：把 userId/msgId 写入 pendingAcks Map，
 *       然后发送 WebSocket 消息，并注册 30s TTL 清理任务（到期还没 ACK 就从 Map 移除，
 *       下次上线时 pullUndeliveredAndPush 会把该条再推一次，由客户端幂等去重）；</li>
 *   <li>{@link #onAck(userId, msgIdStr)}：Handler 收到客户端 ack 消息后调，
 *       先从内存 pending 中移除，再调 {@link ISystemNotifyService#acknowledge(String)} 落库
 *       delivered=1；</li>
 *   <li>{@link #onDisconnect(userId, session)}：连接断开时无需额外动作，
 *       因为未 ack 的消息仍会在 delivered=0 的 DB 查询中被补偿回来。</li>
 * </ol>
 * <p>
 * 设计取舍（避免过度工程化）：
 * <ul>
 *   <li>不做「内存级 TTL 到期自动重发」：WS 连接可能在 30s 内没断开但客户端异常卡死，
 *       重发只会让 WS 缓冲区堆积；正确的补偿节点是「下次鉴权成功时 DB 级补偿」。</li>
 *   <li>不做 Redis 级 pending ack：因为 delivered DB 列已经是权威持久化层，
 *       内存 pending 只是「快速 ACK + 节省 pullUndelivered 查询」的性能优化，
 *       进程重启丢 pending 不影响一致性，只是下次上线会多推一次（客户端幂等去重）。</li>
 * </ul>
 */
@Component
public class DeliveryGuarantor {

    private static final Logger log = LoggerFactory.getLogger(DeliveryGuarantor.class);

    /** ACK 超时（秒）：不强制重试，只用于内存清理；补偿由 pullUndelivered 兜底 */
    public static final long ACK_TTL_SECONDS = 30L;

    /** pendingAcks + TTL 的容量上限，超出后直接丢弃最老条目，防止内存泄漏 */
    public static final int PENDING_MAX_CAPACITY = 100_000;

    // msgId(字符串) → PendingMsg
    private final ConcurrentHashMap<String, PendingMsg> pendingAcks = new ConcurrentHashMap<>();

    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(
            1, r -> {
                Thread t = new Thread(r, "delivery-guarantor");
                t.setDaemon(true);
                return t;
            });

    @Resource
    private ISystemNotifyService systemNotifyService;

    // ==========================================================================
    // 发送 + 追踪
    // ==========================================================================

    /**
     * 发送 SystemNotify 到指定 session 并追踪 ACK。
     * session 发送在 synchronized 内执行（Spring WebSocket 推荐），并发安全。
     *
     * @return true = 发送成功（不代表用户 ACK）；false = session 已关/IO 异常
     */
    public boolean sendAndTrack(String userId, WebSocketSession session, SystemNotify notify) throws IOException {
        if (userId == null || session == null || notify == null) return false;
        if (!session.isOpen()) return false;

        String msgId = notify.ensureMsgId();
        if (msgId == null) {
            log.warn("sendAndTrack: 通知无 msgId，不追踪 ACK, notifyId={}", notify.getNotifyId());
        } else {
            // 容量保护：超过上限直接丢老的
            if (pendingAcks.size() >= PENDING_MAX_CAPACITY) {
                Iterator<Map.Entry<String, PendingMsg>> it = pendingAcks.entrySet().iterator();
                if (it.hasNext()) {
                    Map.Entry<String, PendingMsg> oldest = it.next();
                    it.remove();
                    log.warn("pendingAcks 超过上限 {}, 丢弃最老 msgId={}", PENDING_MAX_CAPACITY, oldest.getKey());
                }
            }
            PendingMsg pending = new PendingMsg(userId, msgId);
            pendingAcks.put(msgId, pending);
            pending.future = scheduler.schedule(() -> {
                PendingMsg cur = pendingAcks.get(msgId);
                if (cur != null && cur == pending) {
                    log.debug("ACK 超时 ({}s), msgId={}, userId={}", ACK_TTL_SECONDS, msgId, userId);
                    pendingAcks.remove(msgId, cur);
                }
            }, ACK_TTL_SECONDS, TimeUnit.SECONDS);
        }

        String json;
        try {
            json = JSON.toJSONString(notify);
        } catch (Exception e) {
            log.warn("SystemNotify JSON 序列化失败, notifyId={}", notify.getNotifyId(), e);
            pendingAcks.remove(msgId);
            return false;
        }

        synchronized (session) {
            if (!session.isOpen()) {
                pendingAcks.remove(msgId);
                return false;
            }
            session.sendMessage(new TextMessage(json));
        }
        return true;
    }

    // ==========================================================================
    // ACK 回调（Handler 收到 {type:"ack", msgId:"xxx"} 时调用）
    // ==========================================================================

    /**
     * 收到客户端 ACK：移除 pending + 置 delivered=1。
     *
     * @param userId   用户 id（可选，日志用）
     * @param msgIdStr 客户端回的 msgId（应为 notifyId 字符串化 / msg_id 列）
     */
    public void onAck(String userId, String msgIdStr) {
        if (msgIdStr == null || msgIdStr.isEmpty()) return;
        PendingMsg pending = pendingAcks.remove(msgIdStr);
        if (pending != null && pending.future != null) {
            pending.future.cancel(false);
        }
        try {
            systemNotifyService.acknowledge(msgIdStr);
        } catch (Exception e) {
            // 不影响在线体验：下次上线 pullUndelivered 会补偿；客户端幂等去重
            log.warn("ACK 落库异常, userId={}, msgId={}", userId, msgIdStr, e);
        }
    }

    // ==========================================================================
    // 会话生命周期事件
    // ==========================================================================

    /**
     * 连接断开时调用：移除该 session 对应的所有 pending ACK（不强制，因为补偿机制兜底）。
     * <p>
     * 注意：由于 pending 是按 msgId 全局存储，这里并不严格按 session 过滤，
     * 只是把该用户所有 pending 清理掉（下次重连 pullUndelivered 会带回来）——
     * 如果该用户有 2 条连接同时在线，一条断开时会清掉另一条还没 ACK 的 pending，
     * 但这是安全的（只是少了一次快速 ACK 的内存路径），不会造成重复或丢失。
     */
    public void onDisconnect(String userId) {
        if (userId == null) return;
        Iterator<Map.Entry<String, PendingMsg>> it = pendingAcks.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, PendingMsg> e = it.next();
            if (userId.equals(e.getValue().userId)) {
                PendingMsg pm = e.getValue();
                if (pm.future != null) pm.future.cancel(false);
                it.remove();
            }
        }
    }

    /** 监控：当前待 ACK 数量（用于告警） */
    public int pendingCount() { return pendingAcks.size(); }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdownNow();
        pendingAcks.clear();
        log.info("DeliveryGuarantor 已关闭, 曾 pending {} 条", pendingAcks.size());
    }

    // ==========================================================================
    // 内部结构
    // ==========================================================================

    static class PendingMsg {
        final String userId;
        final String msgId;
        volatile ScheduledFuture<?> future;
        final long createdAt = System.nanoTime();

        PendingMsg(String userId, String msgId) {
            this.userId = userId;
            this.msgId = msgId;
        }
    }
}
