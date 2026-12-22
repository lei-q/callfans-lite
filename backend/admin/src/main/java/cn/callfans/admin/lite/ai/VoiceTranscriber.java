package cn.callfans.admin.lite.ai;

import cn.callfans.commons.exception.BusinessException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 语音转文字：把浏览器录下的音频发给配置好的 OpenAI 兼容 /audio/transcriptions。key 只放在头里，错误脱敏。 */
public class VoiceTranscriber {
    static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    /** 选语音用的模型：voiceId 指定的，否则当前模型；必须填了 sttModel。 */
    static AiModelStore.Model pick(AiModelStore.Config c) {
        AiModelStore.Model v = c.voiceId != null ? c.find(c.voiceId) : null;
        if (v != null && hasStt(v)) return v;
        AiModelStore.Model a = c.active();
        if (a != null && hasStt(a)) return a;
        throw new BusinessException("语音输入需要在模型配置里选一个语音识别模型并勾选「用这个模型做语音输入」。也可以直接用系统自带的听写（macOS 连按两次 fn）。");
    }

    private static boolean hasStt(AiModelStore.Model m) {
        return m != null && m.sttModel != null && !m.sttModel.isBlank();
    }

    /**
     * 自动选语音模型：优先用用户配置的语音识别模型；没配置时用当前 API Key 可用的语音模型
     * （CallFans AI 的 ASR 模型，或支持音频输入的 omni 对话模型）兜底，避免点麦克风直接报配置错误。
     */
    public String transcribeAuto(AiModelStore.Config c, byte[] audio, String mime, ModelCatalog catalog) {
        BusinessException missing;
        try {
            return transcribe(pick(c), audio, mime);
        } catch (BusinessException e) {
            missing = e;
        }
        AiModelStore.Model base = c.active();
        if (base == null || !base.hasKey() || base.baseUrl == null || base.baseUrl.isBlank() || catalog == null) throw missing;
        List<String> accessible = catalog.accessibleModels(base.apiKey);
        if (accessible.isEmpty()) throw missing;
        Map<String, String> modes = catalog.modelModes();
        // 1) 当前 key 实际可用的语音识别模型（标准 /audio/transcriptions）
        for (String id : accessible) {
            if (!"audio_transcription".equals(modes.get(id))) continue;
            try {
                AiModelStore.Model m = base.copy();
                m.provider = "openai";
                m.sttModel = id;
                return transcribe(m, audio, mime);
            } catch (BusinessException ignored) {
                // 当前模型不可用时继续尝试下一个
            }
        }
        // 2) 支持音频输入的 omni 对话模型（CallFans AI 的 qwen omni 等，走 /chat/completions 的 input_audio）
        for (String id : accessible) {
            if (!id.toLowerCase().contains("omni")) continue;
            try {
                return transcribeByChat(base, id, audio, mime);
            } catch (BusinessException ignored) {
                // 继续尝试
            }
        }
        boolean anyVoiceModel = accessible.stream().anyMatch(id -> "audio_transcription".equals(modes.get(id)) || id.toLowerCase().contains("omni"));
        if (!anyVoiceModel)
            throw new BusinessException("当前 API Key 没有可用的语音识别模型：请在账号中心为 API Key 开通语音识别模型，或改用支持音频输入的 omni 模型。也可以直接用系统自带的听写（macOS 连按两次 fn）。");
        throw missing;
    }

    /** 用支持音频输入的多模态对话模型转写：把 WAV/音频以 data URI 放进 input_audio 发给 /chat/completions。 */
    public String transcribeByChat(AiModelStore.Model m, String modelId, byte[] audio, String mime) {
        if (audio == null || audio.length < 200) throw new BusinessException("没有录到声音");
        if (audio.length > MAX_BYTES) throw new BusinessException("录音太长了（最多约 10MB）");
        String cleanedMime = mime == null || mime.isBlank() ? "audio/webm" : mime.replaceAll("[^A-Za-z0-9/+.;=-]", "");
        String format = cleanedMime.contains("wav") ? "wav" : cleanedMime.contains("mp3") || cleanedMime.contains("mpeg") ? "mp3"
                : cleanedMime.contains("ogg") ? "ogg" : cleanedMime.contains("mp4") || cleanedMime.contains("m4a") ? "mp4" : "webm";
        ObjectNode body = JSON.createObjectNode().put("model", modelId).put("temperature", 0).put("max_tokens", 500).put("stream", false);
        ArrayNode ms = body.putArray("messages");
        ObjectNode msg = ms.addObject().put("role", "user");
        ArrayNode content = msg.putArray("content");
        content.addObject().put("type", "text")
                .put("text", "请把这段语音准确转写成文字。只输出转写后的文本，不要解释、不要加引号或前缀；如果没有可识别的语音或只有噪音，输出空字符串。保留原语言，不要翻译。");
        ObjectNode in = content.addObject().put("type", "input_audio").putObject("input_audio");
        in.put("data", "data:" + cleanedMime + ";base64," + Base64.getEncoder().encodeToString(audio));
        in.put("format", format);
        try {
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(m.baseUrl.replaceAll("/+$", "") + "/chat/completions")).timeout(Duration.ofSeconds(60))
                    .header("Content-Type", "application/json");
            if (m.hasKey()) rb.header("Authorization", "Bearer " + m.apiKey);
            HttpResponse<byte[]> r = http.send(rb.POST(HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body))).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            String text = new String(r.body(), StandardCharsets.UTF_8);
            if (r.statusCode() / 100 != 2) throw new BusinessException("语音识别失败：" + OpenAiCompatClient.explain(r.statusCode(), text, m));
            JsonNode root = JSON.readTree(text);
            JsonNode c = root.path("choices").path(0).path("message").path("content");
            String out = extractText(c).strip();
            if (out.length() >= 2 && ((out.startsWith("\"") && out.endsWith("\"")) || (out.startsWith("“") && out.endsWith("”"))))
                out = out.substring(1, out.length() - 1).strip();
            if (out.startsWith("转写结果：")) out = out.substring("转写结果：".length()).strip();
            if (out.isEmpty() || out.equals("空字符串")) throw new BusinessException("没有识别到内容，请再说一次");
            return out.length() > 4000 ? out.substring(0, 4000) : out;
        } catch (BusinessException e) {
            throw e;
        } catch (java.net.http.HttpTimeoutException e) {
            throw new BusinessException("语音识别超时");
        } catch (java.io.IOException e) {
            throw new BusinessException("连不上语音识别服务（" + e.getClass().getSimpleName() + "）");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException("请求被中断");
        } catch (IllegalArgumentException e) {
            throw new BusinessException("语音服务地址格式不对");
        }
    }

    private static String extractText(JsonNode content) {
        if (content == null || content.isNull() || content.isMissingNode()) return "";
        if (content.isTextual()) return content.asText("");
        if (content.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode part : content) {
                if (part.isTextual()) sb.append(part.asText(""));
                else if (part.has("text")) sb.append(part.path("text").asText(""));
            }
            return sb.toString();
        }
        if (content.has("text")) return content.path("text").asText("");
        return "";
    }

    public String transcribe(AiModelStore.Model m, byte[] audio, String mime) {
        if (audio == null || audio.length < 200) throw new BusinessException("没有录到声音");
        if (audio.length > MAX_BYTES) throw new BusinessException("录音太长了（最多约 10MB）");
        String ext = mime != null && mime.contains("mp4") ? "mp4" : mime != null && mime.contains("ogg") ? "ogg" : "webm";
        String boundary = "----callfans" + UUID.randomUUID().toString().replace("-", "");
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            part(out, boundary, "model", m.sttModel);
            part(out, boundary, "response_format", "json");
            out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"voice." + ext + "\"\r\nContent-Type: "
                    + (mime == null || mime.isBlank() ? "audio/webm" : mime.replaceAll("[^A-Za-z0-9/+.;=-]", "")) + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            out.write(audio);
            out.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(m.baseUrl.replaceAll("/+$", "") + "/audio/transcriptions")).timeout(Duration.ofSeconds(60))
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary);
            if (m.hasKey()) rb.header("Authorization", "Bearer " + m.apiKey);
            HttpResponse<byte[]> r = http.send(rb.POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build(), HttpResponse.BodyHandlers.ofByteArray());
            String body = new String(r.body(), StandardCharsets.UTF_8);
            if (r.statusCode() / 100 != 2) throw new BusinessException("语音识别失败：" + OpenAiCompatClient.explain(r.statusCode(), body, m));
            String text = JSON.readTree(body).path("text").asText("").strip();
            if (text.isEmpty()) throw new BusinessException("没有识别到内容，请再说一次");
            return text.length() > 4000 ? text.substring(0, 4000) : text;
        } catch (BusinessException e) {
            throw e;
        } catch (java.net.http.HttpTimeoutException e) {
            throw new BusinessException("语音识别超时");
        } catch (java.io.IOException e) {
            throw new BusinessException("连不上语音识别服务（" + e.getClass().getSimpleName() + "）");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException("请求被中断");
        }
    }

    private static void part(ByteArrayOutputStream out, String boundary, String name, String value) throws java.io.IOException {
        out.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name + "\"\r\n\r\n" + value + "\r\n").getBytes(StandardCharsets.UTF_8));
    }
}
