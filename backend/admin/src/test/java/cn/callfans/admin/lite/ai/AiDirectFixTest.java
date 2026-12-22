package cn.callfans.admin.lite.ai;

import cn.callfans.admin.lite.ai.AiBotTestSupport.FakeLlm;
import cn.callfans.admin.lite.ai.AiBotTestSupport.FakePlatform;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AiDirectFixTest {
    static final String KEY = "sk-TEST-SECRET-KEY-1234567890";
    static final String AUTH = "Bearer user-token-A";

    private static JdbcTemplate incidentDb(Path dir) throws Exception {
        DriverManagerDataSource ds = new DriverManagerDataSource("jdbc:sqlite:" + dir.resolve("incident.sqlite"), "", "");
        ds.setDriverClassName("org.sqlite.JDBC");
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        String sql = new String(new ClassPathResource("db/sqlite/V43__ai_incident.sql").getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        for (String part : sql.split("-- @@")) {
            String stmt = part.trim();
            if (!stmt.isEmpty()) jdbc.execute(stmt);
        }
        return jdbc;
    }

    private static AiAgentService agent(Path home, FakeLlm llm, FakePlatform platform) throws Exception {
        AiModelStore store = AiBotTestSupport.storeWithModel(home, llm.baseUrl(), KEY);
        return new AiAgentService(store, new OpenAiCompatClient(Duration.ofSeconds(5)),
                new AiTools(new DocSearch(List.of())), a -> platform, false, AiAuditSink.NOOP);
    }

    @Test
    void directFixAutoApprovesProxyActionAndResolves(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            JdbcTemplate jdbc = incidentDb(home);
            AiIncidentService service = new AiIncidentService(jdbc, agent(home, llm, platform), new ErrorContextRegistry());
            // 1) 初次分析：给出未解决建议
            llm.say("代理出口不通。\n```json\n{\"status\":\"UNRESOLVED\",\"reasonCategory\":\"EXTERNAL_SERVICE\",\"reasonDetail\":\"选用的代理出口连不上\",\"rootCause\":\"代理出口不可用\",\"classification\":\"NEED_USER_ACTION\",\"friendlySummary\":\"代理出口连不上，需要换一个代理。\",\"recommendations\":[{\"type\":\"AI_ACTION\",\"title\":\"换可用代理\",\"action\":\"测试并更换代理\"}]}\n```");
            // 2) 点击直接解决：AI 调 quick_proxy（需确认写操作）→ 自动确认 → 继续验证并输出已解决
            llm.call("quick_proxy", "{\"device_ip\":\"172.25.1.21\",\"proxy\":\"204.1.93.3\"}")
                    .say("将绑定并启用代理 204.1.93.3，系统自动确认执行。")
                    .say("代理已绑定并启用，验证通过。\n```json\n{\"status\":\"RESOLVED\",\"reasonCategory\":\"EXTERNAL_SERVICE\",\"reasonDetail\":\"已更换可用代理并启用成功\",\"rootCause\":\"原代理出口不通\",\"actions\":[\"绑定并启用代理 204.1.93.3\"],\"verification\":\"启用接口返回成功\",\"friendlySummary\":\"已自动更换并启用可用代理，问题已解决。\",\"classification\":\"AI_FIXED\"}\n```");
            String body = "{\"message\":\"启用失败，已回滚本次改动\",\"pagePath\":\"/platform/associationCenter/associationConfig\",\"params\":{}}";
            Map<String, Object> created = service.submit(AUTH, AiBotTestSupport.J.readTree(body));
            assertEquals("UNRESOLVED", created.get("status"));
            long id = ((Number) created.get("id")).longValue();
            assertFalse(platform.calls.contains("POST /platform/asset/enable"));

            Map<String, Object> fixed = service.directFix(AUTH, id);
            assertEquals("RESOLVED", fixed.get("status"));
            assertTrue(platform.calls.contains("POST /platform/asset/enable"), platform.calls.toString());
            JsonNode autoFix = (JsonNode) fixed.get("autoFix");
            assertNotNull(autoFix);
            assertTrue(autoFix.path("attempted").asBoolean());
            assertTrue(autoFix.path("success").asBoolean());
            assertTrue(String.valueOf(fixed.get("summary")).contains("自动更换"));
        }
    }

    @Test
    void directFixFailureKeepsReasonWhenCannotResolve(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            JdbcTemplate jdbc = incidentDb(home);
            AiIncidentService service = new AiIncidentService(jdbc, agent(home, llm, platform), new ErrorContextRegistry());
            llm.say("未解决。\n```json\n{\"status\":\"UNRESOLVED\",\"reasonCategory\":\"EXTERNAL_SERVICE\",\"reasonDetail\":\"代理出口连不上\",\"classification\":\"NEED_USER_ACTION\"}\n```");
            String body = "{\"message\":\"启用失败，已回滚本次改动\",\"pagePath\":\"/platform/associationCenter/associationConfig\",\"params\":{}}";
            Map<String, Object> created = service.submit(AUTH, AiBotTestSupport.J.readTree(body));
            long id = ((Number) created.get("id")).longValue();
            // 直接解决时 AI 尝试后仍失败，必须明确标识失败原因
            llm.say("无法自动修复：代理供应商已封禁出口 IP。\n```json\n{\"status\":\"UNRESOLVED\",\"reasonCategory\":\"EXTERNAL_SERVICE\",\"reasonDetail\":\"代理池中没有可用替代代理，平台拒绝启用：出口 IP 被封禁\",\"rootCause\":\"代理供应商封禁出口 IP\",\"classification\":\"NEED_USER_ACTION\"}\n```");
            Map<String, Object> failed = service.directFix(AUTH, id);
            assertEquals("UNRESOLVED", failed.get("status"));
            JsonNode autoFix = (JsonNode) failed.get("autoFix");
            assertNotNull(autoFix);
            assertTrue(autoFix.path("attempted").asBoolean());
            assertFalse(autoFix.path("success").asBoolean());
            assertTrue(autoFix.path("reason").asText().contains("代理池中没有可用替代代理"), autoFix.toString());
            assertTrue(autoFix.path("message").asText().startsWith("直接解决失败："));
            assertEquals("代理池中没有可用替代代理，平台拒绝启用：出口 IP 被封禁", failed.get("reasonDetail"));
        }
    }

    @Test
    void reanalyzeUsesNewlySwitchedModelAndUpdatesSameRecord(@TempDir Path home) throws Exception {
        try (FakeLlm llm1 = new FakeLlm(); FakeLlm llm2 = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            JdbcTemplate jdbc = incidentDb(home);
            AiModelStore store = AiBotTestSupport.storeWithModel(home, llm1.baseUrl(), KEY);
            AiModelStore.Config cfg = store.load().config();
            AiModelStore.Model m2 = new AiModelStore.Model();
            m2.id = "m2"; m2.name = "备用模型"; m2.baseUrl = llm2.baseUrl(); m2.model = "gpt-test-b"; m2.apiKey = KEY;
            cfg.models.add(m2);
            store.save(cfg);
            AiAgentService agent = new AiAgentService(store, new OpenAiCompatClient(Duration.ofSeconds(5)),
                    new AiTools(new DocSearch(List.of())), a -> platform, false, AiAuditSink.NOOP);
            AiIncidentService service = new AiIncidentService(jdbc, agent, new ErrorContextRegistry());

            llm1.say("第一次分析。\n```json\n{\"status\":\"UNRESOLVED\",\"reasonCategory\":\"CONFIG_OR_DATA\",\"reasonDetail\":\"配置缺失\",\"classification\":\"NEED_USER_ACTION\"}\n```");
            String body = "{\"message\":\"创建任务失败\",\"pagePath\":\"/task\",\"params\":{}}";
            Map<String, Object> created = service.submit(AUTH, AiBotTestSupport.J.readTree(body));
            long id = ((Number) created.get("id")).longValue();
            assertTrue(String.valueOf(created.get("modelName")).contains("gpt-test"));
            assertEquals(1, llm1.callCount());

            // 切换到备用模型（真实环境由 /lite/ai/models/active 保存 activeId；测试里的假 LLM 是 http 地址，直接改配置模拟切换）
            AiModelStore.Config switched = store.load().config();
            switched.activeId = "m2";
            store.save(switched);

            llm2.say("用新模型重新分析。\n```json\n{\"status\":\"RESOLVED\",\"reasonCategory\":\"CONFIG_OR_DATA\",\"reasonDetail\":\"已补全配置并验证通过\",\"rootCause\":\"缺少配置项\",\"classification\":\"AI_FIXED\",\"friendlySummary\":\"已用新模型分析并解决。\"}\n```");
            Map<String, Object> updated = service.reanalyze(AUTH, id);
            assertEquals(id, ((Number) updated.get("id")).longValue(), "应更新同一条异常记录");
            assertEquals("RESOLVED", updated.get("status"));
            assertTrue(String.valueOf(updated.get("modelName")).contains("gpt-test-b"), String.valueOf(updated.get("modelName")));
            assertEquals(1, llm1.callCount(), "旧模型不应再被调用");
            assertEquals(1, llm2.callCount(), "重新分析应使用切换后的新模型");
            assertTrue(String.valueOf(updated.get("summary")).contains("新模型"));
        }
    }
}
