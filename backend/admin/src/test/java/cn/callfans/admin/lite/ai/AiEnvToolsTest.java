package cn.callfans.admin.lite.ai;

import cn.callfans.admin.lite.ai.AiAgentService.Turn;
import cn.callfans.admin.lite.ai.AiBotTestSupport.FakeLlm;
import cn.callfans.admin.lite.ai.AiBotTestSupport.FakePlatform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AiEnvToolsTest {
    static final String KEY = "sk-TEST-SECRET-KEY-1234567890";
    static final String AUTH = "Bearer user-token-A";

    private AiAgentService agent(Path home, FakeLlm llm, FakePlatform platform) throws Exception {
        AiModelStore store = AiBotTestSupport.storeWithModel(home, llm.baseUrl(), KEY);
        return new AiAgentService(store, new OpenAiCompatClient(Duration.ofSeconds(5)),
                new AiTools(new DocSearch(List.of())), a -> platform, false, AiAuditSink.NOOP);
    }

    @Test
    void checkRuntimeEnvReportsMissingComponents(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            AiAgentService agent = agent(home, llm, platform);
            llm.call("check_runtime_env", "{}").say("当前缺少 adb、Appium 和 Python 脚本环境。");
            Turn t = agent.send(AUTH, null, "执行任务报没有 adb 和 python");
            assertTrue(platform.calls.contains("GET /lite/env/check"));
            String sent = llm.requests.get(1);
            assertTrue(sent.contains("missingRequired"));
            assertTrue(sent.contains("adb"));
            assertTrue(sent.contains("python"));
            assertTrue(t.pending().isEmpty());
        }
    }

    @Test
    void installRuntimeEnvRequiresConfirmThenInstallsAndConfigures(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            AiAgentService agent = agent(home, llm, platform);
            llm.call("install_runtime_env", "{\"key\":\"adb\"}")
               .say("需要先安装 adb 运行环境，请确认。")
               .say("adb 已安装完成，环境变量已配置，请重启 Lite 后生效。");
            Turn t = agent.send(AUTH, null, "任务执行报缺少 adb，帮我处理");
            assertEquals(1, t.pending().size());
            assertEquals("install_runtime_env", t.pending().get(0).tool());
            Map<String, String> d = t.pending().get(0).details();
            assertTrue(d.get("component").contains("adb"));
            assertTrue(d.get("status").contains("未安装"));
            assertTrue(d.get("envConfig").contains("环境变量"));
            assertFalse(platform.calls.contains("POST /lite/env/install/adb"), "确认前不能开始安装");

            long id = 0;
            Turn done = agent.confirm(AUTH, t.conversationId(), t.pending().get(0).id(), true);
            assertTrue(platform.calls.contains("POST /lite/env/install/adb"));
            assertTrue(platform.envInstalled.contains("adb"));
            assertTrue(done.pending().isEmpty());
            assertTrue(done.reply().contains("重启"));
        }
    }

    @Test
    void installRuntimeEnvSkipsAlreadyInstalledComponent(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            platform.envInstalled.add("python");
            AiAgentService agent = agent(home, llm, platform);
            llm.call("install_runtime_env", "{\"key\":\"python\"}").say("Python 脚本环境已经安装，无需重复安装。");
            Turn t = agent.send(AUTH, null, "帮我安装 python");
            assertTrue(t.pending().isEmpty());
            assertTrue(t.steps().stream().anyMatch(s -> !s.ok() && s.message().contains("已经安装")));
            assertFalse(platform.calls.contains("POST /lite/env/install/python"));
        }
    }

    @Test
    void configureRuntimeEnvRewritesEnvironmentVariables(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            platform.envInstalled.add("adb");
            platform.envInstalled.add("python");
            AiAgentService agent = agent(home, llm, platform);
            llm.call("configure_runtime_env", "{}").say("将重新写入环境变量配置，请确认。").say("环境变量已配置，请重启应用。");
            Turn t = agent.send(AUTH, null, "终端里找不到 adb，重新配置环境变量");
            assertEquals(1, t.pending().size());
            assertEquals("configure_runtime_env", t.pending().get(0).tool());
            assertTrue(t.pending().get(0).details().get("installedComponents").contains("adb"));
            assertEquals(0, platform.envConfigured);
            Turn done = agent.confirm(AUTH, t.conversationId(), t.pending().get(0).id(), true);
            assertEquals(1, platform.envConfigured);
            assertTrue(done.pending().isEmpty());
        }
    }

    @Test
    void nodeJsCanBeInstalledAutomaticallyWithSource(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            AiAgentService agent = agent(home, llm, platform);
            llm.call("install_runtime_env", "{\"key\":\"node\",\"source\":\"mirror\"}")
               .say("需要先安装 Node.js，请确认。")
               .say("Node.js 已安装，请重启应用。");
            Turn t = agent.send(AUTH, null, "设置里 Node.js 没安装，帮我装一下");
            assertEquals(1, t.pending().size());
            assertEquals("install_runtime_env", t.pending().get(0).tool());
            assertTrue(t.pending().get(0).details().get("component").contains("Node.js"));
            assertFalse(platform.calls.stream().anyMatch(c -> c.startsWith("POST /lite/env/install/node")));
            Turn done = agent.confirm(AUTH, t.conversationId(), t.pending().get(0).id(), true);
            assertTrue(platform.calls.contains("POST /lite/env/install/node?source=mirror"), platform.calls.toString());
            assertTrue(platform.envInstalled.contains("node"));
            assertTrue(done.reply().contains("重启"));
        }
    }

    @Test
    void localDiagnosticsAndAdbRestartWork(@TempDir Path home) throws Exception {
        try (FakeLlm llm = new FakeLlm()) {
            FakePlatform platform = new FakePlatform();
            platform.envInstalled.add("adb");
            AiAgentService agent = agent(home, llm, platform);
            llm.call("diagnose_local_system", "{}",
                     "read_app_logs", "{\"lines\":50}",
                     "check_adb_status", "{}",
                     "restart_adb_server", "{}")
               .say("已检查系统并准备重启 adb，请确认。")
               .say("adb 服务已重启。");
            Turn t = agent.send(AUTH, null, "设备 offline，帮我排查");
            assertTrue(platform.calls.contains("GET /lite/diagnostics/system"));
            assertTrue(platform.calls.contains("GET /lite/diagnostics/logs?lines=50"));
            assertTrue(platform.calls.contains("GET /lite/diagnostics/adb"));
            assertEquals(1, t.pending().size());
            assertEquals("restart_adb_server", t.pending().get(0).tool());
            assertTrue(t.pending().get(0).details().get("action").contains("重启 adb"));
            assertEquals(0, platform.adbRestarts, "确认前不能重启 adb");
            Turn done = agent.confirm(AUTH, t.conversationId(), t.pending().get(0).id(), true);
            assertEquals(1, platform.adbRestarts);
            assertTrue(done.pending().isEmpty());
        }
    }

    @Test
    void playbookIsSearchableByDocs() {
        String playbook = DocSearch.loadPlaybook();
        assertNotNull(playbook);
        assertTrue(playbook.contains("运行环境"));
        DocSearch search = new DocSearch(List.of(), null, playbook);
        var hits = search.search("代理不可用 无法访问外网 先在代理池测试", 3);
        assertFalse(hits.isEmpty());
        assertTrue(hits.stream().anyMatch(h -> h.source().contains("故障排查手册")), hits.toString());
        var proxyHits = search.search("缺少 adb Node 运行环境安装", 3);
        assertFalse(proxyHits.isEmpty());
        assertTrue(proxyHits.get(0).text().contains("运行环境") || proxyHits.get(0).text().contains("下载安装"));
    }
}
