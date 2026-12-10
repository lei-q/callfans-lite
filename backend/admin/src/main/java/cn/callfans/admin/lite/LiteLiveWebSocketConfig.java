package cn.callfans.admin.lite;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.handler.BinaryWebSocketHandler;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;

/**
 * 直播预览的 WebSocket 入口：{@code /lite-ws/live/{ticket}}，票据由
 * {@code GET /social/lite/device/{id}/live/preview} 签发（30 分钟有效，断线可重连）。
 *
 * <p>媒体播放器带不上登录头，所以和实时投屏一样走「登录后签发票据 + 握手时按 Origin 校验」；
 * 这里只把内置流媒体服务的 HTTP-FLV 转给页面，不操作设备。</p>
 */
@Configuration
@ConditionalOnProperty(name = "callfans.lite.usb.enabled", havingValue = "true", matchIfMissing = true)
public class LiteLiveWebSocketConfig implements WebSocketConfigurer {
    private static final Log log = LogFactory.getLog(LiteLiveWebSocketConfig.class);
    static final String PATH = "/lite-ws/live/";

    private final LiteLiveService live;

    public LiteLiveWebSocketConfig(LiteLiveService live) {
        this.live = live;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(new Handler(), PATH + "*").addInterceptors(new Auth())
                // 只接受同源页面（Electron 窗口和本机浏览器访问的都是 127.0.0.1 上的本服务）
                .setAllowedOrigins("http://127.0.0.1:*", "http://localhost:*");
    }

    /** 握手：Origin 必须与 Host 同源，票据必须有效；把推流码放进会话属性。 */
    private final class Auth implements HandshakeInterceptor {
        @Override
        public boolean beforeHandshake(ServerHttpRequest req, ServerHttpResponse resp, WebSocketHandler h, Map<String, Object> attrs) {
            String origin = req.getHeaders().getFirst("Origin");
            String host = req.getHeaders().getFirst("Host");
            if (origin == null || host == null || !origin.endsWith("//" + host)) {
                log.warn("拒绝跨源的直播预览连接：" + origin);
                return deny(resp);
            }
            // 票据就在路径里：/lite-ws/live/{ticket}（也兼容 ?ticket= 的写法）
            String path = req.getURI().getPath();
            String ticket = path != null && path.startsWith(PATH) ? path.substring(PATH.length()) : null;
            if (ticket == null || ticket.isEmpty()) {
                ticket = UriComponentsBuilder.fromUri(req.getURI()).build().getQueryParams().getFirst("ticket");
            }
            String streamKey = live.resolvePreviewTicket(ticket);
            if (streamKey == null) {
                log.warn("拒绝无效的直播预览票据：" + ticket);
                return deny(resp);
            }
            attrs.put("streamKey", streamKey);
            return true;
        }

        @Override
        public void afterHandshake(ServerHttpRequest req, ServerHttpResponse resp, WebSocketHandler h, Exception ex) {
        }
    }

    private static boolean deny(ServerHttpResponse resp) {
        resp.setStatusCode(org.springframework.http.HttpStatus.FORBIDDEN);
        return false;
    }

    private final class Handler extends BinaryWebSocketHandler {
        @Override
        public void afterConnectionEstablished(WebSocketSession s) {
            String key = (String) s.getAttributes().get("streamKey");
            // 发送缓冲有上限：页面跟不上就丢，不把服务端内存撑爆
            live.pumpFlv(key, new ConcurrentWebSocketSessionDecorator(s, 5000, 4 * 1024 * 1024));
        }

        @Override
        public void afterConnectionClosed(WebSocketSession s, CloseStatus status) {
            // pumpFlv 的读线程会因 socket 关闭而退出
        }
    }
}