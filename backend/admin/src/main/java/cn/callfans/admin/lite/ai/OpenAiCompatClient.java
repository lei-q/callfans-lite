package cn.callfans.admin.lite.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** OpenAI 兼容的 /chat/completions 客户端。key 只放在 Authorization 头里，报错信息一律脱敏。 */
@org.springframework.stereotype.Component
public class OpenAiCompatClient implements LlmClient {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private final Duration timeout;

    public OpenAiCompatClient() { this(Duration.ofSeconds(60)); }
    public OpenAiCompatClient(Duration timeout) { this.timeout = timeout; this.anthropic = new AnthropicClient(timeout); }

    private final AnthropicClient anthropic;

    @Override
    public Reply chat(AiModelStore.Model m, List<Msg> messages, JsonNode tools, int maxTokens) {
        if ("anthropic".equals(m.provider)) return anthropic.chat(m, messages, tools, maxTokens);
        ObjectNode body = JSON.createObjectNode();
        body.put("model", m.model);
        body.put("temperature", 0.2);
        if (maxTokens > 0) body.put("max_tokens", maxTokens);
        ArrayNode ms = body.putArray("messages");
        for (Msg x : messages) {
            ObjectNode o = ms.addObject();
            o.put("role", x.role());
            if (x.content() != null) o.put("content", x.content()); else o.putNull("content");
            if (x.toolCallId() != null) o.put("tool_call_id", x.toolCallId());
            if (x.toolCalls() != null) {
                ArrayNode tc = o.putArray("tool_calls");
                for (ToolCall c : x.toolCalls()) {
                    ObjectNode t = tc.addObject();
                    t.put("id", c.id()); t.put("type", "function");
                    t.putObject("function").put("name", c.name()).put("arguments", c.argsJson());
                }
            }
        }
        if (tools != null && tools.size() > 0) { body.set("tools", tools); body.put("tool_choice", "auto"); }
        String url = m.baseUrl.replaceAll("/+$", "") + "/chat/completions";
        try {
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url)).timeout(timeout)
                    .header("Content-Type", "application/json");
            if (m.hasKey()) rb.header("Authorization", "Bearer " + m.apiKey);
            HttpResponse<byte[]> r = http.send(rb.POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body))).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            String text = new String(r.body(), StandardCharsets.UTF_8);
            if (r.statusCode() / 100 != 2) throw new LlmException(explain(r.statusCode(), text, m));
            JsonNode root = JSON.readTree(text);
            JsonNode msg = root.path("choices").path(0).path("message");
            if (msg.isMissingNode()) throw new LlmException("模型返回的格式不是 OpenAI 兼容的 chat/completions");
            List<ToolCall> calls = new ArrayList<>();
            for (JsonNode c : msg.path("tool_calls")) {
                String args = c.path("function").path("arguments").asText("{}");
                calls.add(new ToolCall(c.path("id").asText("call_" + calls.size()), c.path("function").path("name").asText(""), args));
            }
            return new Reply(msg.path("content").isNull() ? null : msg.path("content").asText(null), calls);
        } catch (LlmException e) {
            throw e;
        } catch (java.net.http.HttpTimeoutException e) {
            throw new LlmException("模型响应超时（" + timeout.toSeconds() + " 秒）");
        } catch (java.io.IOException e) {
            throw new LlmException("连不上模型服务（" + e.getClass().getSimpleName() + "），请检查地址和网络");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("请求被中断");
        } catch (IllegalArgumentException e) {
            throw new LlmException("模型服务地址格式不对");
        }
    }

    static String explain(int status, String body, AiModelStore.Model m) {
        String hint = switch (status) {
            case 401, 403 -> "API key 无效或没有权限";
            case 404 -> "地址或模型名不对（接口路径 /chat/completions 不存在或模型不存在）";
            case 429 -> "请求太频繁或额度不足";
            default -> "模型服务返回 HTTP " + status;
        };
        String snippet = redact(body, m.apiKey);
        if (snippet.length() > 160) snippet = snippet.substring(0, 160) + "…";
        return hint + (snippet.isBlank() ? "" : "：" + snippet.replaceAll("\\s+", " "));
    }

    /** 把 key 从任何要展示/记录的文本里抹掉。 */
    static String redact(String s, String key) {
        if (s == null) return "";
        if (key != null && key.length() >= 6) s = s.replace(key, "***");
        return s;
    }
}
