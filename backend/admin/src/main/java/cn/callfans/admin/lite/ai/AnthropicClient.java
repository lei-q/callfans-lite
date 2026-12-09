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

/** Anthropic 原生 /v1/messages 客户端。key 放在 x-api-key 头；错误信息脱敏。 */
public class AnthropicClient implements LlmClient {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private final Duration timeout;

    public AnthropicClient(Duration timeout) { this.timeout = timeout; }

    @Override
    public Reply chat(AiModelStore.Model m, List<Msg> messages, JsonNode tools, int maxTokens) {
        ObjectNode body = JSON.createObjectNode();
        body.put("model", m.model);
        body.put("max_tokens", maxTokens > 0 ? Math.max(maxTokens, 16) : 1500);
        body.put("temperature", 0.2);
        StringBuilder sys = new StringBuilder();
        ArrayNode ms = body.putArray("messages");
        for (int i = 0; i < messages.size(); i++) {
            Msg x = messages.get(i);
            switch (x.role()) {
                case "system" -> sys.append(x.content()).append('\n');
                case "user" -> ms.addObject().put("role", "user").put("content", x.content());
                case "assistant" -> {
                    ObjectNode o = ms.addObject().put("role", "assistant");
                    ArrayNode c = o.putArray("content");
                    if (x.content() != null && !x.content().isBlank()) c.addObject().put("type", "text").put("text", x.content());
                    if (x.toolCalls() != null) for (ToolCall t : x.toolCalls()) {
                        ObjectNode u = c.addObject().put("type", "tool_use").put("id", t.id()).put("name", t.name());
                        try { u.set("input", JSON.readTree(t.argsJson() == null || t.argsJson().isBlank() ? "{}" : t.argsJson())); }
                        catch (java.io.IOException e) { u.putObject("input"); }
                    }
                    if (c.isEmpty()) c.addObject().put("type", "text").put("text", "(no content)");
                }
                case "tool" -> {
                    // 连续的 tool 结果合并进同一条 user 消息
                    ObjectNode last = ms.isEmpty() ? null : (ObjectNode) ms.get(ms.size() - 1);
                    ArrayNode c;
                    if (last != null && "user".equals(last.path("role").asText()) && last.path("content").isArray()) c = (ArrayNode) last.get("content");
                    else c = ms.addObject().put("role", "user").putArray("content");
                    c.addObject().put("type", "tool_result").put("tool_use_id", x.toolCallId()).put("content", x.content());
                }
                default -> { }
            }
        }
        if (sys.length() > 0) body.put("system", sys.toString().strip());
        if (tools != null && tools.size() > 0) {
            ArrayNode ts = body.putArray("tools");
            for (JsonNode t : tools) {
                JsonNode f = t.path("function");
                ObjectNode o = ts.addObject();
                o.put("name", f.path("name").asText()).put("description", f.path("description").asText());
                o.set("input_schema", f.path("parameters"));
            }
        }
        String url = m.baseUrl.replaceAll("/+$", "").replaceAll("/v1$", "") + "/v1/messages";
        try {
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(url)).timeout(timeout)
                    .header("Content-Type", "application/json").header("anthropic-version", "2023-06-01");
            if (m.hasKey()) rb.header("x-api-key", m.apiKey);
            HttpResponse<byte[]> r = http.send(rb.POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body))).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            String text = new String(r.body(), StandardCharsets.UTF_8);
            if (r.statusCode() / 100 != 2) throw new LlmException(OpenAiCompatClient.explain(r.statusCode(), text, m));
            JsonNode root = JSON.readTree(text);
            if (!root.path("content").isArray()) throw new LlmException("模型返回的格式不是 Anthropic messages");
            StringBuilder out = new StringBuilder();
            List<ToolCall> calls = new ArrayList<>();
            for (JsonNode b : root.get("content")) {
                if ("text".equals(b.path("type").asText())) out.append(b.path("text").asText());
                else if ("tool_use".equals(b.path("type").asText()))
                    calls.add(new ToolCall(b.path("id").asText("call_" + calls.size()), b.path("name").asText(), b.path("input").toString()));
            }
            return new Reply(out.length() == 0 ? null : out.toString(), calls);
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
}
