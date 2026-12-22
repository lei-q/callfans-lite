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
    private final AiModelStore store;
    private final VoiceTranscriber voice = new VoiceTranscriber();
    private final ModelCatalog catalog = new ModelCatalog();

    @Autowired
    public LiteAiChatController(AiAgentService agent, org.springframework.core.env.Environment env) {
        this(agent, new AiModelStore(java.nio.file.Paths.get(env.getProperty("callfans.home", System.getProperty("user.home") + "/.callfans"))));
    }

    LiteAiChatController(AiAgentService agent, AiModelStore store) { this.agent = agent; this.store = store; }

    /** 语音输入：前端把录音（base64）发来，转成文字返回；文字由用户确认后再发送，不会自动执行。 */
    @PostMapping("/transcribe")
    public ResponseEntity<?> transcribe(@RequestBody JsonNode body, HttpServletRequest req) {
        return AiGuard.run(req, log, "语音识别", () -> {
            auth(req);
            byte[] audio;
            try { audio = java.util.Base64.getDecoder().decode(body.path("audio").asText("")); }
            catch (IllegalArgumentException e) { throw AiGuard.bad("录音数据不对"); }
            return java.util.Map.of("text", voice.transcribeAuto(store.load().config(), audio, text(body, "mime"), catalog));
        });
    }

    @PostMapping("/message")
    public ResponseEntity<?> message(@RequestBody JsonNode body, HttpServletRequest req) {
        return AiGuard.run(req, log, "机器人对话", () -> agent.send(auth(req), text(body, "conversationId"), body.path("text").asText("")));
    }

    /** 任务结果解读：取任务详情/日志让模型总结（一次性，不进对话历史） */
    @PostMapping("/task-summary")
    public ResponseEntity<?> taskSummary(@RequestBody JsonNode body, HttpServletRequest req) {
        return AiGuard.run(req, log, "任务结果解读", () ->
                java.util.Map.of("summary", agent.summarizeTask(auth(req), text(body, "taskId"))));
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
