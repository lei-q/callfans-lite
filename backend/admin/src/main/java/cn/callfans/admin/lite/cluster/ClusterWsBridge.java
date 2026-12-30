package cn.callfans.admin.lite.cluster;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 浏览器 ↔ 远端节点实时投屏桥（本机后端发起出站 WSS，证书指纹固定）：
 * 浏览器发来的二进制控制帧原样转给归属节点 / 主节点；远端发来的文本(meta)/二进制(H264 wire)帧原样转给浏览器。
 * 远端链路：集群对等节点（/team/cluster/ws/device/{key}）。
 */
@Service
public class ClusterWsBridge {
    private static final Logger log = LoggerFactory.getLogger(ClusterWsBridge.class);

    private final LiteClusterPeerService peers;
    private final Map<String, Bridge> bridges = new ConcurrentHashMap<>();
    private final Map<String, String> bridgeNodes = new ConcurrentHashMap<>();

    public ClusterWsBridge(LiteClusterPeerService peers) {
        this.peers = peers;
    }

    private static final class Bridge {
        final ConcurrentWebSocketSessionDecorator browser;
        final long deviceId;
        volatile WebSocket remote;
        Bridge(WebSocketSession browser, long deviceId) {
            this.browser = new ConcurrentWebSocketSessionDecorator(browser, 5000, 4 * 1024 * 1024);
            this.deviceId = deviceId;
        }
    }

    /** 设备被归属节点取消共享时，断开指向该设备虚拟引用的所有远端投屏会话。 */
    public void closeByDevice(long localDeviceId, String reason) {
        for (var it = bridges.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (e.getValue().deviceId == localDeviceId) {
                it.remove();
                closeBrowser(e.getValue(), reason);
                closeQuietly(e.getValue());
            }
        }
    }

    public void attach(WebSocketSession browserSession, ClusterTicketRegistry.RemoteTicket rt, int size, int fps,
                       boolean baseline, boolean readonly) {
        Bridge bridge = new Bridge(browserSession, rt.localDeviceId());
        Bridge old = bridges.put(browserSession.getId(), bridge);
        bridgeNodes.put(browserSession.getId(), rt.nodeId());
        if (old != null) closeQuietly(old);
        URI uri;
        try {
            String base = rt.baseUrl().replaceFirst("^https://", "wss://").replaceFirst("^http://", "ws://");
            String ticket = enc(rt.ownerTicket());
            uri = URI.create(base + "/team/cluster/ws/device/" + enc(rt.deviceKey())
                    + "?token=" + enc(rt.token()) + "&ticket=" + ticket
                    + "&size=" + size + "&fps=" + fps + "&baseline=" + (baseline ? 1 : 0) + "&readonly=" + (readonly ? 1 : 0));
        } catch (Exception e) {
            closeBrowser(bridge, "投屏地址无效");
            return;
        }
        HttpClient client = peers.client(rt.fingerprint());
        WebSocket.Builder builder = client.newWebSocketBuilder();
        ByteArrayOutputStream pending = new ByteArrayOutputStream();
        builder.buildAsync(uri, new WebSocket.Listener() {
            @Override
            public void onOpen(WebSocket webSocket) {
                bridge.remote = webSocket;
                webSocket.request(1);
            }

            @Override
            public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                try {
                    if (bridge.browser.isOpen()) bridge.browser.sendMessage(new TextMessage(data.toString()));
                } catch (Exception e) {
                    closeQuietly(bridge);
                }
                webSocket.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer data, boolean last) {
                byte[] chunk = new byte[data.remaining()];
                data.get(chunk);
                pending.write(chunk, 0, chunk.length);
                if (last) {
                    byte[] all = pending.toByteArray();
                    pending.reset();
                    try {
                        if (bridge.browser.isOpen()) bridge.browser.sendMessage(new BinaryMessage(all));
                    } catch (Exception e) {
                        closeQuietly(bridge);
                    }
                }
                webSocket.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                try {
                    if (bridge.browser.isOpen()) bridge.browser.close(new CloseStatus(4003, trim(reason)));
                } catch (Exception ignored) { }
                bridges.remove(browserSession.getId(), bridge);
                return null;
            }

            @Override
            public void onError(WebSocket webSocket, Throwable error) {
                log.info("远端投屏连接断开（{}）：{}", browserSession.getId(), error == null ? "" : error.toString());
                closeBrowser(bridge, "远端投屏连接断开");
                bridges.remove(browserSession.getId(), bridge);
            }
        }).whenComplete((ws, err) -> {
            if (err != null) {
                log.info("连接远端投屏失败（{}）：{}", rt.kind(), err.toString());
                closeBrowser(bridge, "连不上设备归属节点");
                bridges.remove(browserSession.getId(), bridge);
            }
        });
    }

    public void onBrowserBinary(String sessionId, byte[] data) {
        Bridge b = bridges.get(sessionId);
        if (b == null || b.remote == null) return;
        try {
            b.remote.sendBinary(ByteBuffer.wrap(data), true).join();
        } catch (Exception e) {
            detach(sessionId);
        }
    }

    public void onBrowserText(String sessionId, String text) {
        Bridge b = bridges.get(sessionId);
        if (b == null || b.remote == null) return;
        try {
            b.remote.sendText(text, true).join();
        } catch (Exception e) {
            detach(sessionId);
        }
    }

    public void detach(String sessionId) {
        bridgeNodes.remove(sessionId);
        Bridge b = bridges.remove(sessionId);
        if (b != null) closeQuietly(b);
    }

    /** 节点被移除/吊销时，立即断开所有指向该节点的远端投屏会话。 */
    public void closeByNode(String nodeId, String reason) {
        if (nodeId == null) return;
        for (var it = bridges.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (!nodeId.equals(bridgeNodes.get(e.getKey()))) continue;
            bridgeNodes.remove(e.getKey());
            it.remove();
            closeBrowser(e.getValue(), reason);
            closeQuietly(e.getValue());
        }
    }

    private void closeBrowser(Bridge b, String reason) {
        try {
            if (b.browser.isOpen()) b.browser.close(new CloseStatus(4003, reason));
        } catch (Exception ignored) { }
    }

    private static void closeQuietly(Bridge b) {
        try { if (b.remote != null) b.remote.sendClose(WebSocket.NORMAL_CLOSURE, "bye"); } catch (Exception ignored) { }
        try { if (b.remote != null) b.remote.abort(); } catch (Exception ignored) { }
        try { if (b.browser.isOpen()) b.browser.close(new CloseStatus(4003, "投屏已结束")); } catch (Exception ignored) { }
    }

    private static String trim(String s) {
        if (s == null || s.isBlank()) return "投屏已结束";
        return s.length() > 100 ? s.substring(0, 100) : s;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
