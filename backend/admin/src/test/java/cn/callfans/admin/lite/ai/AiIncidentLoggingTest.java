package cn.callfans.admin.lite.ai;

import cn.callfans.admin.lite.ai.AiAgentService.Turn;
import cn.callfans.admin.lite.ai.AiBotTestSupport.FakeLlm;
import cn.callfans.admin.lite.ai.AiBotTestSupport.FakePlatform;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AiIncidentLoggingTest {
    static final String KEY = "sk-TEST-SECRET-KEY-1234567890";
    static final String AUTH = "Bearer user-token-A";

    private static JdbcTemplate incidentDb(Path dir) throws Exception {
        DriverManagerDataSource ds = new DriverManagerDataSource("jdbc:sqlite:" + dir.resolve("incident.sqlite"), "", "");
        ds.setDriverClassName("org.sqlite.JDBC");
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        String sql = new String(new org.springframework.core.io.ClassPathResource("db/sqlite/V43__ai_incident.sql").getInputStream().readAllBytes(), StandardCharsets.UTF_8);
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
    void collectorGathersBackendAndTaskLogsRedacted(@TempDir Path home) throws Exception {
        Path logs = home.resolve("logs");
        Files.createDirectories(logs);
        Files.writeString(logs.resolve("backend-console.log"),
                "startup line\n2026-12-22 10:00:00 INFO request req-abc-123 start\n"
                        + "2026-12-22 10:00:01 ERROR req-abc-123 代理不可用 password=SECRET-PW Bearer abcdefghijklmnop\n"
                        + "2026-12-22 10:00:02 INFO unrelated tail\n", StandardCharsets.UTF_8);
        Path taskLogs = home.resolve("task-logs");
        Files.createDirectories(taskLogs);
        Files.writeString(taskLogs.resolve("123.log"),
                "task 123 running\nERROR: token=SECRET-TOKEN 登录失效\n", StandardCharsets.UTF_8);

        IncidentLogCollector collector = new IncidentLogCollector(home);
        ObjectNode out = collector.collect("req-abc-123", "任务 123 执行失败", null, "/task");
        String backend = out.path("backendLog").asText("");
        assertTrue(backend.contains("req-abc-123"), backend);
        assertTrue(backend.contains("代理不可用"), backend);
        assertFalse(backend.contains("SECRET-PW"), backend);
        assertFalse(backend.contains("abcdefghijklmnop"), backend);
        assertTrue(backend.contains("***"));
        assertTrue(out.path("taskLogs").isArray());
        assertEquals(1, out.path("taskLogs").size());
        String taskText = out.path("taskLogs").get(0).path("text").asText("");
        assertTrue(taskText.contains("登录失效"));
        assertFalse(taskText.contains("SECRET-TOKEN"), taskText);
        assertTrue(out.toString().length() <= 6400, "自动附带的日志应控制在约 6KB 内");
    }

    @Test
    void submitAttachesBackendTaskAndFrontendLogsAndConcisePrompt(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            Path logs = home.resolve("logs");
            Files.createDirectories(logs);
            Files.writeString(logs.resolve("backend-console.log"),
                    "ERROR req-submit-1 代理不可用 password=SECRET-LOG\n", StandardCharsets.UTF_8);
            Files.createDirectories(home.resolve("task-logs"));
            Files.writeString(home.resolve("task-logs").resolve("88.log"), "任务 88 失败 token=SECRET-TASK\n", StandardCharsets.UTF_8);

            JdbcTemplate jdbc = incidentDb(home);
            AiIncidentService service = new AiIncidentService(jdbc, agent(home, llm, platform), new ErrorContextRegistry(),
                    new IncidentLogCollector(home));
            llm.say("代理出口不通，先测试再换代理。\n```json\n{\"status\":\"UNRESOLVED\",\"reasonCategory\":\"EXTERNAL_SERVICE\",\"reasonDetail\":\"代理出口 IP 不通\",\"rootCause\":\"代理 204.1.93.3 出口不可达\",\"classification\":\"NEED_USER_ACTION\",\"friendlySummary\":\"当前代理连不上外网，换一个可用代理即可。\",\"friendlyReport\":\"- 代理测试未通过\\n- 换可用代理后重试\",\"recommendations\":[{\"type\":\"USER_MANUAL\",\"confidence\":\"HIGH\",\"title\":\"换可用代理\",\"reason\":\"当前代理出口不通\",\"action\":\"到代理池测试并换一个通过的代理\",\"expected\":\"能正常启用\",\"fallback\":\"联系供应商换 IP\"}],\"nextSteps\":[{\"type\":\"USER_MANUAL\",\"title\":\"测试代理\",\"detail\":\"打开代理池点击测试\"}]}\n```");
            String body = "{\"message\":\"任务 88 执行失败：代理不可用\",\"pagePath\":\"/task\",\"requestId\":\"req-submit-1\",\"params\":{\"taskId\":\"88\",\"password\":\"SECRET-PWD\"},"
                    + "\"clientLogs\":[\"TypeError: request failed token=SECRET-CLIENT\",\"console error hidden password=SECRET-CLIENT2\"]}";
            Map<String, Object> res = service.submit(AUTH, AiBotTestSupport.J.readTree(body));
            assertEquals("UNRESOLVED", res.get("status"));
            JsonNode ctx = (JsonNode) res.get("errorContext");
            String ctxText = ctx.toString();
            assertTrue(ctxText.contains("frontendLogs"), ctxText);
            assertTrue(ctxText.contains("logs"), ctxText);
            assertTrue(ctxText.contains("backendLog"), ctxText);
            assertTrue(ctxText.contains("taskLogs"), ctxText);
            assertFalse(ctxText.contains("SECRET-LOG"), "后端日志要脱敏：" + ctxText);
            assertFalse(ctxText.contains("SECRET-TASK"), "任务日志要脱敏：" + ctxText);
            assertFalse(ctxText.contains("SECRET-CLIENT"), "前端日志要脱敏：" + ctxText);
            assertFalse(ctxText.contains("SECRET-PWD"), "参数密码要脱敏：" + ctxText);

            String prompt = llm.requests.get(0);
            assertTrue(prompt.contains("search_skills"), "处理提示词要引导使用技能");
            assertTrue(prompt.contains("logs"), "提示词应说明已附带日志");
            assertTrue(prompt.contains("1500 字"), prompt);
            assertTrue(prompt.contains("不超过 60 字"), prompt);
            assertTrue(prompt.contains("最多 3 条"), prompt);
            assertTrue(prompt.contains("backendLog"), "自动附带的日志应进入模型上下文");
            assertTrue(prompt.contains("最上游错误日志"), "提示词必须要求追溯最上游错误日志");
            assertTrue(prompt.contains("errorTrace.rootError"), prompt);
        }
    }

    @Test
    void parseReportEnforcesConciseLengths() {
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 30; i++) longText.append("很长的结论文本");
        StringBuilder longRecs = new StringBuilder("\"recommendations\":[");
        for (int i = 0; i < 5; i++) {
            if (i > 0) longRecs.append(',');
            longRecs.append("{\"type\":\"USER_MANUAL\",\"title\":\"").append(longText).append("\",\"reason\":\"")
                    .append(longText).append("\",\"action\":\"").append(longText).append("\"}");
        }
        longRecs.append("],\"nextSteps\":[");
        for (int i = 0; i < 5; i++) {
            if (i > 0) longRecs.append(',');
            longRecs.append("{\"type\":\"USER_MANUAL\",\"title\":\"步骤").append(i).append("\",\"detail\":\"").append(longText).append("\"}");
        }
        longRecs.append("]");
        String reply = "# 标题\n\n" + longText + "\n```json\n{\"status\":\"UNRESOLVED\",\"reasonCategory\":\"EXTERNAL_SERVICE\","
                + "\"reasonDetail\":\"原因\",\"rootCause\":\"根因\",\"friendlySummary\":\"" + longText + "\","
                + "\"friendlyReport\":\"" + longText + "\"," + longRecs + "}\n```";
        AiIncidentService.AiReport r = AiIncidentService.parseReport(reply, "UNRESOLVED", "OTHER", "", "");
        assertTrue(r.friendlySummary().length() <= 120);
        assertTrue(r.friendlyReport().length() <= 900);
        assertEquals(3, r.recommendations().size(), "最多 3 条建议");
        assertTrue(r.recommendations().get(0).get("title").length() <= 40);
        assertTrue(r.recommendations().get(0).get("reason").length() <= 100);
        assertTrue(r.recommendations().get(0).get("action").length() <= 160);
        assertEquals(3, r.nextSteps().size(), "最多 3 条下一步");
        assertTrue(r.markdown().length() <= 3000);
    }

    @Test
    void collectorTracesToEarliestUpstreamErrorAndDeepestCause(@TempDir Path home) throws Exception {
        Path logs = home.resolve("logs");
        Files.createDirectories(logs);
        String log = String.join("\n",
                "2026-12-22 09:59:59.000 |  INFO 1 | http-nio-13200-exec-1 c.Controller | 请求 /social/mobile-network/enable",
                "2026-12-22 10:00:00.000 |  INFO 1 | http-nio-13200-exec-1 c.ProxyService | 开始测试代理出口 204.1.93.3",
                "2026-12-22 10:00:01.000 | ERROR 1 | http-nio-13200-exec-1 c.ProxyService | 代理出口 204.1.93.3 连接超时：socks connect timed out",
                "2026-12-22 10:00:01.200 | ERROR 1 | http-nio-13200-exec-1 c.GlobalExceptionHandler | 请求地址'/social/mobile-network/enable',发生未知异常.",
                "\tat cn.callfans.framework.web.exception.GlobalExceptionHandler.handleRuntimeException(GlobalExceptionHandler.java:120)",
                "Caused by: java.lang.RuntimeException: 启用代理失败",
                "\tat cn.callfans.social.service.ProxyService.enable(ProxyService.java:88)",
                "Caused by: java.net.SocketTimeoutException: connect timed out",
                "\tat okhttp3.internal.connection.RealConnection.connectSocket(RealConnection.kt:297)",
                "2026-12-22 10:00:01.500 |  INFO 1 | scheduler-9 c.OtherJob | unrelated other thread line",
                "2026-12-22 10:00:02.000 | ERROR 1 | lite-job-1 c.MyMetaObjectHandler | Cannot invoke \"LoginUser.getUserId()\" because loginUser is null",
                "");
        Files.writeString(logs.resolve("backend-console.log"), log, StandardCharsets.UTF_8);
        long errorTime = LocalDateTime.of(2026, 12, 22, 10, 0, 1, 200_000_000)
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();

        IncidentLogCollector collector = new IncidentLogCollector(home);
        ObjectNode out = collector.collect("req-upstream-01", "启用代理失败", null, "/Device/NetWorkConfig",
                "POST", "/social/mobile-network/enable", errorTime);
        JsonNode trace = out.path("errorTrace");
        String root = trace.path("rootError").asText("");
        assertTrue(root.contains("代理出口 204.1.93.3 连接超时"), "rootError 应指向最上游错误日志而不是包装异常：" + root);
        assertFalse(root.contains("未知异常"), root);
        String deepest = trace.path("deepestCause").asText("");
        assertTrue(deepest.contains("SocketTimeoutException: connect timed out"), "必须给出异常栈最深层 Caused by：" + deepest);
        assertTrue(trace.path("chain").isArray() && trace.path("chain").size() >= 4, trace.toString());
        int upstreamIdx = -1, wrapperIdx = -1, runtimeCauseIdx = -1, deepestIdx = -1;
        for (int i = 0; i < trace.path("chain").size(); i++) {
            String l = trace.path("chain").get(i).asText("");
            if (l.contains("代理出口 204.1.93.3 连接超时")) upstreamIdx = i;
            if (l.contains("发生未知异常")) wrapperIdx = i;
            if (l.contains("RuntimeException: 启用代理失败")) runtimeCauseIdx = i;
            if (l.contains("SocketTimeoutException: connect timed out")) deepestIdx = i;
        }
        assertTrue(upstreamIdx >= 0 && wrapperIdx > upstreamIdx, "chain 应按时间从早到晚排列：" + trace.path("chain"));
        assertTrue(runtimeCauseIdx > wrapperIdx && deepestIdx > runtimeCauseIdx, "Caused by 应从外到内排列：" + trace.path("chain"));
        String backend = out.path("backendLog").asText("");
        assertTrue(backend.contains("代理出口 204.1.93.3 连接超时"));
        assertFalse(backend.contains("unrelated other thread line"), "不应混入其他无关线程日志：" + backend);
        assertFalse(backend.contains("MyMetaObjectHandler"), "不应被无关定时任务报错干扰：" + backend);

        // 只有包装异常 + 堆栈时，rootError 应退到最深层 Caused by，而不是停在「发生未知异常」
        String wrappedOnly = String.join("\n",
                "2026-12-22 10:00:01.200 | ERROR 1 | http-nio-13200-exec-1 c.GlobalExceptionHandler | 请求地址'/social/mobile-network/enable',发生未知异常.",
                "\tat cn.callfans.framework.web.exception.GlobalExceptionHandler.handleRuntimeException(GlobalExceptionHandler.java:120)",
                "Caused by: java.lang.RuntimeException: 启用代理失败",
                "\tat cn.callfans.social.service.ProxyService.enable(ProxyService.java:88)",
                "Caused by: java.net.SocketTimeoutException: connect timed out",
                "\tat okhttp3.internal.connection.RealConnection.connectSocket(RealConnection.kt:297)",
                "");
        Files.writeString(logs.resolve("backend-console.log"), wrappedOnly, StandardCharsets.UTF_8);
        ObjectNode out2 = collector.collect("req-upstream-02", "启用代理失败", null, "/Device/NetWorkConfig",
                "POST", "/social/mobile-network/enable", errorTime);
        String root2 = out2.path("errorTrace").path("rootError").asText("");
        assertTrue(root2.contains("SocketTimeoutException: connect timed out"), "包装异常应追溯到最深层根因：" + root2);
        assertFalse(root2.contains("发生未知异常"), root2);
    }

    @Test
    void taskLogRootErrorIsEarliestFailureNotFinalSummary(@TempDir Path home) throws Exception {
        Path taskLogs = home.resolve("task-logs");
        Files.createDirectories(taskLogs);
        String task = String.join("\n",
                "12-22 10:00:00 | INFO | runner:10 | 开始执行任务",
                "12-22 10:00:02 | ERROR | step_context:62 | 设备 172.25.1.21 缺少 adb，无法连接设备",
                "12-22 10:00:03 | INFO | task_report:66 | 步骤重试中",
                "12-22 10:00:05 | ERROR | runner:198 | 任务执行失败：步骤执行失败",
                "");
        Files.writeString(taskLogs.resolve("777.log"), task, StandardCharsets.UTF_8);
        IncidentLogCollector collector = new IncidentLogCollector(home);
        ObjectNode out = collector.collect("", "任务 777 失败", null, "/task");
        JsonNode tl = out.path("taskLogs");
        assertEquals(1, tl.size(), out.toString());
        String root = tl.get(0).path("rootError").asText("");
        assertTrue(root.contains("缺少 adb"), "任务日志 rootError 应取最早的上游错误：" + root);
        assertFalse(root.contains("任务执行失败：步骤执行失败"), root);
        String text = tl.get(0).path("text").asText("");
        assertTrue(text.contains("缺少 adb"), text);
        assertTrue(text.contains("任务执行失败"), "text 仍保留后续日志便于对照：" + text);
    }

    @Test
    void longIncidentPromptIsNotRejectedByInputLimit(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            AiAgentService agent = agent(home, llm, platform);
            llm.say("已分析长上下文日志。");
            StringBuilder longPrompt = new StringBuilder("请分析以下异常上下文：\n");
            longPrompt.append("日志内容 ").append("x".repeat(12_000));
            Turn t = agent.send(AUTH, null, longPrompt.toString());
            assertEquals("已分析长上下文日志。", t.reply());
            assertEquals(1, llm.callCount());
        }
    }
}
