package cn.callfans.admin.lite.platform.notify;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 发送：测试发送、失败重发、事件发布（{@link #publish}，按订阅规则分发；Lite 里目前没有业务代码调用它，渠道只会被「发送测试 / 重发」触发）。
 * 所有向外的请求都发往用户自己配置的飞书机器人地址。
 */
@Service
public class NotifyDispatchService {
    private static final Log log = LogFactory.getLog(NotifyDispatchService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Duration TEST_TIMEOUT = Duration.ofSeconds(4);
    private static final Duration SEND_TIMEOUT = Duration.ofSeconds(6);
    private static final long[] BACKOFF_MS = {1000, 2000, 4000};

    private final JdbcTemplate jdbc;
    private final NotifyChannelService channels;
    private final NotifySecretCipher cipher;
    private final FeishuWebhookSender sender;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "notify-dispatch");
        t.setDaemon(true);
        return t;
    });
    /** 聚合窗口：channelId:eventCode → 上次真正发出的时间 */
    private final Map<String, Long> lastSent = new ConcurrentHashMap<>();

    public NotifyDispatchService(JdbcTemplate jdbc, NotifyChannelService channels, NotifySecretCipher cipher, FeishuWebhookSender sender) {
        this.jdbc = jdbc;
        this.channels = channels;
        this.cipher = cipher;
        this.sender = sender;
    }

    @PreDestroy
    void shutdown() { worker.shutdownNow(); }

    /** 测试发送：同步、不重试、超时 4 秒。失败时抛出带飞书原始 code/msg 的异常。 */
    public void sendTest(long channelId, HttpServletRequest request) {
        Map<String, Object> ch = channels.require(channelId);
        String operator = NotifyChannelService.operator();
        Map<String, Object> card = FeishuWebhookSender.testCard((String) ch.get("name"), operator);
        FeishuWebhookSender.Outcome out = sender.send(cipher.decrypt((String) ch.get("webhook_url")), secretOf(ch), card, TEST_TIMEOUT);
        insertLog("test_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12), null, "TEST", channelId, card,
                out, 0, out.success() ? 1 : 2);
        channels.audit(channelId, "TEST", out.success() ? "成功" : "失败：" + out.respMsg(), operator, request);
        raiseIfFailed(out);
    }

    /** 失败重发：仅 status=2 的记录；生成新的 event_id 并记录 origin_log_id。 */
    public void resend(long logId, HttpServletRequest request) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM notify_log WHERE id = ? AND deleted = 0", logId);
        if (rows.isEmpty()) throw new NotifyBizException(NotifyBizException.NOT_FOUND, "发送记录不存在");
        Map<String, Object> row = rows.get(0);
        if (((Number) row.get("status")).intValue() != 2) throw new NotifyBizException(NotifyBizException.NOT_FOUND, "只有失败的记录可以重发");
        Map<String, Object> ch = channels.require(((Number) row.get("channel_id")).longValue());
        Map<String, Object> card;
        try {
            card = JSON.readValue((String) row.get("request_body"), new TypeReference<Map<String, Object>>() { });
        } catch (Exception e) {
            throw new NotifyBizException(NotifyBizException.BAD_PARAM, "该记录没有可重发的内容");
        }
        long channelId = ((Number) ch.get("id")).longValue();
        FeishuWebhookSender.Outcome out = sender.send(cipher.decrypt((String) ch.get("webhook_url")), secretOf(ch), card, TEST_TIMEOUT);
        insertLog("re_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12), logId, (String) row.get("event_code"), channelId,
                card, out, 0, out.success() ? 1 : 2);
        channels.audit(channelId, "RESEND", "记录 " + logId + (out.success() ? " 重发成功" : " 重发失败"), NotifyChannelService.operator(), request);
        raiseIfFailed(out);
    }

    /** 业务方发布事件：异步按订阅规则分发（启用的渠道 + 已订阅该事件）。 */
    public void publish(String eventCode, Map<String, Object> payload) {
        NotifyEvent event = NotifyEvent.ofCode(eventCode).filter(e -> e != NotifyEvent.TEST).orElse(null);
        if (event == null) return;
        String eventId = payload != null && payload.get("eventId") != null ? String.valueOf(payload.get("eventId")) : "evt_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        worker.submit(() -> {
            try {
                dispatch(event, eventId, payload);
            } catch (Exception e) {
                log.warn("飞书通知分发失败 event=" + eventCode + "：" + e.getClass().getSimpleName());
            }
        });
    }

    private void dispatch(NotifyEvent event, String eventId, Map<String, Object> payload) {
        List<Map<String, Object>> targets = jdbc.queryForList(
                "SELECT c.* FROM notify_channel c WHERE c.deleted = 0 AND c.status = 1 AND EXISTS "
                        + "(SELECT 1 FROM notify_rule r WHERE r.channel_id = c.id AND r.event_code = ? AND r.deleted = 0 AND r.enabled = 1)", event.code());
        Map<String, Object> card = FeishuWebhookSender.eventCard(event, payload);
        for (Map<String, Object> ch : targets) {
            long channelId = ((Number) ch.get("id")).longValue();
            try {
                Long dup = jdbc.queryForObject("SELECT COUNT(*) FROM notify_log WHERE event_id = ? AND channel_id = ?", Long.class, eventId, channelId);
                if (dup != null && dup > 0) continue;
                String quiet = (String) ch.get("quiet_hours");
                if (!event.isP0() && inQuietHours(quiet)) {
                    insertDiscard(eventId, event, channelId, card, "静默时段（" + quiet + "）仅放行 P0");
                    continue;
                }
                int throttle = ((Number) ch.get("throttle_seconds")).intValue();
                String key = channelId + ":" + event.code();
                long now = System.currentTimeMillis();
                Long last = lastSent.get(key);
                if (throttle > 0 && last != null && now - last < throttle * 1000L) {
                    insertDiscard(eventId, event, channelId, card, "聚合窗口内已发送过同类事件");
                    continue;
                }
                lastSent.put(key, now);
                sendWithRetry(eventId, event, ch, channelId, card);
            } catch (DuplicateKeyException ignore) {
                // 幂等：同一事件同一渠道已有记录
            } catch (Exception e) {
                log.warn("飞书通知渠道 " + channelId + " 分发失败：" + e.getClass().getSimpleName());
            }
        }
    }

    private void sendWithRetry(String eventId, NotifyEvent event, Map<String, Object> ch, long channelId, Map<String, Object> card) throws InterruptedException {
        String webhook = cipher.decrypt((String) ch.get("webhook_url"));
        String secret = secretOf(ch);
        boolean retry = "BACKOFF_3".equals(ch.get("retry_policy"));
        FeishuWebhookSender.Outcome out = null;
        int retries = 0;
        for (int i = 0; ; i++) {
            out = sender.send(webhook, secret, card, SEND_TIMEOUT);
            boolean transientFail = !out.success() && (out.networkError() || (out.httpStatus() != null && (out.httpStatus() >= 500 || out.httpStatus() == 429)));
            if (out.success() || !retry || !transientFail || i >= BACKOFF_MS.length) break;
            Thread.sleep(BACKOFF_MS[i]);
            retries++;
        }
        insertLog(eventId, null, event.code(), channelId, card, out, retries, out.success() ? 1 : 2);
    }

    private void insertDiscard(String eventId, NotifyEvent event, long channelId, Map<String, Object> card, String reason) {
        insertLog(eventId, null, event.code(), channelId, card,
                new FeishuWebhookSender.Outcome(null, null, reason, 0, false), 0, 3);
    }

    private void insertLog(String eventId, Long origin, String eventCode, long channelId, Map<String, Object> card,
                           FeishuWebhookSender.Outcome out, int retries, int status) {
        String body;
        try { body = JSON.writeValueAsString(card); } catch (Exception e) { body = null; }
        jdbc.update("INSERT INTO notify_log (event_id, origin_log_id, event_code, channel_id, request_body, http_status, resp_code, resp_msg, retry_count, status, cost_ms) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                eventId, origin, eventCode, channelId, body, out.httpStatus(), out.respCode(), out.respMsg(), retries, status, out.costMs());
    }

    private String secretOf(Map<String, Object> ch) {
        String enc = (String) ch.get("sign_secret");
        return enc == null || enc.isEmpty() ? null : cipher.decrypt(enc);
    }

    private static void raiseIfFailed(FeishuWebhookSender.Outcome out) {
        if (out.success()) return;
        if (out.networkError()) throw new NotifyBizException(NotifyBizException.FEISHU_TIMEOUT, out.respMsg() + "，请检查网络后重试");
        String detail = out.respCode() != null ? "飞书返回 " + out.respCode() + ": " + out.respMsg() : "飞书返回 HTTP " + out.httpStatus() + (out.respMsg() == null ? "" : "：" + out.respMsg());
        throw new NotifyBizException(NotifyBizException.FEISHU_REJECT, detail);
    }

    static boolean inQuietHours(String quiet) {
        if (quiet == null || quiet.isBlank()) return false;
        try {
            String[] p = quiet.split("-");
            LocalTime start = LocalTime.parse(p[0]);
            LocalTime end = LocalTime.parse(p[1]);
            LocalTime now = LocalTime.now();
            if (start.equals(end)) return false;
            return start.isBefore(end) ? !now.isBefore(start) && now.isBefore(end) : !now.isBefore(start) || now.isBefore(end);
        } catch (Exception e) {
            return false;
        }
    }
}
