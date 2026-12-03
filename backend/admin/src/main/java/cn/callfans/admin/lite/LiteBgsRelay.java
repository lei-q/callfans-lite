package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.regex.Pattern;

/**
 * 官方 BgsSdk 播放通道的 WebSocket 中转：手机（在 Wi-Fi 里）够不到设备所在的内网节点，所以 SDK 连这台电脑的 {@code /lan-bgs/<令牌>}，
 * 这里把消息原样转发到该设备自己的节点网关 {@code ws://<conn_ip>:<ws_port>}（文本/二进制都不改，顺序保持）。
 * <ul>
 *   <li>只对 chip_code=AIBOX_L02 且有 conn_ip / ws_port 的设备生效；上游地址来自数据库，客户端无法指定；</li>
 *   <li>只对「允许操作」的令牌开放（官方协议里触摸/按键和握手混在一起，无法在中转处区分，所以只读令牌继续用 scrcpy 的只读通道）；</li>
 *   <li>不解析、不记录消息内容。</li>
 * </ul>
 */
@Component
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteBgsRelay {
    private static final Log log = LogFactory.getLog(LiteBgsRelay.class);
    private static final Pattern IPV4 = Pattern.compile("^(\\d{1,3}\\.){3}\\d{1,3}$");

    public record Node(String ip, int port, String padCode) { }

    private final JdbcTemplate jdbc;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public LiteBgsRelay(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** 设备是否可用官方通道；可用则返回节点地址和 padCode（"VM" + 设备编号，与原 camera_web 页面一致）。 */
    public Optional<Node> lookup(long deviceId) {
        List<Map<String, Object>> r = jdbc.queryForList(
                "SELECT d.conn_ip, d.ws_port, d.device_code, s.chip_code FROM mobile_device d LEFT JOIN mobile_arm_server s ON s.id = d.arm_id WHERE d.id=? AND d.deleted=0", deviceId);
        if (r.isEmpty()) return Optional.empty();
        Map<String, Object> d = r.get(0);
        if (!"AIBOX_L02".equalsIgnoreCase(String.valueOf(d.get("chip_code")))) return Optional.empty();
        String ip = String.valueOf(d.get("conn_ip")).trim(), port = String.valueOf(d.get("ws_port")).trim(), code = String.valueOf(d.get("device_code")).trim();
        if (!IPV4.matcher(ip).matches() || !port.matches("\\d{1,5}") || code.isEmpty() || !code.matches("[A-Za-z0-9_\\-]{1,64}")) return Optional.empty();
        int p = Integer.parseInt(port);
        if (p < 1 || p > 65535) return Optional.empty();
        return Optional.of(new Node(ip, p, "VM" + code));
    }

    /** 一条中转会话（手机 ⇄ 节点）。 */
    public final class Handler extends AbstractWebSocketHandler {
        @Override
        public void afterConnectionEstablished(WebSocketSession s) {
            Node n = (Node) s.getAttributes().get("node");
            ConcurrentWebSocketSessionDecorator client = new ConcurrentWebSocketSessionDecorator(s, 10_000, 8 * 1024 * 1024);
            Relay relay = new Relay(client);
            s.getAttributes().put("relay", relay);
            relay.upstream = http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(5))
                    .buildAsync(URI.create("ws://" + n.ip() + ":" + n.port()), relay.listener);
            relay.tail = relay.upstream.thenApply(w -> (Void) null);
            relay.upstream.exceptionally(e -> {
                log.warn("连接设备节点失败 " + n.ip() + ":" + n.port() + "：" + (e.getCause() == null ? e.getMessage() : e.getCause().getMessage()));
                close(s, 1011, "设备节点不可达");
                return null;
            });
        }

        @Override protected void handleTextMessage(WebSocketSession s, TextMessage m) { Relay r = (Relay) s.getAttributes().get("relay"); if (r != null) r.toNode(w -> w.sendText(m.getPayload(), true)); }

        @Override
        protected void handleBinaryMessage(WebSocketSession s, BinaryMessage m) {
            Relay r = (Relay) s.getAttributes().get("relay");
            if (r == null) return;
            byte[] b = new byte[m.getPayloadLength()];
            m.getPayload().get(b);
            r.toNode(w -> w.sendBinary(ByteBuffer.wrap(b), true));
        }

        @Override public void afterConnectionClosed(WebSocketSession s, CloseStatus st) { Relay r = (Relay) s.getAttributes().get("relay"); if (r != null) r.closeUpstream(); }
        @Override public void handleTransportError(WebSocketSession s, Throwable e) { Relay r = (Relay) s.getAttributes().get("relay"); if (r != null) r.closeUpstream(); }
    }

    private static void close(WebSocketSession s, int code, String reason) { try { s.close(new CloseStatus(code, reason)); } catch (Exception ignored) { } }

    private static final class Relay {
        final WebSocketSession client;
        volatile CompletableFuture<java.net.http.WebSocket> upstream;
        volatile CompletableFuture<Void> tail = CompletableFuture.completedFuture(null);
        private final ByteArrayOutputStream bin = new ByteArrayOutputStream();
        private final StringBuilder txt = new StringBuilder();
        final java.net.http.WebSocket.Listener listener;

        Relay(WebSocketSession client) {
            this.client = client;
            this.listener = new java.net.http.WebSocket.Listener() {
                @Override public CompletionStage<?> onText(java.net.http.WebSocket w, CharSequence data, boolean last) {
                    txt.append(data);
                    if (last) { String s = txt.toString(); txt.setLength(0); send(new TextMessage(s)); }
                    w.request(1);
                    return null;
                }
                @Override public CompletionStage<?> onBinary(java.net.http.WebSocket w, ByteBuffer data, boolean last) {
                    byte[] part = new byte[data.remaining()];
                    data.get(part);
                    bin.write(part, 0, part.length);
                    if (last) { byte[] all = bin.toByteArray(); bin.reset(); send(new BinaryMessage(all)); }
                    w.request(1);
                    return null;
                }
                @Override public CompletionStage<?> onPing(java.net.http.WebSocket w, ByteBuffer m) { w.request(1); return w.sendPong(m); }
                @Override public CompletionStage<?> onClose(java.net.http.WebSocket w, int code, String reason) { close(client, 1000, "设备端已断开"); return null; }
                @Override public void onError(java.net.http.WebSocket w, Throwable e) { close(client, 1011, "设备端出错"); }
            };
        }

        private void send(WebSocketMessage<?> m) {
            try { if (client.isOpen()) client.sendMessage(m); } catch (Exception e) { closeUpstream(); }
        }

        /** 发往节点：串行执行（java.net.http.WebSocket 要求上一条发送完成后才能发下一条）。 */
        synchronized void toNode(java.util.function.Function<java.net.http.WebSocket, CompletableFuture<?>> op) {
            tail = tail.thenCompose(v -> upstream.thenCompose(w -> op.apply(w))).thenApply(x -> (Void) null).exceptionally(e -> null);
        }

        void closeUpstream() {
            CompletableFuture<java.net.http.WebSocket> u = upstream;
            if (u != null) u.thenAccept(w -> { try { w.sendClose(java.net.http.WebSocket.NORMAL_CLOSURE, ""); } catch (Exception ignored) { } w.abort(); });
        }
    }
}
