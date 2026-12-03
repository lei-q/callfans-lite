package cn.callfans.admin.lite.platform.notify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 飞书自定义机器人 Webhook 发送：卡片渲染、签名、HTTP 调用（直接请求飞书，不经任何远程服务）。
 * 注意：调用方只会在用户已配置渠道、并主动测试 / 命中订阅规则时才会走到这里。
 */
@Component
public class FeishuWebhookSender {
    public static final String WEBHOOK_PREFIX = "https://open.feishu.cn/open-apis/bot/v2/hook/";
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    /** 一次发送的结果：failure 为 null 表示飞书返回 code=0。 */
    public record Outcome(Integer httpStatus, String respCode, String respMsg, long costMs, boolean networkError) {
        public boolean success() { return !networkError && httpStatus != null && httpStatus == 200 && "0".equals(respCode); }
    }

    /**
     * 飞书签名：stringToSign = timestamp + "\n" + secret 作为 HMAC-SHA256 的密钥，对空串签名后 Base64。timestamp 为秒级。
     */
    public static String sign(long timestampSeconds, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec((timestampSeconds + "\n" + secret).getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return Base64.getEncoder().encodeToString(mac.doFinal(new byte[0]));
        } catch (Exception e) {
            throw new IllegalStateException("飞书签名计算失败", e);
        }
    }

    public Outcome send(String webhookUrl, String signSecret, Map<String, Object> card, Duration timeout) {
        long t0 = System.currentTimeMillis();
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            if (signSecret != null && !signSecret.isBlank()) {
                long ts = System.currentTimeMillis() / 1000L;
                body.put("timestamp", String.valueOf(ts));
                body.put("sign", sign(ts, signSecret));
            }
            body.put("msg_type", "interactive");
            body.put("card", card);
            HttpRequest req = HttpRequest.newBuilder(URI.create(webhookUrl)).timeout(timeout)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body), StandardCharsets.UTF_8)).build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            long cost = System.currentTimeMillis() - t0;
            String code = null;
            String msg = null;
            try {
                JsonNode n = JSON.readTree(resp.body());
                if (n != null && n.has("code")) code = n.get("code").asText();
                else if (n != null && n.has("StatusCode")) code = n.get("StatusCode").asText();   // 旧格式
                if (n != null && n.has("msg")) msg = n.get("msg").asText();
                else if (n != null && n.has("StatusMessage")) msg = n.get("StatusMessage").asText();
            } catch (Exception ignore) {
                msg = "飞书返回了无法解析的内容（HTTP " + resp.statusCode() + "）";
            }
            return new Outcome(resp.statusCode(), code, truncate(msg, 500), cost, false);
        } catch (HttpTimeoutException e) {
            return new Outcome(null, null, "调用飞书超时", System.currentTimeMillis() - t0, true);
        } catch (IOException e) {
            // 不带 e.getMessage()：连接类异常的消息里可能含 webhook 地址
            return new Outcome(null, null, "无法连接飞书：" + e.getClass().getSimpleName(), System.currentTimeMillis() - t0, true);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Outcome(null, null, "发送被中断", System.currentTimeMillis() - t0, true);
        } catch (Exception e) {
            return new Outcome(null, null, "发送失败：" + e.getClass().getSimpleName(), System.currentTimeMillis() - t0, true);
        }
    }

    // ---------- 卡片 ----------

    public static Map<String, Object> eventCard(NotifyEvent event, Map<String, Object> payload) {
        List<Map<String, Object>> fields = new ArrayList<>();
        for (NotifyEvent.Field f : event.fields()) {
            Object v = payload == null ? null : payload.get(f.key());
            if ("occurredAt".equals(f.key()) && (v == null || String.valueOf(v).isBlank())) v = LocalDateTime.now().format(TIME_FMT);
            fields.add(field(f.label(), safe(v)));
        }
        return card(event.label(), color(event), fields,
                payload == null || payload.get("detailUrl") == null ? null : String.valueOf(payload.get("detailUrl")));
    }

    public static Map<String, Object> testCard(String channelName, String operator) {
        return card("测试消息", "blue", List.of(
                field("渠道", safe(channelName)), field("操作人", safe(operator)),
                field("时间", LocalDateTime.now().format(TIME_FMT)), field("说明", "收到这条消息说明渠道配置正确")), null);
    }

    private static Map<String, Object> card(String title, String color, List<Map<String, Object>> fields, String url) {
        Map<String, Object> card = new LinkedHashMap<>();
        card.put("config", Map.of("wide_screen_mode", true));
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("template", color);
        header.put("title", Map.of("tag", "plain_text", "content", title));
        card.put("header", header);
        List<Map<String, Object>> elements = new ArrayList<>();
        Map<String, Object> block = new LinkedHashMap<>();
        block.put("tag", "div");
        block.put("fields", fields);
        elements.add(block);
        // 只允许 http(s) 链接，避免卡片按钮被塞进其它协议
        if (url != null && url.matches("(?i)^https?://.+")) {
            Map<String, Object> btn = new LinkedHashMap<>();
            btn.put("tag", "button");
            btn.put("text", Map.of("tag", "plain_text", "content", "查看详情"));
            btn.put("type", "default");
            btn.put("url", url);
            elements.add(Map.of("tag", "action", "actions", List.of(btn)));
        }
        card.put("elements", elements);
        return card;
    }

    private static Map<String, Object> field(String label, String value) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("is_short", true);
        f.put("text", Map.of("tag", "lark_md", "content", "**" + label + "**\n" + value));
        return f;
    }

    private static String color(NotifyEvent e) {
        return switch (e.level()) { case "P0" -> "red"; case "P1" -> "orange"; default -> "grey"; };
    }

    private static String safe(Object v) {
        if (v == null) return "—";
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? "—" : s;
    }

    private static String truncate(String s, int n) { return s == null || s.length() <= n ? s : s.substring(0, n); }
}
