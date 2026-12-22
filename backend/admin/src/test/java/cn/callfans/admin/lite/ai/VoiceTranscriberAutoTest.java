package cn.callfans.admin.lite.ai;

import cn.callfans.commons.exception.BusinessException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VoiceTranscriberAutoTest {
    private static final String KEY = "sk-TEST-VOICE-KEY-123456";

    @Test
    void fallsBackToAccessibleOmniModelWhenNoVoiceModelConfigured() throws Exception {
        List<String> chatRequests = new ArrayList<>();
        List<String> chatAuth = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/models", ex -> {
            byte[] b = ("{\"data\":[{\"id\":\"qwen-audio-3.0-asr-flash\",\"mode\":\"audio_transcription\"},{\"id\":\"qwen3.8-omni-flash\",\"mode\":\"chat\"}]}")
                    .getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length); ex.getResponseBody().write(b); ex.close();
        });
        server.createContext("/v1/models", ex -> {
            byte[] b = "{\"data\":[{\"id\":\"deepseek-v4.1-flash\"},{\"id\":\"qwen3.8-omni-flash\"}]}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length); ex.getResponseBody().write(b); ex.close();
        });
        server.createContext("/v1/chat/completions", ex -> {
            chatRequests.add(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            chatAuth.add(ex.getRequestHeaders().getFirst("Authorization"));
            byte[] b = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"打开网络配置\"}}]}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length); ex.getResponseBody().write(b); ex.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            AiModelStore.Config c = new AiModelStore.Config();
            AiModelStore.Model m = new AiModelStore.Model();
            m.id = "m1"; m.name = "test"; m.provider = "openai"; m.baseUrl = base + "/v1";
            m.model = "deepseek-v4.1-flash"; m.apiKey = KEY;
            c.models.add(m); c.activeId = "m1";
            ModelCatalog catalog = new ModelCatalog(base + "/models", base + "/v1/models");

            String text = new VoiceTranscriber().transcribeAuto(c, new byte[4000], "audio/wav", catalog);
            assertEquals("打开网络配置", text);
            assertEquals(1, chatRequests.size());
            assertEquals("Bearer " + KEY, chatAuth.get(0));
            String body = chatRequests.get(0);
            assertTrue(body.contains("\"model\":\"qwen3.8-omni-flash\""));
            assertTrue(body.contains("\"type\":\"input_audio\""));
            assertTrue(body.contains("data:audio/wav;base64,"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void givesActionableErrorWhenKeyHasNoVoiceOrOmniModel() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/models", ex -> {
            byte[] b = "{\"data\":[{\"id\":\"qwen-audio-3.0-asr-flash\",\"mode\":\"audio_transcription\"}]}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length); ex.getResponseBody().write(b); ex.close();
        });
        server.createContext("/v1/models", ex -> {
            byte[] b = "{\"data\":[{\"id\":\"deepseek-v4.1-flash\"}]}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length); ex.getResponseBody().write(b); ex.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            AiModelStore.Config c = new AiModelStore.Config();
            AiModelStore.Model m = new AiModelStore.Model();
            m.id = "m1"; m.baseUrl = base + "/v1"; m.model = "deepseek-v4.1-flash"; m.apiKey = KEY;
            c.models.add(m); c.activeId = "m1";
            ModelCatalog catalog = new ModelCatalog(base + "/models", base + "/v1/models");
            BusinessException e = assertThrows(BusinessException.class,
                    () -> new VoiceTranscriber().transcribeAuto(c, new byte[4000], "audio/wav", catalog));
            assertTrue(e.getMessage().contains("当前 API Key 没有可用的语音识别模型"));
        } finally {
            server.stop(0);
        }
    }
}
