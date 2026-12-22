package cn.callfans.admin.lite.ai;

import cn.callfans.admin.lite.ai.AiSkillStore.Skill;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.file.Paths;
import java.util.*;

/** AI 技能管理接口（仅本机回环 + 已登录）：查看/启用停用/删除技能，查看平台能力快照，手动触发学习平台新功能。 */
@RestController
@RequestMapping("/lite/ai/skills")
public class AiSkillController {
    private static final Logger log = LoggerFactory.getLogger(AiSkillController.class);

    private final AiSkillStore store;
    private final PlatformMapService maps;
    private final AiSkillLearner learner;

    @Autowired
    public AiSkillController(Environment env, PlatformMapService maps, AiSkillLearner learner) {
        this(new AiSkillStore(Paths.get(env.getProperty("callfans.home", System.getProperty("user.home") + "/.callfans"))), maps, learner);
    }

    AiSkillController(AiSkillStore store, PlatformMapService maps, AiSkillLearner learner) {
        this.store = store;
        this.maps = maps;
        this.learner = learner;
    }

    @GetMapping
    public ResponseEntity<?> list(HttpServletRequest req) {
        return AiGuard.run(req, log, "AI 技能列表", () -> {
            Map<String, Object> out = new LinkedHashMap<>();
            List<Map<String, Object>> list = new ArrayList<>();
            for (Skill s : store.all()) list.add(summary(s));
            out.put("skills", list);
            out.put("snapshot", maps.storedMeta());
            Map<String, Object> last = learner == null ? null : learner.lastResult();
            if (last != null) out.put("lastLearn", last);
            return out;
        });
    }

    @GetMapping("/{name}")
    public ResponseEntity<?> detail(@PathVariable String name, HttpServletRequest req) {
        return AiGuard.run(req, log, "AI 技能详情", () -> detailView(requireSkill(name)));
    }

    @PutMapping("/{name}/enabled")
    public ResponseEntity<?> setEnabled(@PathVariable String name, @RequestBody JsonNode body, HttpServletRequest req) {
        return AiGuard.run(req, log, "AI 技能启停", () -> {
            Skill s = requireSkill(name);
            boolean enabled = body.path("enabled").asBoolean(true);
            if (!store.setEnabled(s.name, enabled)) throw AiGuard.bad("技能不存在");
            return summary(requireSkill(s.name));
        });
    }

    @DeleteMapping("/{name}")
    public ResponseEntity<?> delete(@PathVariable String name, HttpServletRequest req) {
        return AiGuard.run(req, log, "删除 AI 技能", () -> {
            Skill s = requireSkill(name);
            if (s.builtin) throw AiGuard.bad("内置技能不能删除，只能停用");
            if (!store.delete(s.name)) throw AiGuard.bad("删除失败");
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("deleted", true);
            out.put("name", s.name);
            return out;
        });
    }

    /** 立即检查并学习平台新功能（body.force=true 时强制重新生成自动学习技能）。 */
    @PostMapping("/learn")
    public ResponseEntity<?> learn(@RequestBody(required = false) JsonNode body, HttpServletRequest req) {
        return AiGuard.run(req, log, "AI 技能学习", () -> {
            boolean force = body != null && body.path("force").asBoolean(false);
            return learner.check(force).toMap();
        });
    }

    private Skill requireSkill(String name) {
        Skill s = store.find(name);
        if (s == null) throw AiGuard.bad("技能不存在：" + name);
        return s;
    }

    private static Map<String, Object> summary(Skill s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", s.name);
        m.put("title", s.title);
        m.put("description", s.description);
        m.put("module", s.module);
        m.put("source", s.source);
        m.put("status", s.status);
        m.put("enabled", !s.disabled);
        m.put("active", s.active());
        m.put("builtin", s.builtin);
        m.put("deprecated", "deprecated".equalsIgnoreCase(s.status));
        m.put("keywords", s.keywords);
        m.put("operations", s.operations);
        m.put("menus", s.menus);
        m.put("updatedAt", s.updatedAt);
        if (s.file != null) m.put("file", s.file.getFileName().toString());
        return m;
    }

    private static Map<String, Object> detailView(Skill s) {
        Map<String, Object> m = summary(s);
        m.put("body", s.body);
        return m;
    }
}
