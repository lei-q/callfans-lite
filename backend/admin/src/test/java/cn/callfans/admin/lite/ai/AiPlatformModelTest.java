package cn.callfans.admin.lite.ai;

import cn.callfans.admin.lite.LiteCloudTokens;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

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
}
