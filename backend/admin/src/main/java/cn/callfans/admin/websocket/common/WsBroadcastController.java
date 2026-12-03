package cn.callfans.admin.websocket.common;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import com.alibaba.fastjson2.JSON;

import cn.callfans.commons.core.domain.AjaxResult;

/**
 * WebSocket 广播测试口子：给所有在线 WS 客户端推送一条消息。
 *
 * <p>用法：{@code GET /ws/broadcast?msg=hello}
 * <p>效果：所有连了任意 WS 端点（jobTask/event/waterLevel/devicePool/deviceStatusNum）的客户端
 *         onmessage 都会收到统一帧：
 *         <pre>{@code {"type":"broadcast","content":"<msg>","from":"server","time":"<ts>"}}</pre>
 *
 * <p>设计：独立于 {@code BaseNotifyCapableWebSocketHandler}（后者尚未被继承，能力无法生效），
 *         通过 {@link GlobalWsSessionRegistry} + {@link SessionRegistryWebSocketHandlerDecorator}
 *         实现，不破坏 5 个 Handler 现有逻辑，非 breaking change。
 *
 * @author callfans
 */
@RestController
@RequestMapping("/ws")
@CrossOrigin(allowedHeaders = "*", origins = "*")
public class WsBroadcastController {

    private static final Logger log = LoggerFactory.getLogger(WsBroadcastController.class);
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired
    private GlobalWsSessionRegistry registry;

    /**
     * 广播一条消息给所有在线 WS 客户端。
     *
     * @param msg 广播内容（缺省 "hello"）
     * @return AjaxResult，data 含 online/reached/failed/frame
     */
    @GetMapping("/broadcast")
    public AjaxResult<Map<String, Object>> broadcast(
            @RequestParam(name = "msg", required = false, defaultValue = "hello") String msg) {
        // 构造统一推送帧（fastjson2 序列化，避免手拼转义出错）
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "broadcast");
        payload.put("content", msg);
        payload.put("from", "server");
        payload.put("time", LocalDateTime.now().format(FMT));
        String frame = JSON.toJSONString(payload);
        TextMessage message = new TextMessage(frame);

        int reached = 0, failed = 0;
        for (WebSocketSession s : registry.all()) {
            if (!s.isOpen()) {
                continue;
            }
            try {
                // WebSocketSession.sendMessage 非线程安全，按 session 加锁
                synchronized (s) {
                    s.sendMessage(message);
                }
                reached++;
            } catch (Exception e) {
                failed++;
                log.warn("[WS-BROADCAST] 推送失败 sessionId={} : {}", s.getId(), e.getMessage());
            }
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("online", registry.count());
        stats.put("reached", reached);
        stats.put("failed", failed);
        stats.put("frame", frame);
        log.info("[WS-BROADCAST] msg='{}' reached={}/{} failed={}", msg, reached, registry.count(), failed);
        return AjaxResult.success(stats);
    }
}
