package cn.callfans.admin.lite.ai;

import cn.callfans.admin.lite.ai.AiBotTestSupport.FakeLlm;
import cn.callfans.admin.lite.ai.AiBotTestSupport.FakePlatform;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletRequest;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AiIncidentServiceTest {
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
    void submitStoresReportStatsAndFeedback(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            JdbcTemplate jdbc = incidentDb(home);
            ErrorContextRegistry registry = new ErrorContextRegistry();
            AiIncidentService service = new AiIncidentService(jdbc, agent(home, llm, platform), registry);
            llm.say("# 处理报告\n\n任务缺少必填参数，已自动补全并验证。\n```json\n{\"status\":\"RESOLVED\",\"reasonCategory\":\"CONFIG_OR_DATA\",\"reasonDetail\":\"补全参数后验证通过\",\"rootCause\":\"任务表单缺少必填参数\",\"actions\":[\"补全必填参数\"],\"verification\":\"重新查询任务成功\",\"suggestions\":[\"保存常用参数模板\"],\"friendlySummary\":\"创建任务时少填了必填项，AI 已帮你补上并验证通过。\",\"friendlyReport\":\"### 已经处理好了\\n- 原因：任务设置里少了必填内容\\n- 处理：AI 自动补全并重新确认成功\"}\n```");
            String body = "{\"message\":\"创建任务失败：缺少必填参数\",\"pagePath\":\"/task\",\"method\":\"POST\",\"apiPath\":\"/social/task\",\"httpStatus\":200,\"bizCode\":\"500\","
                    + "\"requestId\":\"req1234567890\",\"params\":{\"data\":{\"password\":\"SECRET-PASSWORD\",\"seconds\":60}}}";
            Map<String, Object> res = service.submit(AUTH, AiBotTestSupport.J.readTree(body));
            assertEquals("RESOLVED", res.get("status"));
            assertEquals("AI_VERIFIED", res.get("resolvedBy"));
            assertEquals("CONFIG_OR_DATA", res.get("reasonCategory"));
            assertEquals("创建任务时少填了必填项，AI 已帮你补上并验证通过。", res.get("summary"));
            assertEquals("创建任务时少填了必填项，AI 已帮你补上并验证通过。", res.get("simpleSummary"));
            assertTrue(String.valueOf(res.get("simpleReportMarkdown")).contains("已经处理好了"));
            assertNotNull(res.get("report"));
            JsonNode reportNode = (JsonNode) res.get("report");
            assertTrue(reportNode.path("recommendations").toString().contains("保存常用参数模板"), "建议应从 suggestions 兜底生成");
            assertEquals("任务表单缺少必填参数", res.get("rootCause"));
            assertEquals("补全参数后验证通过", res.get("reasonDetail"));
            String markdown = String.valueOf(res.get("reportMarkdown"));
            assertTrue(markdown.contains("处理报告"));
            assertFalse(markdown.contains("\"reasonCategory\""), "报告里的机器 JSON 块不应展示给用户");
            assertNotNull(res.get("modelName"));
            JsonNode ctx = (JsonNode) res.get("errorContext");
            assertFalse(ctx.toString().contains("SECRET-PASSWORD"), "提交上下文里的密码要脱敏");
            assertTrue(ctx.toString().contains("***"));

            Map<String, Object> stats = service.stats(7);
            @SuppressWarnings("unchecked") Map<String, Object> ov = (Map<String, Object>) stats.get("overview");
            assertEquals(1L, ov.get("total"));
            assertEquals(1L, ov.get("resolved"));
            assertEquals(100.0, ov.get("resolvedRate"));

            Map<String, Object> page = service.page(1, 20, "", "", "创建任务", "", "");
            assertEquals(1L, page.get("total"));
            @SuppressWarnings("unchecked") List<Map<String, Object>> records = (List<Map<String, Object>>) page.get("records");
            long id = ((Number) records.get(0).get("id")).longValue();
            assertTrue(service.detail(id).containsKey("report"));

            Map<String, Object> fb = service.feedback(id, AiBotTestSupport.J.readTree("{\"feedback\":\"UNRESOLVED\",\"reasonCategory\":\"PERMISSION\",\"note\":\"实际是权限问题\"}"));
            assertEquals("UNRESOLVED", fb.get("status"));
            assertEquals("PERMISSION", fb.get("reasonCategory"));
            assertEquals("UNRESOLVED", fb.get("userFeedback"));
            Map<String, Object> stats2 = service.stats(7);
            @SuppressWarnings("unchecked") Map<String, Object> ov2 = (Map<String, Object>) stats2.get("overview");
            assertEquals(0L, ov2.get("resolved"));
            assertEquals(1L, ov2.get("unresolved"));
        }
    }

    @Test
    void pendingActionNeedsConfirmThenUpdatesReport(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            JdbcTemplate jdbc = incidentDb(home);
            AiIncidentService service = new AiIncidentService(jdbc, agent(home, llm, platform), new ErrorContextRegistry());
            llm.call("quick_proxy", "{\"device_ip\":\"172.25.1.21\",\"proxy\":\"204.1.93.3\"}")
               .say("已准备好代理绑定并启用，请确认。")
               .say("# 代理配置完成\n```json\n{\"status\":\"RESOLVED\",\"reasonCategory\":\"CONFIG_OR_DATA\",\"reasonDetail\":\"代理已绑定并启用\",\"rootCause\":\"设备未绑定代理\",\"actions\":[\"绑定并启用代理\"],\"verification\":\"已提交正式启用\",\"suggestions\":[]}\n```");
            String body = "{\"message\":\"设备未绑定代理\",\"pagePath\":\"/platform/asset\",\"requestId\":\"reqabcdef1234\",\"params\":{}}";
            Map<String, Object> res = service.submit(AUTH, AiBotTestSupport.J.readTree(body));
            assertEquals("NEED_CONFIRM", res.get("status"));
            @SuppressWarnings("unchecked") List<Map<String, Object>> pending = (List<Map<String, Object>>) res.get("pending");
            assertEquals(1, pending.size());
            assertEquals("quick_proxy", pending.get(0).get("tool"));
            assertFalse(platform.calls.contains("POST /platform/asset/enable"), "未确认前不能执行启用");

            long id = ((Number) res.get("id")).longValue();
            Map<String, Object> done = service.confirm(AUTH, id, String.valueOf(pending.get(0).get("id")), true);
            assertEquals("RESOLVED", done.get("status"));
            assertEquals("CONFIG_OR_DATA", done.get("reasonCategory"));
            assertTrue(platform.calls.contains("POST /platform/asset/enable"));
            assertTrue(String.valueOf(done.get("reportMarkdown")).contains("代理配置完成"));
        }
    }

    @Test
    void parseReportFallbackAndReasonNormalization() {
        AiIncidentService.AiReport r = AiIncidentService.parseReport("信息不够，无法判断", "UNRESOLVED", "AI_INSUFFICIENT", "未找到原因", "");
        assertEquals("UNRESOLVED", r.status());
        assertEquals("AI_INSUFFICIENT", r.reasonCategory());
        assertEquals("信息不够，无法判断", r.markdown());
        AiIncidentService.AiReport r2 = AiIncidentService.parseReport("```json\n{\"status\":\"unresolved\",\"reasonCategory\":\"权限不足\",\"reasonDetail\":\"没有权限\",\"rootCause\":\"角色缺少菜单权限\"}\n```", "UNRESOLVED", "OTHER", "", "");
        assertEquals("PERMISSION", r2.reasonCategory());
        assertEquals("角色缺少菜单权限", r2.rootCause());
        assertEquals("AI_INSUFFICIENT", AiIncidentService.normalizeReason("信息不足", "OTHER"));
        assertEquals("EXTERNAL_SERVICE", AiIncidentService.normalizeReason("network timeout", "OTHER"));
        AiIncidentService.AiReport r3 = AiIncidentService.parseReport("技术分析...\n```json\n{\"status\":\"UNRESOLVED\",\"reasonCategory\":\"EXTERNAL_SERVICE\",\"friendlySummary\":\"代理暂时连不上外网，所以没能启用。\",\"friendlyReport\":\"请先测试代理是否可用。\"}\n```", "UNRESOLVED", "OTHER", "", "");
        assertEquals("代理暂时连不上外网，所以没能启用。", r3.summary());
        assertEquals("请先测试代理是否可用。", r3.friendlyReport());
        assertEquals("代理暂时连不上外网，所以没能启用。", r3.friendlySummary());
    }

    @Test
    void aspectCapturesBackendExceptionByRequestId() {
        ErrorContextRegistry registry = new ErrorContextRegistry();
        AspectJProxyFactory factory = new AspectJProxyFactory(new cn.callfans.framework.web.exception.GlobalExceptionHandler());
        factory.addAspect(new ApiErrorCaptureAspect(registry));
        cn.callfans.framework.web.exception.GlobalExceptionHandler proxy = factory.getProxy();
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/social/task/1");
        req.setAttribute(RequestIdFilter.ATTR, "req-test-0001");
        proxy.handleRuntimeException(new RuntimeException("database locked", new IllegalStateException("root cause")), req);
        ErrorContextRegistry.Entry entry = registry.find("req-test-0001");
        assertNotNull(entry);
        assertEquals("RuntimeException", entry.exceptionClass());
        assertEquals("database locked", entry.message());
        assertTrue(entry.causes().stream().anyMatch(c -> c.contains("IllegalStateException")));
        assertTrue(entry.stack().contains("RuntimeException"));
        Map<String, Object> map = registry.toMap(entry);
        assertEquals("IllegalStateException: root cause", map.get("upstreamCause"));
        assertTrue(String.valueOf(map.get("causedBy")).contains("IllegalStateException: root cause"), String.valueOf(map));
        assertNull(registry.find("other"));
    }

    @Test
    void maxRoundsStillProducesClearConclusion(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            JdbcTemplate jdbc = incidentDb(home);
            AiIncidentService service = new AiIncidentService(jdbc, agent(home, llm, platform), new ErrorContextRegistry());
            for (int i = 0; i < 12; i++) llm.call("list_proxies", "{}");
            llm.say("# 无法自动修复\n\n原因：平台经代理 204.1.93.3:7513 无法访问外网，需要先在代理池测试通过后再启用。\n```json\n{\"status\":\"UNRESOLVED\",\"reasonCategory\":\"EXTERNAL_SERVICE\",\"reasonDetail\":\"代理无法访问外网，需先测试代理\",\"rootCause\":\"代理 204.1.93.3:7513 不可用\",\"actions\":[\"查询代理和测试结果\"],\"verification\":\"平台拒绝启用\",\"suggestions\":[\"先在代理池测试该代理确认可用\"]}\n```");
            String body = "{\"message\":\"业务异常：代理不可用：平台经该代理（204.1.93.3:7513）无法访问外网，请先在代理池测试该代理，确认可用后再启用\",\"pagePath\":\"/Device/NetWorkConfig\",\"requestId\":\"reqmaxrounds1\",\"params\":{}}";
            Map<String, Object> res = service.submit(AUTH, AiBotTestSupport.J.readTree(body));
            assertEquals("UNRESOLVED", res.get("status"));
            assertEquals("EXTERNAL_SERVICE", res.get("reasonCategory"));
            assertTrue(String.valueOf(res.get("rootCause")).contains("204.1.93.3"));
            assertTrue(String.valueOf(res.get("reasonDetail")).contains("代理无法访问外网"));
            @SuppressWarnings("unchecked") List<Map<String, Object>> steps = (List<Map<String, Object>>) res.get("steps");
            assertEquals(12, steps.size());
        }
    }

    @Test
    void maxRoundsWithoutConclusionExplainsOriginalFailure(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            JdbcTemplate jdbc = incidentDb(home);
            AiIncidentService service = new AiIncidentService(jdbc, agent(home, llm, platform), new ErrorContextRegistry());
            for (int i = 0; i < 12; i++) llm.call("list_proxies", "{}");
            String original = "业务异常：代理不可用：平台经该代理（204.1.93.3:7513）无法访问外网，请先在代理池测试该代理，确认可用后再启用";
            String body = "{\"message\":\"" + original + "\",\"pagePath\":\"/Device/NetWorkConfig\",\"params\":{}}";
            Map<String, Object> res = service.submit(AUTH, AiBotTestSupport.J.readTree(body));
            assertEquals("UNRESOLVED", res.get("status"));
            assertEquals("AI_INSUFFICIENT", res.get("reasonCategory"));
            String detail = String.valueOf(res.get("reasonDetail"));
            assertTrue(detail.contains("步骤上限"), detail);
            assertTrue(detail.contains("list_proxies×12"), detail);
            assertTrue(detail.contains("代理不可用"), "必须保留平台原始异常说明为什么处理不了");
            assertFalse(detail.contains("步骤过多，已停止"));
        }
    }

    @Test
    void unconfiguredCallFansAiReturnsPurchasePromptWithoutSavingIncident(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            JdbcTemplate jdbc = incidentDb(home);
            AiModelStore emptyStore = new AiModelStore(home.resolve("empty-ai"));
            AiAgentService agent = new AiAgentService(emptyStore, new OpenAiCompatClient(Duration.ofSeconds(5)),
                    new AiTools(new DocSearch(List.of())), a -> platform, false, AiAuditSink.NOOP);
            assertFalse(agent.aiConfigured());
            AiIncidentService service = new AiIncidentService(jdbc, agent, new ErrorContextRegistry());
            String body = "{\"message\":\"创建任务失败\",\"pagePath\":\"/task\",\"params\":{}}";
            Map<String, Object> res = service.submit(AUTH, AiBotTestSupport.J.readTree(body));
            assertEquals(Boolean.TRUE, res.get("notConfigured"));
            assertTrue(String.valueOf(res.get("message")).contains("购买"));
            assertEquals("https://account.callfansai.com/#/api-key", res.get("purchaseUrl"));
            assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM ai_incident", Long.class), "未配置 AI 不应生成处理记录");
            assertEquals(0, llm.callCount(), "未配置 AI 不应发起模型调用");
        }
    }

    @Test
    void parsesGuidedNextStepsAndCodeBugEvidence() {
        AiIncidentService.AiReport r = AiIncidentService.parseReport("```json\n{\"status\":\"UNRESOLVED\",\"reasonCategory\":\"PURCHASE\",\"classification\":\"PURCHASE_OR_PERMISSION\",\"reasonDetail\":\"API Key 未开通\",\"rootCause\":\"没有购买 AI 服务\",\"nextSteps\":[{\"type\":\"PURCHASE\",\"title\":\"购买 CallFans AI\",\"detail\":\"打开 account.callfansai.com 购买后复制 API Key，在机器人设置里填写\"},{\"type\":\"USER_MANUAL\",\"title\":\"配置模型\",\"detail\":\"右下角机器人 → 齿轮 → 模型配置\"}]}\n```", "UNRESOLVED", "OTHER", "", "");
        assertEquals("PURCHASE_OR_PERMISSION", r.classification());
        assertEquals(2, r.nextSteps().size());
        assertEquals("PURCHASE", r.nextSteps().get(0).get("type"));
        assertEquals("购买 CallFans AI", r.nextSteps().get(0).get("title"));

        AiIncidentService.AiReport bug = AiIncidentService.parseReport("```json\n{\"status\":\"UNRESOLVED\",\"reasonCategory\":\"OTHER\",\"classification\":\"CODE_BUG\",\"codeBugEvidence\":\"NullPointerException at TaskServiceImpl.java:88\",\"rootCause\":\"内部空指针\",\"suggestions\":[\"先重启应用临时规避\"]}\n```", "UNRESOLVED", "OTHER", "", "");
        assertEquals("CODE_BUG", bug.classification());
        assertTrue(bug.codeBugEvidence().contains("NullPointerException"));
        assertTrue(bug.nextSteps().stream().anyMatch(x -> "REPORT_BUG".equals(x.get("type"))), "代码 bug 必须包含反馈步骤");
        assertTrue(bug.nextSteps().stream().anyMatch(x -> "USER_MANUAL".equals(x.get("type"))), "旧建议也转成步骤");

        AiIncidentService.AiReport fallback = AiIncidentService.parseReport("```json\n{\"status\":\"UNRESOLVED\",\"reasonCategory\":\"CONFIG_OR_DATA\",\"reasonDetail\":\"代理配置缺失\",\"suggestions\":[\"到网络配置补全代理账号密码\"]}\n```", "UNRESOLVED", "OTHER", "", "");
        assertEquals("NEED_USER_ACTION", fallback.classification());
        assertFalse(fallback.nextSteps().isEmpty());
        assertEquals("USER_MANUAL", fallback.nextSteps().get(0).get("type"));
    }

    @Test
    void parsesRecommendationsAndSynthesizesWhenMissing() {
        AiIncidentService.AiReport r = AiIncidentService.parseReport("```json\n{\"status\":\"UNRESOLVED\",\"reasonCategory\":\"EXTERNAL_SERVICE\",\"classification\":\"NEED_USER_ACTION\",\"reasonDetail\":\"代理出口 IP 无法访问外网\",\"rootCause\":\"代理 204.1.93.3 出口不通\",\"recommendations\":[{\"type\":\"USER_MANUAL\",\"confidence\":\"HIGH\",\"title\":\"更换可用代理\",\"reason\":\"代理池测试显示该出口 IP 不通\",\"action\":\"进入代理池选择一个测试通过的替代代理，重新绑定并启用\",\"expected\":\"绑定启用成功且能访问外网\",\"fallback\":\"若没有可用代理，联系代理供应商更换 IP\"},{\"type\":\"CONTACT_ADMIN\",\"confidence\":\"MEDIUM\",\"title\":\"联系代理供应商\",\"reason\":\"当前代理出口 IP 不可用\",\"action\":\"联系供应商修复或更换出口 IP\",\"expected\":\"供应商提供可用新 IP\",\"fallback\":\"更换其他供应商\"}]}\n```", "UNRESOLVED", "OTHER", "", "");
        assertEquals(2, r.recommendations().size());
        assertEquals("更换可用代理", r.recommendations().get(0).get("title"));
        assertEquals("HIGH", r.recommendations().get(0).get("confidence"));
        assertEquals("联系代理供应商", r.recommendations().get(1).get("title"));
        assertEquals("CONTACT_ADMIN", r.recommendations().get(1).get("type"));

        AiIncidentService.AiReport fromSuggestions = AiIncidentService.parseReport("```json\n{\"status\":\"UNRESOLVED\",\"reasonCategory\":\"CONFIG_OR_DATA\",\"reasonDetail\":\"配置缺失\",\"suggestions\":[\"检查配置\"]}\n```", "UNRESOLVED", "OTHER", "", "");
        assertFalse(fromSuggestions.recommendations().isEmpty());
        assertEquals("检查配置", fromSuggestions.recommendations().get(0).get("action"));

        AiIncidentService.AiReport auto = AiIncidentService.parseReport("```json\n{\"status\":\"UNRESOLVED\",\"reasonCategory\":\"EXTERNAL_SERVICE\",\"classification\":\"EXTERNAL_WAIT\",\"reasonDetail\":\"外部服务不可达\"}\n```", "UNRESOLVED", "OTHER", "", "");
        assertFalse(auto.recommendations().isEmpty(), "未解决时必须至少生成一条建议");
        assertEquals("WAIT_RETRY", auto.recommendations().get(0).get("type"));

        AiIncidentService.AiReport resolved = AiIncidentService.parseReport("```json\n{\"status\":\"RESOLVED\",\"reasonCategory\":\"CONFIG_OR_DATA\",\"rootCause\":\"已修复\"}\n```", "UNRESOLVED", "OTHER", "", "");
        assertTrue(resolved.recommendations().isEmpty(), "已解决且模型没给建议时不强行生成");
    }

    @Test
    void recoversTruncatedJsonAndPlainMarkdownInsteadOfNoConclusion() {
        String truncated = "已核实：代理出口网络不通，不是代码问题。\n\n**建议**\n1. 到代理池测试该代理\n2. 换一个可用代理后重新启用\n\n```json\n{\"status\":\"UNRESOLVED\",\"reasonCategory\":\"EXTERNAL_SERVICE\",\"reasonDetail\":\"平台启用前检测到代理 204.1.93.3:7513 无法访问外网\",\"rootCause\":\"代理出口网络不可用\",\"actions\":[\"查询代理状态\",\"查询网络配置\"],\"verification\":\"available=false，设备在线\",\"suggestions\":[\"先用代理池测试\",\"换可用代理";
        AiIncidentService.AiReport r = AiIncidentService.parseReport(truncated, "UNRESOLVED", "AI_INSUFFICIENT", "AI 未给出明确结论", "");
        assertEquals("UNRESOLVED", r.status());
        assertEquals("EXTERNAL_SERVICE", r.reasonCategory());
        assertEquals("代理出口网络不可用", r.rootCause());
        assertTrue(r.reasonDetail().contains("204.1.93.3"));
        assertFalse(r.markdown().contains("```json"), "被截断的 JSON 块不要展示给用户");
        assertTrue(r.markdown().contains("代理出口网络不通"));
        assertFalse(r.nextSteps().isEmpty());
        assertFalse(r.recommendations().isEmpty());
        assertFalse(r.rootCause().contains("AI 未给出明确结论"));

        String plain = "## 结论\n\n平台经代理 204.1.93.3:7513 无法访问外网，所以启用被拦截，不是代码问题。\n\n你可以这样做：\n1. 到代理池测试该代理\n2. 若测试不通，联系供应商更换出口 IP 或换一个可用代理";
        AiIncidentService.AiReport p = AiIncidentService.parseReport(plain, "UNRESOLVED", "AI_INSUFFICIENT", "AI 未给出明确结论", "");
        assertEquals("EXTERNAL_SERVICE", p.reasonCategory());
        assertTrue(p.rootCause().contains("代理"));
        assertFalse(p.rootCause().contains("AI 未给出明确结论"));
        assertTrue(p.nextSteps().stream().anyMatch(x -> x.get("detail").contains("代理池测试")));
        assertFalse(p.recommendations().isEmpty());
        assertFalse(p.friendlySummary().isBlank());
    }
}
