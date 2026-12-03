package cn.callfans.admin.websocket.common;

import cn.callfans.admin.websocket.NotifyWebSocketHandler;
import cn.callfans.mobile.api.entities.SystemNotify;
import com.alibaba.fastjson2.JSON;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketSession;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/**
 * Redis Pub/Sub 监听器：收到 {@code ws:notify:{userId}} 主题消息后，
 * 路由给该用户的所有在线 session。
 * <p>
 * 本类实现 {@link MessageListener}，通过注入的
 * {@link RedisMessageListenerContainer} 在 {@link #register} 中
 * 订阅 pattern {@code ws:notify:*}。
 * <p>
 * 多实例语义：
 *   N 个 callfans-admin 实例都订阅同一条 pattern。
 *   业务侧在**任一实例**的 NotifyPublisher 调 convertAndSend，
 *   Redis 会把消息推给**所有订阅者实例**。每个实例的 NotifyRouter：
 *     - 如果该 userId 的 session 在本实例 → 推送给本实例的 session；
 *     - 否则 debug 日志"用户不在线，交给 pullUndelivered 补偿"后跳过。
 *   这样不用路由层考虑实例分布，N=1 / N>1 都适用。
 */
@Component
public class NotifyRouter implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(NotifyRouter.class);

    public static final String TOPIC_PREFIX = "ws:notify:";

    /** pattern 通配，所有 ws:notify:xxx 主题通吃 */
    public static final String PATTERN = TOPIC_PREFIX + "*";

    @Resource
    private RedisMessageListenerContainer redisMessageListenerContainer;

    @Resource
    private UserSessionManager userSessionManager;

    @Resource
    private DeliveryGuarantor deliveryGuarantor;

    @PostConstruct
    public void register() {
        redisMessageListenerContainer.addMessageListener(this, new PatternTopic(PATTERN));
        log.info("NotifyRouter 已订阅 Redis pattern: {}", PATTERN);
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        String channel = new String(message.getChannel(), StandardCharsets.UTF_8);
        String payload = new String(message.getBody(), StandardCharsets.UTF_8);
        if (!channel.startsWith(TOPIC_PREFIX)) {
            log.debug("收到非 notify 通道消息: {}", channel);
            return;
        }
        String userId = channel.substring(TOPIC_PREFIX.length());
        if (userId.isEmpty()) return;

        SystemNotify notify;
        try {
            notify = JSON.parseObject(payload, SystemNotify.class);
        } catch (Exception e) {
            log.warn("notify 消息 JSON 解析失败, userId={}, payload={}", userId, mask(payload), e);
            return;
        }
        if (notify == null) return;

        Set<WebSocketSession> sessions = userSessionManager.byUser(userId);
        // 端点隔离：站内消息只推 /ws/notify 的连接，绝不能推给 /ws/notify-alert 等同用户其它端点
        List<WebSocketSession> targets = sessions.stream()
                .filter(s -> NotifyWebSocketHandler.HANDLER_NAME.equals(
                        s.getAttributes().get(BaseNotifyCapableWebSocketHandler.ATTR_ENDPOINT)))
                .toList();
        if (targets.isEmpty()) {
            log.debug("notify 目标用户不在线（本实例无 /ws/notify 会话），交给 pullUndelivered 补偿。userId={}, msgId={}",
                    userId, notify.resolveMsgIdLong());
            return;
        }

        int sentOk = 0;
        int sentFail = 0;
        for (WebSocketSession session : targets) {
            try {
                boolean ok = deliveryGuarantor.sendAndTrack(userId, session, notify);
                if (ok) sentOk++;
                else sentFail++;
            } catch (Exception e) {
                sentFail++;
                log.warn("notify 推 session 异常, userId={}, sessionId={}", userId, session.getId(), e);
            }
        }
        if (log.isDebugEnabled()) {
            log.debug("notify 路由完成: userId={}, sessions={}, ok={}, fail={}, msgId={}",
                    userId, targets.size(), sentOk, sentFail, notify.resolveMsgIdLong());
        }
    }

    /** 日志中只保留前 100 字，防止把 payload_json 刷屏 */
    private static String mask(String payload) {
        if (payload == null) return "";
        return payload.length() <= 100 ? payload : payload.substring(0, 100) + "...(truncated)";
    }
}
