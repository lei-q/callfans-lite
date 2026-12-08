package cn.callfans.admin.lite.ai;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

/** 大模型调用抽象（OpenAI 兼容）。 */
public interface LlmClient {
    /** role: system / user / assistant / tool */
    record Msg(String role, String content, List<ToolCall> toolCalls, String toolCallId) {
        public static Msg user(String c) { return new Msg("user", c, null, null); }
        public static Msg system(String c) { return new Msg("system", c, null, null); }
        public static Msg assistant(String c, List<ToolCall> calls) { return new Msg("assistant", c, calls == null || calls.isEmpty() ? null : calls, null); }
        public static Msg tool(String id, String c) { return new Msg("tool", c, null, id); }
        public Msg withContent(String c) { return new Msg(role, c, toolCalls, toolCallId); }
    }

    record ToolCall(String id, String name, String argsJson) { }

    record Reply(String content, List<ToolCall> toolCalls) {
        public boolean hasToolCalls() { return toolCalls != null && !toolCalls.isEmpty(); }
    }

    /** 调用失败（已脱敏：消息里不会有 key）。 */
    class LlmException extends RuntimeException {
        public LlmException(String m) { super(m); }
    }

    /** @param tools OpenAI 格式的 tools 数组；null 表示本次不提供工具 */
    Reply chat(AiModelStore.Model model, List<Msg> messages, JsonNode tools, int maxTokens);
}
