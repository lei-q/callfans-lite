package cn.callfans.admin.lite.ai;

import cn.callfans.admin.lite.ai.AiAgentService.Turn;
import cn.callfans.admin.lite.ai.AiBotTestSupport.FakeLlm;
import cn.callfans.admin.lite.ai.AiBotTestSupport.FakePlatform;
import cn.callfans.admin.lite.ai.AiSkillLearner.Result;
import cn.callfans.admin.lite.ai.AiSkillStore.Skill;
import cn.callfans.admin.lite.ai.AiSkillStore.WriteAction;
import cn.callfans.admin.lite.ai.PlatformOperationCatalog.Operation;
import cn.callfans.admin.lite.ai.PlatformOperationCatalog.Risk;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AiSkillTest {
    static final String KEY = "sk-TEST-SECRET-KEY-1234567890";
    static final String AUTH = "Bearer user-token-A";

    private static AiAgentService agent(Path home, FakeLlm llm, FakePlatform platform, AiSkillStore skills) throws Exception {
        AiModelStore store = AiBotTestSupport.storeWithModel(home, llm.baseUrl(), KEY);
        return new AiAgentService(store, new OpenAiCompatClient(Duration.ofSeconds(5)),
                new AiTools(new DocSearch(List.of()), null, new PlatformOperationCatalog(), skills), a -> platform, false, AiAuditSink.NOOP);
    }

    private static void op(PlatformOperationCatalog catalog, String id, String module, String title) {
        Operation op = new Operation();
        op.id = id;
        op.module = module;
        op.title = title;
        op.method = "GET";
        op.pathTemplate = "/social/demo/" + id;
        op.risk = Risk.READ;
        catalog.add(op);
    }

    @Test
    void builtinSkillsLoadSearchAndPromptCatalog() throws Exception {
        AiSkillStore store = new AiSkillStore(null);
        assertEquals(AiSkillStore.BUILTIN_NAMES.size(), store.all().size());
        assertEquals(AiSkillStore.BUILTIN_NAMES.size(), store.activeSkills().size());
        Skill proxy = store.find("proxy-network");
        assertNotNull(proxy);
        assertTrue(proxy.title.contains("代理"));
        assertTrue(proxy.keywords.contains("外网"));
        assertTrue(proxy.operations.contains("list_proxies"));
        assertEquals("builtin", proxy.source);
        assertTrue(proxy.active());

        List<Map<String, Object>> hits = store.search("代理 外网", null, 5);
        assertFalse(hits.isEmpty());
        assertEquals("proxy-network", hits.get(0).get("name"));
        List<Map<String, Object>> adbHits = store.search("adb offline unauthorized", null, 5);
        assertTrue(adbHits.stream().anyMatch(h -> "adb-connection".equals(h.get("name"))), adbHits.toString());
        String docs = AiSkillStore.loadBuiltinDocs();
        assertNotNull(docs);
        assertTrue(docs.contains("## 运行环境"));
        assertTrue(DocSearch.loadPlaybook().contains("代理"));

        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            AiAgentService agent = agent(Files.createTempDirectory("skill-home"), llm, platform, store);
            llm.call("search_skills", "{\"query\":\"代理 外网\"}")
                    .call("get_skill", "{\"name\":\"proxy-network\"}")
                    .say("已按代理技能给出排查建议。");
            Turn t = agent.send(AUTH, null, "代理绑定不上，提示出口 IP 不通");
            assertNotNull(t.reply());
            assertTrue(platform.calls.isEmpty(), "查询技能不需要调用平台接口");
            String firstPrompt = llm.requests.get(0);
            assertTrue(firstPrompt.contains("可用排查技能"), "系统提示词应包含技能目录");
            assertTrue(firstPrompt.contains("proxy-network"));
            String afterTools = llm.requests.get(2);
            assertTrue(afterTools.contains("代理与网络配置") || afterTools.contains("list_proxies"), afterTools);
            assertTrue(afterTools.contains("出口") || afterTools.contains("代理池"), afterTools);
        }
    }

    @Test
    void userSkillAndDisableStatePersistInHome(@TempDir Path home) throws Exception {
        AiSkillStore store = new AiSkillStore(home);
        assertTrue(store.setEnabled("proxy-network", false));
        assertFalse(store.find("proxy-network").active());
        assertTrue(store.activeSkills().stream().noneMatch(s -> "proxy-network".equals(s.name)));
        assertFalse(store.catalogForPrompt().contains("- proxy-network"));
        assertTrue(store.setEnabled("proxy-network", true));
        assertTrue(store.find("proxy-network").active());

        Path userFile = home.resolve("ai-skills").resolve("my-skill.md");
        Files.createDirectories(userFile.getParent());
        Files.writeString(userFile, "---\nname: my-skill\ntitle: 我的排查技能\nmodule: 自定义\ndescription: 用户自定义 skill\nkeywords: [自定义, 演示]\n---\n\n## 步骤\n1. 先检查配置\n", StandardCharsets.UTF_8);
        Skill custom = store.find("my-skill");
        assertNotNull(custom);
        assertEquals("user", custom.source);
        assertTrue(custom.description.contains("用户自定义"));
        assertEquals("my-skill", store.search("自定义 演示", null, 5).get(0).get("name"));
        assertTrue(store.delete("my-skill"));
        assertNull(store.find("my-skill"));
        assertFalse(store.delete("proxy-network"), "内置技能不能删除");
    }

    @Test
    void autoLearnerCreatesUpdatesSkipsAndDeprecates(@TempDir Path home) {
        PlatformOperationCatalog catalog = new PlatformOperationCatalog();
        op(catalog, "get_demo", "演示模块", "查询演示列表");
        PlatformMapService maps = new PlatformMapService(catalog, home);
        AiSkillStore store = new AiSkillStore(home);
        java.util.concurrent.atomic.AtomicInteger llmCalls = new java.util.concurrent.atomic.AtomicInteger();
        AiSkillLearner learner = new AiSkillLearner(catalog, maps, store, (sys, user) -> {
            llmCalls.incrementAndGet();
            return "模型补充：先查询演示列表，无法处理时联系管理员。";
        });

        Result r1 = learner.check(false);
        assertTrue(r1.changed());
        assertFalse(r1.upToDate());
        assertEquals(1, r1.created());
        assertEquals(1, r1.enriched());
        assertTrue(llmCalls.get() >= 1);
        assertNotNull(maps.readStored());
        assertEquals(maps.build().hash(), maps.readStored().path("hash").asText());
        Skill auto = store.all().stream().filter(s -> "auto".equals(s.source)).findFirst().orElseThrow();
        assertEquals("演示模块", auto.module);
        assertTrue(auto.title.contains("自动学习"));
        assertTrue(auto.body.contains("自动学习说明"));
        assertTrue(auto.body.contains("search_operations"));
        assertTrue(auto.operations.contains("get_demo"));

        Result r2 = learner.check(false);
        assertFalse(r2.changed());
        assertTrue(r2.upToDate());

        op(catalog, "post_demo_batch", "演示模块", "批量演示操作");
        Result r3 = learner.check(false);
        assertTrue(r3.changed());
        assertEquals(1, r3.updated());
        Skill updated = store.find(auto.name);
        assertTrue(updated.body.contains("批量演示操作"));
        assertTrue(updated.operations.contains("post_demo_batch"));

        // 用户手动修改过的自动技能不被覆盖
        try {
            Path file = home.resolve("ai-skills").resolve("auto").resolve(auto.name + ".md");
            Files.writeString(file, Files.readString(file) + "\n用户补充：保留我的修改\n", StandardCharsets.UTF_8);
        } catch (Exception e) { fail(e); }
        op(catalog, "post_demo_extra", "演示模块", "新增额外操作");
        Result r4 = learner.check(false);
        assertTrue(r4.changed());
        assertEquals(1, r4.skipped());
        Skill afterEdit = store.find(auto.name);
        assertTrue(afterEdit.body.contains("保留我的修改"));
        assertFalse(afterEdit.body.contains("新增额外操作"));

        // 平台移除整个模块后：标记停用但保留文件
        PlatformOperationCatalog catalog2 = new PlatformOperationCatalog();
        op(catalog2, "get_other", "其他模块", "查询其他");
        PlatformMapService maps2 = new PlatformMapService(catalog2, home);
        AiSkillLearner learner2 = new AiSkillLearner(catalog2, maps2, new AiSkillStore(home), (sys, user) -> null);
        Result r5 = learner2.check(false);
        assertTrue(r5.changed());
        // 用户改过的旧自动技能不会被标记覆盖（不覆盖用户内容），新建其他模块技能成功
        assertEquals(1, r5.created());
    }

    @Test
    void removedUntouchedModuleIsMarkedDeprecatedNotDeleted(@TempDir Path home) {
        PlatformOperationCatalog catalog = new PlatformOperationCatalog();
        op(catalog, "get_old", "旧模块", "旧功能");
        PlatformMapService maps = new PlatformMapService(catalog, home);
        AiSkillStore store = new AiSkillStore(home);
        AiSkillLearner learner = new AiSkillLearner(catalog, maps, store, (sys, user) -> null);
        learner.check(false);
        Skill auto = store.all().stream().filter(s -> "auto".equals(s.source)).findFirst().orElseThrow();

        PlatformOperationCatalog catalog2 = new PlatformOperationCatalog();
        op(catalog2, "get_new", "新模块", "新功能");
        PlatformMapService maps2 = new PlatformMapService(catalog2, home);
        Result r2 = new AiSkillLearner(catalog2, maps2, new AiSkillStore(home), (sys, user) -> null).check(false);
        assertTrue(r2.changed());
        assertEquals(1, r2.deprecated());
        Skill old = store.find(auto.name);
        assertNotNull(old);
        assertEquals("deprecated", old.status);
        assertFalse(old.active());
        assertTrue(store.activeSkills().stream().noneMatch(s -> s.name.equals(auto.name)));
        assertTrue(Files.exists(old.file), "停用的技能文件保留，不删除");
        Result r3 = new AiSkillLearner(catalog2, maps2, new AiSkillStore(home), (sys, user) -> null).check(false);
        assertTrue(r3.upToDate());
    }

    @Test
    void platformMapGroupsOperationsAndFindsMenus() {
        PlatformOperationCatalog catalog = new PlatformOperationCatalog();
        op(catalog, "get_proxy_page", "Platform-代理", "查询代理分页列表");
        op(catalog, "post_task_create", "任务管理", "创建任务");
        PlatformMapService service = new PlatformMapService(catalog, (Path) null);
        PlatformMap map = service.build();
        assertEquals(2, map.operationCount());
        assertEquals(2, map.modules().size());
        assertFalse(map.menus().isEmpty(), "应解析随包菜单目录");
        assertTrue(map.menus().stream().anyMatch(m -> m.route().startsWith("/platform/")));
        assertFalse(map.hash().isBlank());
        assertTrue(map.summary().contains("Platform-代理"));

        Map<String, Object> found = map.search("代理", 6);
        @SuppressWarnings("unchecked") List<Map<String, Object>> menus = (List<Map<String, Object>>) found.get("menus");
        assertTrue(menus.stream().anyMatch(m -> String.valueOf(m.get("name")).contains("代理")), menus.toString());
        @SuppressWarnings("unchecked") List<Map<String, Object>> modules = (List<Map<String, Object>>) found.get("modules");
        assertTrue(modules.stream().anyMatch(m -> "Platform-代理".equals(m.get("name"))), modules.toString());
        @SuppressWarnings("unchecked") List<Map<String, Object>> ops = (List<Map<String, Object>>) found.get("operations");
        assertTrue(ops.stream().anyMatch(o -> "get_proxy_page".equals(o.get("id"))));
        // 内容相同哈希稳定
        assertEquals(map.hash(), service.build().hash());
    }

    @Test
    void writeAutoNeverOverwritesUserCreatedFiles(@TempDir Path home) throws Exception {
        AiSkillStore store = new AiSkillStore(home);
        Path autoDir = home.resolve("ai-skills").resolve("auto");
        Files.createDirectories(autoDir);
        Path target = autoDir.resolve("auto-custom.md");
        Files.writeString(target, "---\nname: auto-custom\ntitle: 用户自己放的文件\n---\n\n手动内容\n", StandardCharsets.UTF_8);
        assertEquals(WriteAction.SKIPPED, store.writeAuto("auto-custom", "---\nname: auto-custom\n---\n自动内容"));
        assertTrue(Files.readString(target).contains("手动内容"));
        assertTrue(store.find("auto-custom").body.contains("手动内容"));
        assertEquals(WriteAction.CREATED, store.writeAuto("auto-fresh", "---\nname: auto-fresh\ntitle: 新技能\ndescription: 说明\n---\n正文"));
        assertEquals(WriteAction.UNCHANGED, store.writeAuto("auto-fresh", "---\nname: auto-fresh\ntitle: 新技能\ndescription: 说明\n---\n正文"));
        assertEquals(WriteAction.UPDATED, store.writeAuto("auto-fresh", "---\nname: auto-fresh\ntitle: 新技能\ndescription: 说明\n---\n正文 v2"));
    }
}
