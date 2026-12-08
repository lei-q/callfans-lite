package cn.callfans.admin.lite.ai;

import cn.callfans.commons.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

/** 语音转文字：把浏览器录下的音频发给配置好的 OpenAI 兼容 /audio/transcriptions。key 只放在头里，错误脱敏。 */
public class VoiceTranscriber {
    static final int MAX_BYTES = 10 * 1024 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    /** 选语音用的模型：voiceId 指定的，否则当前模型；必须填了 sttModel 且是 OpenAI 兼容接口。 */
    static AiModelStore.Model pick(AiModelStore.Config c) {
        AiModelStore.Model m = c.voiceId != null && c.find(c.voiceId) != null ? c.find(c.voiceId) : c.active();
        if (m == null || m.sttModel == null || m.sttModel.isBlank() || !"openai".equals(m.provider))
            throw new BusinessException("语音输入需要一个支持语音识别的模型：在「AI 模型」里给某个 OpenAI 兼容模型填写「语音识别模型名」（如 whisper-1）并勾选用于语音输入。也可以直接用系统自带的听写（macOS 连按两次 fn）。");
        return m;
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
