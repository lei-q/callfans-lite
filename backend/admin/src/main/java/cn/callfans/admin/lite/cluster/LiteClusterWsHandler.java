package cn.callfans.admin.lite.cluster;

import cn.callfans.admin.lite.LiteStreamService;
import cn.callfans.admin.lite.team.LiteTeamService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.BinaryWebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.lang.reflect.Proxy;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 归属节点 / 主节点侧的集群投屏 WebSocket 入口：
 * <ul>
 *   <li>{@code /team/cluster/ws/device/{deviceKey}}：集群对等节点（X-Cluster-Token 通过 ?token=）订阅本机设备实时流；</li>
 *   <li>{@code /team/cluster/ws/device-id/{deviceId}}：团队主机模式（X-Team-Token 请求头）订阅本机设备实时流。</li>
 * </ul>
 * 两者都消费本机 {@link LiteStreamService} 签发的一次性票据，然后把会话包装成 WebSocketSession 交给现有投屏服务，
 * 复用 scrcpy 通道、慢观看者丢帧与 5 秒空闲关闭逻辑。
 */
@Service
public class LiteClusterWsHandler {
    private static final Logger log = LoggerFactory.getLogger(LiteClusterWsHandler.class);
    private static final String P_CLUSTER = "/team/cluster/ws/device/";
    private static final String P_TEAM = "/team/cluster/ws/device-id/";

    private final LiteStreamService streams;
    private final LiteClusterPeerService peers;
    private final LiteClusterDeviceService devices;
    private final LiteTeamService teams;
    private final ExecutorService starter = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "lite-cluster-stream-start"); t.setDaemon(true); return t;
    });

    public LiteClusterWsHandler(LiteStreamService streams, LiteClusterPeerService peers,
                                LiteClusterDeviceService devices, LiteTeamService teams) {
        this.streams = streams;
        this.peers = peers;
        this.devices = devices;
        this.teams = teams;
    }

    // ------------------------------------------------------------------ 集群对等节点

    public HandshakeInterceptor clusterAuth() {
        return new HandshakeInterceptor() {
            @Override
            public boolean beforeHandshake(ServerHttpRequest req, ServerHttpResponse resp, WebSocketHandler h, Map<String, Object> attrs) {
                try {
                    String path = req.getURI().getRawPath();
                    int i = path.indexOf(P_CLUSTER);
                    if (i < 0) return deny(resp);
                    String key = decode(path.substring(i + P_CLUSTER.length()));
                    if (key.endsWith("/")) key = key.substring(0, key.length() - 1);
                    var q = UriComponentsBuilder.fromUri(req.getURI()).build().getQueryParams();
                    LiteClusterPeerService.Peer peer = peers.authenticate(q.getFirst("token"));
                    if (peer == null) return deny(resp);
                    Long deviceId = devices.findLocalDeviceId(key);
                    if (deviceId == null) return deny(resp);
                    int[] p = streams.consumeTicket(q.getFirst("ticket"), deviceId);
                    if (p == null) return deny(resp);
                    attrs.put("deviceId", deviceId);
                    attrs.put("size", p[0]);
                    attrs.put("fps", p[1]);
                    attrs.put("baseline", "1".equals(q.getFirst("baseline")));
                    attrs.put("readonly", "1".equals(q.getFirst("readonly")) || !"operate".equalsIgnoreCase(peer.permission()));
                    return true;
                } catch (Exception e) {
                    log.debug("集群投屏握手失败：{}", e.toString());
                    return deny(resp);
                }
            }
            @Override public void afterHandshake(ServerHttpRequest req, ServerHttpResponse resp, WebSocketHandler h, Exception ex) { }
        };
    }

    // ------------------------------------------------------------------ 团队主机模式

    public HandshakeInterceptor teamAuth() {
        return new HandshakeInterceptor() {
            @Override
            public boolean beforeHandshake(ServerHttpRequest req, ServerHttpResponse resp, WebSocketHandler h, Map<String, Object> attrs) {
                try {
                    String path = req.getURI().getRawPath();
                    int i = path.indexOf(P_TEAM);
                    if (i < 0) return deny(resp);
                    String tail = path.substring(i + P_TEAM.length());
                    if (tail.endsWith("/")) tail = tail.substring(0, tail.length() - 1);
                    long deviceId = Long.parseLong(tail);
                    String token = req.getHeaders().getFirst("X-Team-Token");
                    LiteTeamService.Member member = teams.authenticate(token);
                    if (member == null) return deny(resp);
                    var q = UriComponentsBuilder.fromUri(req.getURI()).build().getQueryParams();
                    int[] p = streams.consumeTicket(q.getFirst("ticket"), deviceId);
                    if (p == null) return deny(resp);
                    attrs.put("deviceId", deviceId);
                    attrs.put("size", p[0]);
                    attrs.put("fps", p[1]);
                    attrs.put("baseline", "1".equals(q.getFirst("baseline")));
                    attrs.put("readonly", !"operate".equalsIgnoreCase(member.permission()));
                    return true;
                } catch (Exception e) {
                    log.debug("团队投屏握手失败：{}", e.toString());
                    return deny(resp);
                }
            }
            @Override public void afterHandshake(ServerHttpRequest req, ServerHttpResponse resp, WebSocketHandler h, Exception ex) { }
        };
    }

    // ------------------------------------------------------------------ 共用 handler

    public WebSocketHandler handler() {
        return new BinaryWebSocketHandler() {
            private final Map<String, WebSocketSession> proxies = new ConcurrentHashMap<>();

            @Override
            public void afterConnectionEstablished(WebSocketSession s) {
                long deviceId = (Long) s.getAttributes().get("deviceId");
                int size = (Integer) s.getAttributes().get("size"), fps = (Integer) s.getAttributes().get("fps");
                boolean baseline = Boolean.TRUE.equals(s.getAttributes().get("baseline"));
                boolean readonly = Boolean.TRUE.equals(s.getAttributes().get("readonly"));
                Map<String, Object> attrs = new ConcurrentHashMap<>();
                attrs.put("baseline", baseline);
                attrs.put("readonly", readonly);
                WebSocketSession proxy = wrap(s, attrs);
                proxies.put(s.getId(), proxy);
                starter.execute(() -> {
                    try {
                        streams.attach(deviceId, size, fps, proxy);
                    } catch (Exception e) {
                        log.warn("集群投屏启动失败（设备 {}）：{}", deviceId, e.getMessage());
                        proxies.remove(s.getId());
                        try { s.close(new CloseStatus(4005, trim(e.getMessage()))); } catch (Exception ignored) { }
                    }
                });
            }

            @Override
            protected void handleBinaryMessage(WebSocketSession s, BinaryMessage m) {
                WebSocketSession proxy = proxies.get(s.getId());
                if (proxy != null) {
                    byte[] b = new byte[m.getPayloadLength()];
                    m.getPayload().get(b);
                    streams.onClientMessage(proxy, b);
                }
            }

            @Override
            protected void handleTextMessage(WebSocketSession s, TextMessage m) { /* 仅保留 */ }

            @Override
            public void afterConnectionClosed(WebSocketSession s, CloseStatus st) {
                WebSocketSession proxy = proxies.remove(s.getId());
                if (proxy != null) streams.detach(proxy);
            }

            @Override
            public void handleTransportError(WebSocketSession s, Throwable e) {
                WebSocketSession proxy = proxies.remove(s.getId());
                if (proxy != null) streams.detach(proxy);
            }
        };
    }

    /** 给真实 WebSocketSession 套一层自定义 attributes（LiteStreamService 把 viewer/session 存在 attributes 里）。 */
    private static WebSocketSession wrap(WebSocketSession real, Map<String, Object> attrs) {
        return (WebSocketSession) Proxy.newProxyInstance(WebSocketSession.class.getClassLoader(),
                new Class[]{WebSocketSession.class}, (proxy, method, args) -> {
                    if ("getAttributes".equals(method.getName())) return attrs;
                    try {
                        return method.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    private static boolean deny(ServerHttpResponse resp) {
        resp.setStatusCode(HttpStatus.FORBIDDEN);
        return false;
    }

    private static String decode(String s) {
        try { return URLDecoder.decode(s, StandardCharsets.UTF_8); } catch (Exception e) { return s; }
    }

    private static String trim(String m) {
        if (m == null) return "启动失败";
        return m.length() > 100 ? m.substring(0, 100) : m;
    }
}
