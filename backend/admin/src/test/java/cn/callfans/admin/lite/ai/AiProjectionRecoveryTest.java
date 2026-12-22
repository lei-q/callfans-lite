package cn.callfans.admin.lite.ai;

import cn.callfans.admin.lite.ai.AiAgentService.Turn;
import cn.callfans.admin.lite.ai.AiBotTestSupport.FakeLlm;
import cn.callfans.admin.lite.ai.AiBotTestSupport.FakePlatform;
import cn.callfans.admin.lite.ai.AiSkillStore.Skill;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AiProjectionRecoveryTest {
    static final String KEY = "sk-TEST-SECRET-KEY-1234567890";
    static final String AUTH = "Bearer user-token-A";

    private static AiAgentService agent(Path home, FakeLlm llm, FakePlatform platform) throws Exception {
        AiModelStore store = AiBotTestSupport.storeWithModel(home, llm.baseUrl(), KEY);
        return new AiAgentService(store, new OpenAiCompatClient(Duration.ofSeconds(5)),
                new AiTools(new DocSearch(List.of())), a -> platform, false, AiAuditSink.NOOP);
    }

    @Test
    void projectionSkillIsBuiltinAndSearchable() {
        AiSkillStore store = new AiSkillStore(null);
        assertTrue(AiSkillStore.BUILTIN_NAMES.contains("projection-recovery"));
        Skill s = store.find("projection-recovery");
        assertNotNull(s);
        assertTrue(s.title.contains("投屏"));
        assertTrue(s.operations.contains("check_projection_status"));
        assertTrue(s.operations.contains("recover_projection"));
        List<java.util.Map<String, Object>> hits = store.search("实时投屏失败 黑屏 卡死", null, 3);
        assertFalse(hits.isEmpty());
        assertEquals("projection-recovery", hits.get(0).get("name"), hits.toString());
        assertTrue(store.catalogForPrompt().contains("projection-recovery"));
    }

    @Test
    void aiCanDiagnoseAndRecoverProjection(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            AiAgentService agent = agent(home, llm, platform);
            llm.call("check_projection_status", "{\"device_id\":\"101\"}")
                    .call("recover_projection", "{\"device_id\":\"101\"}")
                    .say("已重置该设备的投屏会话并重启 adb 服务，请重新打开实时投屏确认画面。");
            Turn t = agent.send(AUTH, null, "实时投屏黑屏打不开，帮我恢复投屏");
            assertTrue(t.pending().isEmpty(), "recover_projection 应直接执行恢复，不弹确认等待");
            assertTrue(platform.calls.contains("GET /lite/diagnostics/projection?deviceId=101"), platform.calls.toString());
            assertTrue(platform.calls.contains("POST /lite/diagnostics/projection/recover"), platform.calls.toString());
            assertEquals(1, platform.projectionRecoveries);
            org.json.JSONObject body = new org.json.JSONObject(platform.bodies.get(platform.calls.indexOf("POST /lite/diagnostics/projection/recover")).toString());
            assertEquals("101", body.optString("deviceId"));
            assertEquals(1, platform.bodies.get(platform.calls.indexOf("POST /lite/diagnostics/projection/recover")).path("restartAdb").asBoolean() ? 1 : 0);
            assertTrue(t.reply().contains("投屏"));
            String lastPrompt = llm.requests.get(2);
            assertTrue(lastPrompt.contains("failureReason") || lastPrompt.contains("adbRestarted"), lastPrompt);
        }
    }

    @Test
    void projectionToolSummarizerAndRetryAdbFalse(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            AiAgentService agent = agent(home, llm, platform);
            llm.call("recover_projection", "{\"serial\":\"SER1\",\"restart_adb\":false}")
                    .say("已重置投屏会话，未重启 adb。");
            Turn t = agent.send(AUTH, null, "投屏卡死，重置一下");
            assertTrue(t.pending().isEmpty());
            var body = platform.bodies.get(platform.calls.indexOf("POST /lite/diagnostics/projection/recover"));
            assertEquals("SER1", body.path("serial").asText());
            assertFalse(body.path("restartAdb").asBoolean(true));
            assertEquals(1, platform.projectionRecoveries);
        }
    }
}
