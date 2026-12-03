package cn.callfans.mobile.server.impl.notify;

import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.mobile.api.entities.SystemNotify;
import com.alibaba.fastjson2.JSON;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * SystemNotify → Redis Pub/Sub 广播器。
 * <p>
 * 业务侧（MobileDeviceServiceImpl.installApkToDevices 等）在
 * {@code systemNotifyService.saveBatch(list)} 之后调用 {@link #broadcast(List)}，
 * 本组件会对每条消息：
 *   1) 用 SETNX 做 5s 窗口内的幂等去重（防止同一毫秒重复 saveBatch 导致多次广播）；
 *   2) 通过 Redis Pub/Sub 主题 {@code ws:notify:{notifyUser}} 把 JSON 广播出去；
 *   3) 所有实例的 NotifyRouter 都会收到该消息，交给 UserSessionManager 推给在线用户。
 * <p>
 * 多实例语义：
 *   N 个 callfans-admin 实例都订阅同一 pattern {@code ws:notify:*}，
 *   某实例调用 broadcast 后 Redis 会把消息分发给**所有订阅者**——
 *   但只有持有该 userId session 的实例会真正 sendMessage，
 *   其他实例 `byUser(userId).isEmpty()` 直接跳过（log.debug），
 *   这样天然支持单实例或多实例部署，不需额外路由配置。
 */
@Component
public class NotifyPublisher {

    private static final Logger log = LoggerFactory.getLogger(NotifyPublisher.class);

    /** Redis Pub/Sub 主题前缀；NotifyRouter 订阅的是 ws:notify:* pattern，两者必须严格对齐 */
    public static final String TOPIC_PREFIX = "ws:notify:";

    /** 幂等去重 key 前缀（同一 msgId 5s 内不重复广播） */
    public static final String DUP_GUARD_PREFIX = "ws:notify:dup:";

    /** 默认 5 秒内重复广播直接跳过 */
    public static final long DUP_GUARD_SECONDS = 5L;

    /** StringRedisTemplate 由 Spring Boot 自动装配，无需我们声明 Bean */
    @Resource
    private StringRedisTemplate stringRedisTemplate;

    /**
     * 对列表逐条广播（落库成功后立即调用，不要等事务提交后）。
     *
     * @param list 已 saveBatch 成功的 SystemNotify 列表（要求 msgId / notifyId / notifyUser 非空）
     */
    public void broadcast(List<SystemNotify> list) {
        if (EmptyUtil.isNullOrEmpty(list)) return;
        for (SystemNotify notify : list) {
            try {
                doBroadcastOne(notify);
            } catch (Exception e) {
                log.warn("notify 广播异常, notifyId={}, notifyUser={}",
                        notify == null ? null : notify.getNotifyId(),
                        notify == null ? null : notify.getNotifyUser(), e);
                // 单条广播异常不影响后续消息；Redis Pub/Sub 断连时 Lettuce 会自动重连，下一条能成功
            }
        }
    }

    /**
     * 单条广播（也支持外部直接调用，save(notify) 之后）。
     */
    public void broadcastOne(SystemNotify notify) {
        if (notify == null) return;
        try { doBroadcastOne(notify); }
        catch (Exception e) { log.warn("notify 单条广播异常", e); }
    }

    // ==========================================================================
    // 内部
    // ==========================================================================

    private void doBroadcastOne(SystemNotify notify) {
        String notifyUser = notify.getNotifyUser();
        if (notifyUser == null || notifyUser.isEmpty()) {
            log.warn("notify 无 notifyUser，跳过广播, notifyId={}", notify.getNotifyId());
            return;
        }
        // msgId 优先取已落库生成的，否则用 notifyId 字符串化兜底
        String msgId = notify.ensureMsgId();
        if (msgId == null) {
            log.warn("notify 无法生成 msgId（notifyId 为空），跳过, notifyUser={}", notifyUser);
            return;
        }

        // 5s 幂等：SETNX key=dup:{msgId} value=1，拿到成功才广播
        try {
            Boolean first = stringRedisTemplate.opsForValue()
                    .setIfAbsent(DUP_GUARD_PREFIX + msgId, "1", Duration.ofSeconds(DUP_GUARD_SECONDS));
            if (!Boolean.TRUE.equals(first)) {
                log.debug("notify 5s 内重复广播，跳过, msgId={}, user={}", msgId, notifyUser);
                return;
            }
        } catch (Exception redisErr) {
            // Redis 异常不阻塞：最坏情况多广播一次，客户端幂等去重不影响
            log.warn("notify 幂等 SETNX 异常，继续广播, msgId={}", msgId, redisErr);
        }

        String json = safeJson(notify);
        if (json == null) return;

        stringRedisTemplate.convertAndSend(TOPIC_PREFIX + notifyUser, json);
        log.debug("notify 广播成功: topic={}, msgId={}", TOPIC_PREFIX + notifyUser, msgId);
    }

    private static final Map<Class<?>, Boolean> FASTJSON_WARNED = new ConcurrentHashMap<>();

    private String safeJson(SystemNotify notify) {
        try {
            return JSON.toJSONString(notify);
        } catch (Exception e) {
            if (FASTJSON_WARNED.putIfAbsent(SystemNotify.class, Boolean.TRUE) == null) {
                log.warn("SystemNotify JSON 序列化失败（只打印一次避免刷屏）", e);
            }
            return null;
        }
    }
}
