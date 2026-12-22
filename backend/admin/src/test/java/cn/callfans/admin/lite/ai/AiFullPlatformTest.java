package cn.callfans.admin.lite.ai;

import cn.callfans.admin.lite.ai.AiAgentService.Turn;
import cn.callfans.admin.lite.ai.AiBotTestSupport.*;
import cn.callfans.admin.lite.ai.PlatformOperationCatalog.Operation;
import cn.callfans.admin.lite.ai.PlatformOperationCatalog.Risk;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class AiFullPlatformTest {
    static final String KEY = "sk-TEST-SECRET-KEY-1234567890";
    static final String AUTH = "Bearer user-token-A";

    private AiAgentService agent(Path home, FakeLlm llm, FakePlatform platform) throws Exception {
        AiModelStore store = AiBotTestSupport.storeWithModel(home, llm.baseUrl(), KEY);
        return new AiAgentService(store, new OpenAiCompatClient(java.time.Duration.ofSeconds(5)), new AiTools(new DocSearch(List.of())), a -> platform);
    }

    private AiAgentService agent(Path home, FakeLlm llm, PlatformApi api, PlatformOperationCatalog catalog, AiAuditSink audit) throws Exception {
        AiModelStore store = AiBotTestSupport.storeWithModel(home, llm.baseUrl(), KEY);
        return new AiAgentService(store, new OpenAiCompatClient(java.time.Duration.ofSeconds(5)),
                new AiTools(new DocSearch(List.of()), null, catalog), a -> api, false, audit);
    }

    // ---------- 代理专用工具 ----------

    @Test
    void listProxiesDoesNotExposeCredentials(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            AiAgentService agent = agent(home, llm, platform);
            llm.call("list_proxies", "{\"proxy\":\"204.1.93.3\"}").say("找到代理 204.1.93.3，状态空闲。");
            Turn t = agent.send(AUTH, null, "有哪些代理 204.1.93.3");
            assertTrue(t.reply().contains("204.1.93.3"));
            assertTrue(platform.calls.contains("POST /platform/asset/proxy/page"));
            String all = String.join("\n", llm.requests);
            assertTrue(all.contains("204.1.93.3"));
            assertFalse(all.contains("PROXYSECRET"), "不能把代理密码给模型");
            assertFalse(all.contains("proxyuser"), "不能把代理账号给模型");
            assertTrue(t.pending().isEmpty());
        }
    }

    @Test
    void quickProxyBindsAndEnablesAfterConfirm(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            AiAgentService agent = agent(home, llm, platform);
            llm.call("quick_proxy", "{\"device_ip\":\"172.25.1.21\",\"proxy\":\"204.1.93.3\"}")
               .say("将把代理 204.1.93.3 绑定到 172.25.1.21 并正式启用，请确认。")
               .say("已完成：172.25.1.21 已绑定并启用代理 204.1.93.3。");

            Turn t = agent.send(AUTH, null, "设备 21 绑定 204.1.93.3 这个代理并启用");
            assertEquals(1, t.pending().size());
            assertEquals("quick_proxy", t.pending().get(0).tool());
            assertTrue(t.pending().get(0).details().get("device").contains("172.25.1.21"));
            assertTrue(t.pending().get(0).details().get("proxy").contains("204.1.93.3"));
            assertTrue(t.pending().get(0).details().get("action").contains("正式启用"));
            assertEquals("无", t.pending().get(0).details().get("boundDevices"));
            assertFalse(platform.calls.contains("POST /platform/asset/enable"), "确认前不能启用代理");
            assertFalse(String.join("\n", llm.requests).contains("PROXYSECRET"));

            Turn done = agent.confirm(AUTH, t.conversationId(), t.pending().get(0).id(), true);
            assertTrue(platform.calls.contains("POST /platform/asset/enable"));
            JsonNode body = platform.bodies.get(platform.calls.indexOf("POST /platform/asset/enable"));
            JsonNode de = body.path("deviceEnables").get(0);
            assertEquals("101", de.path("deviceId").asText());
            assertEquals("172.25.1.21", de.path("deviceIp").asText());
            assertEquals("501", de.path("proxyId").asText());
            assertEquals(0, de.path("accountIds").size());
            assertTrue(t.pending().get(0).details().get("device").contains("172.25.1.21"));
            assertTrue(done.reply().contains("已完成"));
            assertTrue(done.pending().isEmpty());
        }
    }

    @Test
    void quickProxyBindOnlyExecutesDirectly(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            AiAgentService agent = agent(home, llm, platform);
            llm.call("quick_proxy", "{\"device_ip\":\"172.25.1.21\",\"proxy\":\"204.1.93.3\",\"enable\":false}")
               .say("已绑定代理 204.1.93.3，未启用。");

            Turn t = agent.send(AUTH, null, "只绑定代理不启用");
            assertTrue(t.pending().isEmpty(), "仅绑定（可逆单条操作）直接执行，不弹确认");
            assertTrue(platform.calls.contains("PUT /social/mobile-network/bind"));
            JsonNode body = platform.bodies.get(platform.calls.indexOf("PUT /social/mobile-network/bind"));
            assertEquals("501", body.path("id").asText());
            assertEquals("101", body.path("phones").get(0).path("phoneId").asText());
            assertEquals("172.25.1.21", body.path("phones").get(0).path("phoneIp").asText());
            assertTrue(t.reply().contains("已绑定"));
        }
    }

    @Test
    void quickProxyRejectsUnknownOrAmbiguousProxy(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            AiAgentService agent = agent(home, llm, platform);
            llm.call("quick_proxy", "{\"device_ip\":\"172.25.1.21\",\"proxy\":\"9.9.9.9\"}").say("找不到该代理。");
            Turn t = agent.send(AUTH, null, "绑定 9.9.9.9");
            assertTrue(t.pending().isEmpty());
            assertFalse(platform.calls.contains("POST /platform/asset/enable"));
            assertTrue(t.steps().stream().anyMatch(s -> !s.ok() && s.message().contains("找不到代理")));
        }
    }

    // ---------- 操作目录自动扫描 ----------

    @RestController
    static class DemoController {
        @GetMapping("/social/demo/{id}")
        public Map<String, Object> get(@PathVariable("id") String id, @RequestParam(value = "keyword", required = false) String keyword) {
            return Map.of();
        }

        @PostMapping("/social/demo/page")
        public Map<String, Object> page(@RequestBody DemoQuery q) { return Map.of(); }

        @PostMapping("/social/demo/delete")
        public Map<String, Object> delete(@RequestBody DemoQuery q) { return Map.of(); }

        @PostMapping("/social/demo/upload")
        public Map<String, Object> upload(@RequestParam("file") MultipartFile file) { return Map.of(); }

        @GetMapping("/social/demo/{id}/detail")
        public Map<String, Object> detail(@PathVariable("id") String id) { return Map.of(); }
    }

    static class DemoQuery {
        public String name;
        public Integer limit;
    }

    private static Map<RequestMappingInfo, HandlerMethod> demoMappings() throws Exception {
        Map<RequestMappingInfo, HandlerMethod> map = new LinkedHashMap<>();
        DemoController c = new DemoController();
        Method get = DemoController.class.getMethod("get", String.class, String.class);
        map.put(RequestMappingInfo.paths("/social/demo/{id}").methods(RequestMethod.GET).build(), new HandlerMethod(c, get));
        Method page = DemoController.class.getMethod("page", DemoQuery.class);
        map.put(RequestMappingInfo.paths("/social/demo/page").methods(RequestMethod.POST).build(), new HandlerMethod(c, page));
        Method delete = DemoController.class.getMethod("delete", DemoQuery.class);
        map.put(RequestMappingInfo.paths("/social/demo/delete").methods(RequestMethod.POST).build(), new HandlerMethod(c, delete));
        Method upload = DemoController.class.getMethod("upload", MultipartFile.class);
        map.put(RequestMappingInfo.paths("/social/demo/upload").methods(RequestMethod.POST).build(), new HandlerMethod(c, upload));
        Method detail = DemoController.class.getMethod("detail", String.class);
        map.put(RequestMappingInfo.paths("/social/demo/{id}/detail").methods(RequestMethod.GET).build(), new HandlerMethod(c, detail));
        return map;
    }

    @Test
    void catalogDiscoversRoutesAndClassifiesRisk() throws Exception {
        PlatformOperationCatalog catalog = new PlatformOperationCatalog();
        catalog.discoverHandlers(demoMappings());

        Operation get = catalog.get("get_social_demo_id");
        assertNotNull(get);
        assertEquals(Risk.READ, get.risk);
        assertEquals(List.of("id"), get.pathParams);
        assertEquals(List.of("keyword"), get.queryParams);
        assertTrue(get.required.contains("id"));
        assertEquals("string", get.properties.path("id").path("type").asText());
        assertEquals("string", get.properties.path("keyword").path("type").asText());

        Operation page = catalog.get("post_social_demo_page");
        assertNotNull(page);
        assertEquals(Risk.READ, page.risk, "分页查询接口即使 POST 也是只读");
        assertEquals("string", page.properties.path("name").path("type").asText());
        assertEquals("integer", page.properties.path("limit").path("type").asText());

        Operation delete = catalog.get("post_social_demo_delete");
        assertNotNull(delete);
        assertEquals(Risk.CONFIRM, delete.risk, "写操作默认需要确认");

        assertTrue(catalog.all().stream().noneMatch(o -> o.pathTemplate.contains("upload")), "文件上传接口不开放给 AI");
        Operation detail = catalog.get("get_social_demo_id_detail");
        assertNotNull(detail);
        assertEquals(List.of("id"), detail.pathParams);
        assertFalse(catalog.search("demo", null, 10).isEmpty());
    }

    // ---------- 通用操作调用：只读 / 直接写 / 确认写 / 敏感字段脱敏 / 审计 ----------

    private static PlatformOperationCatalog manualCatalog() {
        PlatformOperationCatalog c = new PlatformOperationCatalog();
        Operation read = new Operation();
        read.id = "get_demo"; read.module = "测试"; read.title = "查询示例"; read.description = "查询示例数据";
        read.method = "GET"; read.pathTemplate = "/social/demo/{id}"; read.risk = Risk.READ;
        read.pathParams.add("id"); read.queryParams.add("keyword"); read.required.add("id");
        read.properties.putObject("id").put("type", "string");
        read.properties.putObject("keyword").put("type", "string");
        c.add(read);

        Operation direct = new Operation();
        direct.id = "remark_demo"; direct.module = "测试"; direct.title = "修改示例备注"; direct.description = "普通可逆写操作";
        direct.method = "POST"; direct.pathTemplate = "/social/demo/remark"; direct.risk = Risk.DIRECT;
        direct.freeBody = true;
        c.add(direct);

        Operation confirm = new Operation();
        confirm.id = "remove_demo"; confirm.module = "测试"; confirm.title = "删除示例"; confirm.description = "危险删除操作";
        confirm.method = "DELETE"; confirm.pathTemplate = "/social/demo/remove"; confirm.risk = Risk.CONFIRM;
        confirm.freeBody = true; confirm.required.add("id");
        confirm.properties.putObject("id").put("type", "string");
        c.add(confirm);
        return c;
    }

    static final class RecordingAudit implements AiAuditSink {
        final List<Event> events = new ArrayList<>();
        @Override public synchronized void record(Event event) { events.add(event); }
    }

    @Test
    void catalogToolRunsReadDirectAndConfirmWithRedactionAndAudit(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            RecordingAudit audit = new RecordingAudit();
            AiAgentService agent = agent(home, llm, platform, manualCatalog(), audit);
            llm.call("search_operations", "{\"query\":\"demo\"}",
                     "get_operation", "{\"operation_id\":\"get_demo\"}",
                     "run_operation", "{\"operation_id\":\"get_demo\",\"params\":{\"id\":\"12\",\"keyword\":\"abc\"}}",
                     "run_operation", "{\"operation_id\":\"remark_demo\",\"params\":{\"deviceId\":\"101\",\"remark\":\"hi\"}}",
                     "run_operation", "{\"operation_id\":\"remove_demo\",\"params\":{\"id\":\"12\"}}")
               .say("已查询并修改备注，删除需要你确认。")
               .say("已确认完成删除。");

            Turn t = agent.send(AUTH, null, "查询并修改，然后删除");
            assertNull(t.error());
            assertEquals(2, platform.calls.size(), "只读 + 直接写立即执行，确认写先不执行");
            assertTrue(platform.calls.contains("GET /social/demo/12?keyword=abc"));
            assertTrue(platform.calls.contains("POST /social/demo/remark"));
            assertFalse(platform.calls.contains("DELETE /social/demo/remove"));
            JsonNode directBody = platform.bodies.get(platform.calls.indexOf("POST /social/demo/remark"));
            assertEquals("101", directBody.path("deviceId").asText());
            assertEquals("hi", directBody.path("remark").asText());

            assertEquals(1, t.pending().size(), "删除操作进入待确认");
            assertEquals("run_operation", t.pending().get(0).tool());
            assertEquals("删除示例", t.pending().get(0).details().get("operation"));
            assertEquals("需确认", t.pending().get(0).details().get("risk"));
            assertEquals(1, audit.events.size(), "直接写操作已审计");
            var directAudit = audit.events.get(0);
            assertEquals("remark_demo", directAudit.operationId());
            assertEquals("DIRECT", directAudit.risk());
            assertTrue(directAudit.success());

            String all = String.join("\n", llm.requests);
            assertTrue(all.contains("socks5://u:***@1.2.3.4:1080"), "链接里的密码要脱敏");
            assertFalse(all.contains("SECRETPW"), "密码字段不能给模型");
            assertFalse(all.contains("SECRETKEY"), "嵌套敏感字段不能给模型");
            assertFalse(all.contains("TOPSECRET"), "URL 里的密码不能给模型");
            assertFalse(all.contains("proxyuser"), "账号字段不能给模型");

            Turn done = agent.confirm(AUTH, t.conversationId(), t.pending().get(0).id(), true);
            assertTrue(platform.calls.contains("DELETE /social/demo/remove"));
            JsonNode deleteBody = platform.bodies.get(platform.calls.indexOf("DELETE /social/demo/remove"));
            assertEquals("12", deleteBody.path("id").asText());
            assertEquals(2, audit.events.size());
            assertEquals("remove_demo", audit.events.get(1).operationId());
            assertTrue(audit.events.get(1).approved());
            assertTrue(done.pending().isEmpty());
            assertTrue(done.reply().contains("已确认完成"));
        }
    }

    @Test
    void runOperationRejectsUnknownOperationAndMissingRequired(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            AiAgentService agent = agent(home, llm, platform, manualCatalog(), AiAuditSink.NOOP);
            llm.call("run_operation", "{\"operation_id\":\"no_such_op\",\"params\":{}}",
                     "run_operation", "{\"operation_id\":\"remove_demo\",\"params\":{}}",
                     "get_operation", "{\"operation_id\":\"no_such_op\"}")
               .say("操作不存在或缺参数。");
            Turn t = agent.send(AUTH, null, "随便");
            assertTrue(t.pending().isEmpty());
            assertEquals(0, platform.calls.size());
            assertEquals(3, t.steps().stream().filter(s -> !s.ok()).count());
        }
    }
}
