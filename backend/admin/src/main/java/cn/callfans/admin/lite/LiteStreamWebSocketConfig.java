package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.*;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.handler.BinaryWebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 实时投屏的 WebSocket 入口：{@code /lite-ws/device/{id}?ticket=…}，票据由 POST /social/lite/device/{id}/stream-ticket 签发（一次性、30 秒有效）。 */
@Configuration
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteStreamWebSocketConfig implements WebSocketConfigurer {
    private static final Log log = LogFactory.getLog(LiteStreamWebSocketConfig.class);
    static final String PATH = "/lite-ws/device/";

    private final LiteStreamService streams;
    private final LiteLanShareService lan;
    private final LiteBgsRelay relay;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.admin.lite.cluster.ClusterTicketRegistry clusterTickets;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.admin.lite.cluster.ClusterWsBridge clusterWsBridge;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private cn.callfans.admin.lite.cluster.LiteClusterWsHandler clusterWsHandler;
    /** 启动设备端服务要几秒钟，不能占着 WebSocket 的 IO 线程。 */
    private final ExecutorService starter = Executors.newCachedThreadPool(r -> { Thread t = new Thread(r, "lite-stream-start"); t.setDaemon(true); return t; });

    public LiteStreamWebSocketConfig(LiteStreamService streams, LiteLanShareService lan, LiteBgsRelay relay) { this.streams = streams; this.lan = lan; this.relay = relay; }

    /** 单条 WebSocket 消息上限：默认只有 8KB，官方 SDK 的握手/控制消息可能更大（上限 256KB，仍远小于视频帧）。 */
    @org.springframework.context.annotation.Bean
    public org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean liteWebSocketContainer() {
        var c = new org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean();
        c.setMaxTextMessageBufferSize(256 * 1024);
        c.setMaxBinaryMessageBufferSize(256 * 1024);
        return c;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(new Handler(), PATH + "*").addInterceptors(new Auth())
                // 只接受同源页面（Electron 窗口和本机浏览器访问的都是 127.0.0.1 上的本服务）；握手拦截器里再校验 Origin
                .setAllowedOrigins("http://127.0.0.1:*", "http://localhost:*");
        // 手机扫码观看：凭令牌，只读，固定 720 / 30fps（软解 + WebGL 渲染下手机也跟得上）；Origin 必须与 Host 一致（同源页面）
        registry.addHandler(new LanHandler(), "/lan-ws/*").addInterceptors(new LanAuth()).setAllowedOriginPatterns("*");
        registry.addHandler(relay.new Handler(), "/lan-bgs/*").addInterceptors(new BgsAuth()).setAllowedOriginPatterns("*");
        // 集群/团队主机侧的实时投屏入口（走团队 HTTPS 端口 13202，由对端节点或团队成员带令牌订阅）
        if (clusterWsHandler != null) {
            registry.addHandler(clusterWsHandler.handler(), "/team/cluster/ws/device/*")
                    .addInterceptors(clusterWsHandler.clusterAuth()).setAllowedOriginPatterns("*");
            registry.addHandler(clusterWsHandler.handler(), "/team/cluster/ws/device-id/*")
                    .addInterceptors(clusterWsHandler.teamAuth()).setAllowedOriginPatterns("*");
        }
    }

    /** 官方通道中转的握手：令牌必须有效且允许操作，且设备支持官方通道；上游节点地址来自数据库。 */
    private final class BgsAuth implements HandshakeInterceptor {
        @Override
        public boolean beforeHandshake(ServerHttpRequest req, ServerHttpResponse resp, WebSocketHandler h, Map<String, Object> attrs) {
            String origin = req.getHeaders().getFirst("Origin"), host = req.getHeaders().getFirst("Host");
            if (origin != null && host != null && !origin.endsWith("//" + host)) return deny(resp);
            String path = req.getURI().getPath();
            var node = lan.bgsNode(path.substring(path.lastIndexOf('/') + 1));
            if (node.isEmpty()) return deny(resp);
            attrs.put("node", node.get());
            return true;
        }
        @Override public void afterHandshake(ServerHttpRequest req, ServerHttpResponse resp, WebSocketHandler h, Exception ex) { }
    }

    private final class LanAuth implements HandshakeInterceptor {
        @Override
        public boolean beforeHandshake(ServerHttpRequest req, ServerHttpResponse resp, WebSocketHandler h, Map<String, Object> attrs) {
            String origin = req.getHeaders().getFirst("Origin"), host = req.getHeaders().getFirst("Host");
            if (origin != null && host != null && !origin.endsWith("//" + host)) return deny(resp);
            String path = req.getURI().getPath();
            String token = path.substring(path.lastIndexOf('/') + 1);
            long id = lan.resolve(token);
            if (id < 0) return deny(resp);
            attrs.put("deviceId", id);
            // 清晰度由页面按手机的解码能力选（720 流畅 / 1280 高清），手机端上限 1280、30fps
            var q = UriComponentsBuilder.fromUri(req.getURI()).build().getQueryParams();
            // hw=1：手机用 WebCodecs 硬解（HTTPS 安全上下文下才有）——可以用 high 档，最高 1920；否则只能 baseline + 软解，最高 1280
            boolean hw = "1".equals(q.getFirst("hw"));
            String sz = q.getFirst("size");
            int size = "1920".equals(sz) && hw ? 1920 : "1280".equals(sz) ? 1280 : 720;
            attrs.put("size", size);
            attrs.put("fps", 30);
            attrs.put("hw", hw);
            attrs.put("readonly", !lan.canControl(token));
            attrs.put("baseline", !Boolean.TRUE.equals(attrs.get("hw")));   // 软解码器只认 baseline；硬解不限
            return true;
        }
        @Override public void afterHandshake(ServerHttpRequest req, ServerHttpResponse resp, WebSocketHandler h, Exception ex) { }
    }

    private final class LanHandler extends BinaryWebSocketHandler {
        private final Handler delegate = new Handler();
        @Override public void afterConnectionEstablished(WebSocketSession s) { delegate.afterConnectionEstablished(s); }
        @Override protected void handleBinaryMessage(WebSocketSession s, BinaryMessage m) { delegate.handleBinaryMessage(s, m); }
        @Override public void afterConnectionClosed(WebSocketSession s, CloseStatus st) { streams.detach(s); }
        @Override public void handleTransportError(WebSocketSession s, Throwable e) { streams.detach(s); }
    }

    private final class Auth implements HandshakeInterceptor {
        @Override
        public boolean beforeHandshake(ServerHttpRequest req, ServerHttpResponse resp, WebSocketHandler h, Map<String, Object> attrs) {
            String path = req.getURI().getPath();
            String origin = req.getHeaders().getFirst("Origin");
            String host = req.getHeaders().getFirst("Host");
            if (origin != null && host != null && !origin.endsWith("//" + host)) { log.warn("拒绝跨源的投屏连接：" + origin); return deny(resp); }
            long id;
            try { id = Long.parseLong(path.substring(path.lastIndexOf('/') + 1)); } catch (RuntimeException e) { return false; }
            String ticket = UriComponentsBuilder.fromUri(req.getURI()).build().getQueryParams().getFirst("ticket");
            int[] p = streams.consumeTicket(ticket, id);
            if (p == null) {
                // 远端设备：票据由归属节点/主节点签发，本机在代理 stream-ticket 时登记了映射
                cn.callfans.admin.lite.cluster.ClusterTicketRegistry.RemoteTicket rt =
                        clusterTickets == null ? null : clusterTickets.take(ticket, id);
                if (rt == null) return deny(resp);
                attrs.put("deviceId", id);
                attrs.put("size", rt.size());
                attrs.put("fps", rt.fps());
                attrs.put("baseline", false);
                attrs.put("readonly", false);
                attrs.put("clusterRemote", rt);
                return true;
            }
            attrs.put("deviceId", id);
            attrs.put("size", p[0]);
            attrs.put("fps", p[1]);
            return true;
        }

        @Override public void afterHandshake(ServerHttpRequest req, ServerHttpResponse resp, WebSocketHandler h, Exception ex) { }
    }

    private final class Handler extends BinaryWebSocketHandler {
        @Override
        public void afterConnectionEstablished(WebSocketSession s) {
            long id = (Long) s.getAttributes().get("deviceId");
            int size = (Integer) s.getAttributes().get("size"), fps = (Integer) s.getAttributes().get("fps");
            Object remote = s.getAttributes().get("clusterRemote");
            if (remote instanceof cn.callfans.admin.lite.cluster.ClusterTicketRegistry.RemoteTicket rt) {
                if (clusterWsBridge == null) {
                    try { s.close(new CloseStatus(4005, "集群投屏未启用")); } catch (Exception ignored) { }
                    return;
                }
                clusterWsBridge.attach(s, rt, size, fps,
                        Boolean.TRUE.equals(s.getAttributes().get("baseline")),
                        Boolean.TRUE.equals(s.getAttributes().get("readonly")));
                return;
            }
            starter.execute(() -> {
                try {
                    streams.attach(id, size, fps, s);
                } catch (Exception e) {
                    log.warn("实时投屏启动失败（设备 " + id + "）：" + e.getMessage());
                    try { s.close(new CloseStatus(4005, trim(e.getMessage()))); } catch (Exception ignored) { }
                }
            });
        }

        @Override
        protected void handleBinaryMessage(WebSocketSession s, BinaryMessage m) {
            byte[] b = new byte[m.getPayloadLength()];
            m.getPayload().get(b);
            if (s.getAttributes().get("clusterRemote") != null) {
                if (clusterWsBridge != null) clusterWsBridge.onBrowserBinary(s.getId(), b);
                return;
            }
            streams.onClientMessage(s, b);
        }

        @Override public void afterConnectionClosed(WebSocketSession s, CloseStatus st) {
            if (s.getAttributes().get("clusterRemote") != null) {
                if (clusterWsBridge != null) clusterWsBridge.detach(s.getId());
                return;
            }
            streams.detach(s);
        }

        @Override public void handleTransportError(WebSocketSession s, Throwable e) {
            if (s.getAttributes().get("clusterRemote") != null) {
                if (clusterWsBridge != null) clusterWsBridge.detach(s.getId());
                return;
            }
            streams.detach(s);
        }
    }

    private static boolean deny(ServerHttpResponse resp) { resp.setStatusCode(org.springframework.http.HttpStatus.FORBIDDEN); return false; }

    private static String trim(String m) { return m == null ? "启动失败" : m.length() > 100 ? m.substring(0, 100) : m; }
}
