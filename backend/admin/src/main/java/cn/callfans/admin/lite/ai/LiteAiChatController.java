package cn.callfans.admin.lite.ai;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * 平台 AI 机器人对话接口。仅本机回环 + 已登录；工具调用带的是当前请求的登录凭据，所以权限与界面操作一致。
 * 写操作分两步：/message 返回「待确认操作」，用户点确认后 /confirm 才真正执行。
 */
@RestController
@RequestMapping("/lite/ai/chat")
public class LiteAiChatController {
    private static final Logger log = LoggerFactory.getLogger(LiteAiChatController.class);
    private final AiAgentService agent;

    @Autowired
    public LiteAiChatController(AiAgentService agent) { this.agent = agent; }

    @PostMapping("/message")
    public ResponseEntity<?> message(@RequestBody JsonNode body, HttpServletRequest req) {
        return AiGuard.run(req, log, "机器人对话", () -> agent.send(auth(req), text(body, "conversationId"), body.path("text").asText("")));
    }

    @PostMapping("/confirm")
    public ResponseEntity<?> confirm(@RequestBody JsonNode body, HttpServletRequest req) {
        return AiGuard.run(req, log, "机器人确认操作", () ->
                agent.confirm(auth(req), text(body, "conversationId"), text(body, "actionId"), body.path("approve").asBoolean(false)));
    }

    @PostMapping("/reset")
    public ResponseEntity<?> reset(@RequestBody JsonNode body, HttpServletRequest req) {
        return AiGuard.run(req, log, "重置对话", () -> { agent.reset(auth(req), text(body, "conversationId")); return "ok"; });
    }

    private static String auth(HttpServletRequest req) {
        String a = req.getHeader("Authorization");
        if (a == null || a.isBlank()) throw AiGuard.bad("未登录");
        return a;
    }

    private static String text(JsonNode n, String f) { return n.hasNonNull(f) ? n.get(f).asText("").trim() : ""; }
}
