package cn.callfans.admin.lite.ai;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * AI 机器人的「模型配置」：多个 OpenAI 兼容模型（自定义 base URL + 模型名 + API key），可切换当前模型、测试连接。
 * key 只存本机 0600 文件，接口永远不回显（只返回 keyConfigured）；日志不含 key。仅本机回环 + 已登录。
 */
@RestController
@RequestMapping("/lite/ai/models")
public class LiteAiSettingsController {
    private static final Logger log = LoggerFactory.getLogger(LiteAiSettingsController.class);

    private static final String PLATFORM_MODEL_PREFIX = AiAgentService.PLATFORM_MODEL_PREFIX;
    private final AiModelStore store;
    private final LlmClient llm;
    private final LitePlatformAi platformAi;
    private final ModelCatalog catalog = new ModelCatalog();

    @Autowired
    public LiteAiSettingsController(Environment env, LlmClient llm, LitePlatformAi platformAi) {
        this(new AiModelStore(Paths.get(env.getProperty("callfans.home", System.getProperty("user.home") + "/.callfans"))), llm, platformAi);
    }

    LiteAiSettingsController(AiModelStore store, LlmClient llm) { this(store, llm, null); }

    LiteAiSettingsController(AiModelStore store, LlmClient llm, LitePlatformAi platformAi) {
        this.store = store; this.llm = llm; this.platformAi = platformAi;
    }

    @GetMapping
    public ResponseEntity<?> list(HttpServletRequest req) { return AiGuard.run(req, log, "读取模型配置", this::view); }

    /** 新增或修改（带 id 为修改）。apiKey 留空 = 不修改已保存的 key。 */
    @PutMapping
    public ResponseEntity<?> save(@RequestBody JsonNode body, HttpServletRequest req) {
        return AiGuard.run(req, log, "保存模型配置", () -> {
            AiModelStore.Loaded loaded = store.load();
            AiModelStore.Config c = loaded.state() == AiModelStore.State.OK ? loaded.config() : new AiModelStore.Config();
            String id = text(body, "id");
            AiModelStore.Model m = id.isEmpty() ? null : c.find(id);
            if (!id.isEmpty() && m == null) throw AiGuard.bad("要修改的模型不存在");
            boolean isNew = m == null;
            if (isNew) { m = new AiModelStore.Model(); m.id = UUID.randomUUID().toString().substring(0, 8); }
            m.name = CallFansAi.PROVIDER_NAME;
            m.baseUrl = CallFansAi.checkBaseUrl(text(body, "baseUrl").isEmpty() ? CallFansAi.API_BASE : text(body, "baseUrl"));
            m.provider = checkedProvider(text(body, "provider"), m.provider);
            m.model = checkedModelName(text(body, "model"));
            String key = text(body, "apiKey");
            if (!key.isEmpty() && !key.matches("\\*+")) m.apiKey = checkedKey(key);
            if (body.has("remark")) m.remark = text(body, "remark").isEmpty() ? null : checkedText(text(body, "remark"), 100, "备注");
            if (body.has("website")) m.website = text(body, "website").isEmpty() ? null : checkedWebsite(text(body, "website"));
            if (body.has("sttModel")) m.sttModel = text(body, "sttModel").isEmpty() ? null : checkedModelName(text(body, "sttModel"));
            if (isNew) c.models.add(m);
            if (c.models.size() > 20) throw AiGuard.bad("最多保存 20 个模型");
            boolean platformActive = c.activeId != null && c.activeId.startsWith(PLATFORM_MODEL_PREFIX);
            if (c.activeId == null || (!platformActive && c.find(c.activeId) == null) || body.path("activate").asBoolean(false)) c.activeId = m.id;
            if (body.has("useForVoice")) {
                if (body.path("useForVoice").asBoolean(false)) { if (m.sttModel == null) throw AiGuard.bad("先填写语音识别模型名（如 whisper-1）"); c.voiceId = m.id; }
                else if (m.id.equals(c.voiceId)) c.voiceId = null;
            }
            persist(c);
            log.info("AI 模型配置已保存（共 {} 个，key{}）", c.models.size(), m.hasKey() ? "已配置" : "未配置");
            return view();
        });
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable String id, HttpServletRequest req) {
        return AiGuard.run(req, log, "删除模型配置", () -> {
            AiModelStore.Config c = writable();
            if (!c.models.removeIf(m -> m.id.equals(id))) throw AiGuard.bad("模型不存在");
            boolean platformActive = c.activeId != null && c.activeId.startsWith(PLATFORM_MODEL_PREFIX);
            if (!platformActive && c.find(c.activeId) == null) c.activeId = c.models.isEmpty() ? null : c.models.get(0).id;
            persist(c);
            return view();
        });
    }

    @PostMapping("/active")
    public ResponseEntity<?> activate(@RequestBody JsonNode body, HttpServletRequest req) {
        return AiGuard.run(req, log, "切换模型", () -> {
            AiModelStore.Config c = writable();
            String id = text(body, "id");
            if (id.startsWith(PLATFORM_MODEL_PREFIX)) {
                String modelId = id.substring(PLATFORM_MODEL_PREFIX.length()).trim();
                if (platformAi == null || !platformAi.available()) throw AiGuard.bad("当前账号没有可用的平台模型（请确认已登录平台账号）");
                List<String> platformModels;
                try { platformModels = platformAi.models(); }
                catch (Exception e) { throw AiGuard.bad("获取平台模型失败，请稍后重试"); }
                if (platformModels == null || !platformModels.contains(modelId)) throw AiGuard.bad("平台模型不可用：" + modelId);
                c.activeId = PLATFORM_MODEL_PREFIX + modelId;
                persist(c);
                log.info("AI 当前模型已切换为平台模型：{}", modelId);
                return view();
            }
            AiModelStore.Model m = c.find(id);
            if (m == null) throw AiGuard.bad("模型不存在");
            if (!CallFansAi.isBaseUrl(m.baseUrl)) throw AiGuard.bad("机器人只支持 CallFans AI 的模型服务，请在列表里删除这条旧配置");
            c.activeId = m.id;
            persist(c);
            return view();
        });
    }

    /** 测试连接：用填写的（或已保存的）地址/模型/key 发一条极短的对话。key 不会出现在返回或日志里。 */
    @PostMapping("/test")
    public ResponseEntity<?> test(@RequestBody JsonNode body, HttpServletRequest req) {
        return AiGuard.run(req, log, "测试模型连接", () -> {
            AiModelStore.Model saved = store.load().config().find(text(body, "id"));
            AiModelStore.Model m = new AiModelStore.Model();
            m.provider = checkedProvider(text(body, "provider"), saved == null ? "openai" : saved.provider);
            m.baseUrl = CallFansAi.checkBaseUrl(text(body, "baseUrl").isEmpty() && saved != null ? saved.baseUrl : text(body, "baseUrl"));
            m.model = checkedModelName(text(body, "model").isEmpty() && saved != null ? saved.model : text(body, "model"));
            String key = text(body, "apiKey");
            m.apiKey = key.isEmpty() || key.matches("\\*+") ? (saved == null ? null : saved.apiKey) : checkedKey(key);
            long t0 = System.currentTimeMillis();
            Map<String, Object> r = new LinkedHashMap<>();
            try {
                LlmClient.Reply reply = llm.chat(m, List.of(LlmClient.Msg.user("ping")), null, 8);
                r.put("ok", true);
                r.put("message", "连接成功（" + (System.currentTimeMillis() - t0) + " ms）");
                r.put("toolCallingHint", "能否使用工具调用取决于模型本身；机器人执行平台功能需要支持 function calling 的模型");
                return r;
            } catch (LlmClient.LlmException e) {
                r.put("ok", false);
                r.put("message", OpenAiCompatClient.redact(e.getMessage(), m.apiKey));
                return r;
            }
        });
    }

    /** CallFans AI 的模型目录（按类型分类，公开接口，不需要 key）。 */
    @PostMapping("/catalog")
    public ResponseEntity<?> catalog(HttpServletRequest req) {
        return AiGuard.run(req, log, "获取模型列表", () -> java.util.Map.of("models", catalog.fetch()));
    }

    // ------------------------------------------------------------------

    private AiModelStore.Config writable() {
        AiModelStore.Loaded l = store.load();
        if (l.state() == AiModelStore.State.INSECURE) throw AiGuard.bad("配置文件权限过宽，请执行 chmod 600 或重新保存");
        return l.config();
    }

    private void persist(AiModelStore.Config c) {
        try { store.save(c); } catch (IOException e) { throw AiGuard.bad("保存失败：" + e.getClass().getSimpleName()); }
    }

    Map<String, Object> view() {
        AiModelStore.Loaded l = store.load();
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("fileState", l.state().name());
        v.put("activeId", l.config().activeId);
        v.put("voiceId", l.config().voiceId);
        List<String> platformModels = new ArrayList<>();
        boolean platformAvailable = false;
        if (platformAi != null) {
            try {
                platformAvailable = platformAi.available();
                if (platformAvailable) {
                    List<String> pm = platformAi.models();
                    if (pm != null) platformModels.addAll(pm);
                }
            } catch (Exception ignored) { }
        }
        String activeKey = l.config().activeId;
        if (activeKey != null && activeKey.startsWith(PLATFORM_MODEL_PREFIX)) {
            String mid = activeKey.substring(PLATFORM_MODEL_PREFIX.length());
            if (!platformModels.contains(mid)) activeKey = null;
        } else if (activeKey == null || l.config().find(activeKey) == null) {
            activeKey = null;
            if (platformAvailable && !platformModels.isEmpty()) {
                String pick = null;
                try { pick = platformAi.pickModel(); } catch (Exception ignored) { }
                if (pick == null || !platformModels.contains(pick)) pick = platformModels.get(0);
                activeKey = PLATFORM_MODEL_PREFIX + pick;
            }
        }
        v.put("activeModelKey", activeKey);
        v.put("platformModels", platformModels);
        v.put("platformAvailable", platformAvailable);
        List<Map<String, Object>> ms = new ArrayList<>();
        for (AiModelStore.Model m : l.config().models) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", m.id); o.put("name", m.name); o.put("provider", m.provider);
            o.put("baseUrl", m.baseUrl); o.put("model", m.model); o.put("sttModel", m.sttModel); o.put("remark", m.remark); o.put("website", m.website);
            o.put("keyConfigured", m.hasKey());   // key 本身永不返回
            ms.add(o);
        }
        v.put("models", ms);
        return v;
    }

    private static String text(JsonNode n, String f) { return n.hasNonNull(f) ? n.get(f).asText("").trim() : ""; }

    static String checkedProvider(String v, String fallback) {
        if (v.isEmpty()) return fallback == null ? "openai" : fallback;
        if (!v.equals("openai") && !v.equals("anthropic")) throw AiGuard.bad("不支持的接口类型");
        return v;
    }


    static String checkedText(String v, int max, String what) {
        if (v.length() > max || v.chars().anyMatch(Character::isISOControl)) throw AiGuard.bad(what + "不能超过 " + max + " 字，且不能含控制字符");
        return v;
    }

    /** 官网链接只用于界面里的「获取 API Key」跳转：必须是 https。 */
    static String checkedWebsite(String v) {
        try {
            URI u = URI.create(v);
            if (!"https".equalsIgnoreCase(u.getScheme()) || u.getHost() == null || u.getUserInfo() != null || v.length() > 300) throw new IllegalArgumentException();
            return v;
        } catch (IllegalArgumentException e) { throw AiGuard.bad("官网链接必须是 https:// 开头的地址"); }
    }

    static String checkedKey(String v) {
        if (v.length() > 400 || v.chars().anyMatch(ch -> ch < 0x21 || ch > 0x7e)) throw AiGuard.bad("API key 含有不允许的字符（只能是可见 ASCII，不含空格）");
        return v;
    }

    static String checkedModelName(String v) {
        if (v.isEmpty() || v.length() > 100 || !v.matches("[A-Za-z0-9._:/@+\\-]+")) throw AiGuard.bad("模型名格式不对（例如 gpt-4o-mini、qwen2.5:7b）");
        return v;
    }

    /** https 或本机回环的 http（如 Ollama http://127.0.0.1:11434/v1）；不带账号/参数。 */
    static String checkedBaseUrl(String v) {
        if (v.isEmpty()) throw AiGuard.bad("请填写接口地址（例如 https://api.openai.com/v1）");
        URI u;
        try { u = URI.create(v); } catch (Exception e) { throw AiGuard.bad("接口地址格式不对"); }
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase();
        boolean local = host.equals("localhost") || host.equals("127.0.0.1") || host.equals("[::1]");
        if (!(scheme.equals("https") || (scheme.equals("http") && local))) throw AiGuard.bad("接口地址必须是 https:// 开头（本机模型可用 http://127.0.0.1）");
        if (host.isEmpty() || u.getUserInfo() != null || u.getQuery() != null || u.getFragment() != null) throw AiGuard.bad("接口地址不要带账号或参数");
        return v.replaceAll("/+$", "");
    }
}
