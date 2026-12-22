package cn.callfans.admin.lite.ai;

import cn.callfans.admin.lite.LiteCloudTokens;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 方案 A：企业账号在平台上有模型时，不需要本地配置——activeModel() 回退到平台模型，
 * 并把登录令牌当作 API Key（网关开 enable_jwt_auth 后即可直接用）。
 */
class AiPlatformModelTest {

    @Test
    void fallsBackToPlatformModelWithoutLocalConfig(@TempDir Path home) {
        AiAgentService svc = new AiAgentService(new AiModelStore(home), mock(LlmClient.class),
                mock(AiTools.class), auth -> mock(PlatformApi.class), true);
        LitePlatformAi platformAi = mock(LitePlatformAi.class);
        when(platformAi.available()).thenReturn(true);
        when(platformAi.pickModel()).thenReturn("deepseek-v4-pro-0813");
        LiteCloudTokens tokens = mock(LiteCloudTokens.class);
        when(tokens.accessToken()).thenReturn("eyJ.jwt.token");
        svc.usePlatform(platformAi, tokens);

        AiModelStore.Model m = svc.activeModel();

        assertEquals("platform", m.id);
        assertEquals("deepseek-v4-pro-0813", m.model);
        assertEquals(CallFansAi.API_BASE, m.baseUrl);
        assertTrue(m.platformAuth, "用登录令牌而不是固定 key");
        assertEquals("eyJ.jwt.token", m.apiKey, "每次请求前现取令牌（会自动续期）");
    }

    @Test
    void localConfigStillWins(@TempDir Path home) throws Exception {
        AiModelStore store = new AiModelStore(home);
        AiModelStore.Config cfg = new AiModelStore.Config();
        AiModelStore.Model local = new AiModelStore.Model();
        local.id = "local1"; local.name = "本地"; local.baseUrl = CallFansAi.API_BASE; local.model = "m1"; local.apiKey = "sk-local";
        cfg.models.add(local); cfg.activeId = "local1";
        store.save(cfg);

        AiAgentService svc = new AiAgentService(store, mock(LlmClient.class), mock(AiTools.class),
                auth -> mock(PlatformApi.class), true);
        LitePlatformAi platformAi = mock(LitePlatformAi.class);
        when(platformAi.available()).thenReturn(true);
        svc.usePlatform(platformAi, mock(LiteCloudTokens.class));

        AiModelStore.Model m = svc.activeModel();
        assertEquals("local1", m.id);
        assertEquals("sk-local", m.apiKey);
        assertFalse(m.platformAuth);
    }

    @Test
    void noConfigAndNoPlatformStillAsksUser(@TempDir Path home) {
        AiAgentService svc = new AiAgentService(new AiModelStore(home), mock(LlmClient.class),
                mock(AiTools.class), auth -> mock(PlatformApi.class), true);
        LitePlatformAi platformAi = mock(LitePlatformAi.class);
        when(platformAi.available()).thenReturn(false);
        svc.usePlatform(platformAi, null);
        assertThrows(RuntimeException.class, svc::activeModel);
    }

    @Test
    void platformModelCanBeSelectedInSettingsAndUsedByAgent(@TempDir Path home) throws Exception {
        AiModelStore store = new AiModelStore(home);
        AiModelStore.Config cfg = new AiModelStore.Config();
        AiModelStore.Model local = new AiModelStore.Model();
        local.id = "local1"; local.name = "本地"; local.baseUrl = CallFansAi.API_BASE; local.model = "m1"; local.apiKey = "sk-local";
        cfg.models.add(local); cfg.activeId = "local1";
        store.save(cfg);
        LitePlatformAi platformAi = mock(LitePlatformAi.class);
        when(platformAi.available()).thenReturn(true);
        when(platformAi.models()).thenReturn(java.util.List.of("deepseek-v4", "qwen-max"));
        when(platformAi.pickModel()).thenReturn("deepseek-v4");
        LiteAiSettingsController ctl = new LiteAiSettingsController(store, mock(LlmClient.class), platformAi);
        org.springframework.mock.web.MockHttpServletRequest req = new org.springframework.mock.web.MockHttpServletRequest();
        req.setRemoteAddr("127.0.0.1");

        var viewed = (Map<String, Object>) ((Map<String, Object>) ctl.list(req).getBody()).get("data");
        assertEquals("local1", viewed.get("activeModelKey"));
        assertEquals(java.util.List.of("deepseek-v4", "qwen-max"), viewed.get("platformModels"));

        var resp = ctl.activate(AiBotTestSupport.J.readTree("{\"id\":\"platform:qwen-max\"}"), req);
        assertEquals(200, resp.getStatusCode().value());
        var data = (Map<String, Object>) ((Map<String, Object>) resp.getBody()).get("data");
        assertEquals("platform:qwen-max", data.get("activeId"));
        assertEquals("platform:qwen-max", data.get("activeModelKey"));
        assertEquals("platform:qwen-max", store.load().config().activeId);

        // 删除本地模型不应把已选的平台模型重置成本地模型
        ctl.delete("local1", req);
        assertEquals("platform:qwen-max", store.load().config().activeId);

        AiAgentService svc = new AiAgentService(store, mock(LlmClient.class), mock(AiTools.class),
                auth -> mock(PlatformApi.class), true);
        LiteCloudTokens tokens = mock(LiteCloudTokens.class);
        when(tokens.accessToken()).thenReturn("eyJ.jwt.token");
        svc.usePlatform(platformAi, tokens);
        AiModelStore.Model m = svc.activeModel();
        assertEquals("platform", m.id);
        assertEquals("qwen-max", m.model, "应使用用户选中的平台模型，而不是默认模型");
        assertTrue(m.platformAuth);
        assertEquals("eyJ.jwt.token", m.apiKey);
    }

    @Test
    void unavailablePlatformModelReturnsClearError(@TempDir Path home) throws Exception {
        AiModelStore store = new AiModelStore(home);
        AiModelStore.Config cfg = new AiModelStore.Config();
        cfg.activeId = "platform:not-exist";
        store.save(cfg);
        LitePlatformAi platformAi = mock(LitePlatformAi.class);
        when(platformAi.available()).thenReturn(true);
        when(platformAi.models()).thenReturn(java.util.List.of("deepseek-v4"));
        AiAgentService svc = new AiAgentService(store, mock(LlmClient.class), mock(AiTools.class),
                auth -> mock(PlatformApi.class), true);
        svc.usePlatform(platformAi, mock(LiteCloudTokens.class));
        RuntimeException ex = assertThrows(RuntimeException.class, svc::activeModel);
        assertTrue(String.valueOf(ex.getMessage()).contains("平台模型不可用"), ex.getMessage());
    }
}
