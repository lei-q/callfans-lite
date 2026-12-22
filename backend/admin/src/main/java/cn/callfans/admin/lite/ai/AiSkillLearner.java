package cn.callfans.admin.lite.ai;

import cn.callfans.admin.lite.ai.AiSkillStore.Skill;
import cn.callfans.admin.lite.ai.AiSkillStore.WriteAction;
import cn.callfans.admin.lite.ai.PlatformMap.ModuleEntry;
import cn.callfans.admin.lite.ai.PlatformMap.OpBrief;
import cn.callfans.commons.exception.BusinessException;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;

/**
 * 平台新功能自动学习：启动时/每周/手动触发时比较当前平台能力底图与上次快照的哈希，
 * 发现新增模块或新增操作后，为对应模块生成/更新「自动学习技能」（确定性骨架 + 已配置 CallFans AI 时的模型补充说明）。
 * 不覆盖内置技能和用户手改过的技能；消失的功能标记为停用而非删除。
 */
@Component
public class AiSkillLearner {
    private static final Logger log = LoggerFactory.getLogger(AiSkillLearner.class);
    private static final int MAX_LLM_ENRICH_PER_RUN = 4;

    public record Result(boolean changed, boolean upToDate, int created, int updated, int unchanged, int skipped,
                         int deprecated, int enriched, String hash, String previousHash,
                         int operationCount, int menuCount, String learnedAt) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("changed", changed);
            m.put("upToDate", upToDate);
            m.put("created", created);
            m.put("updated", updated);
            m.put("unchanged", unchanged);
            m.put("skipped", skipped);
            m.put("deprecated", deprecated);
            m.put("enriched", enriched);
            m.put("hash", hash);
            m.put("previousHash", previousHash);
            m.put("operationCount", operationCount);
            m.put("menuCount", menuCount);
            m.put("learnedAt", learnedAt);
            return m;
        }
    }

    private final PlatformOperationCatalog catalog;
    private final PlatformMapService maps;
    private final AiSkillStore skills;
    private final BiFunction<String, String, String> llm;
    private final AtomicBoolean busy = new AtomicBoolean();
    private volatile Map<String, Object> lastResult;

    @Autowired
    public AiSkillLearner(PlatformOperationCatalog catalog, PlatformMapService maps, Environment env, AiAgentService agent) {
        this(catalog, maps, new AiSkillStore(home(env)),
                (sys, user) -> agent == null ? null : agent.completeText(sys, user, 900));
    }

    public AiSkillLearner(PlatformOperationCatalog catalog, PlatformMapService maps, AiSkillStore skills,
                          BiFunction<String, String, String> llm) {
        this.catalog = catalog;
        this.maps = maps;
        this.skills = skills;
        this.llm = llm;
    }

    private static Path home(Environment env) {
        return Paths.get(env.getProperty("callfans.home", System.getProperty("user.home") + "/.callfans"));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(1500);
                checkQuietly(false);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                log.debug("AI 技能启动学习跳过：{}", e.getClass().getSimpleName());
            }
        }, "ai-skill-learner-startup");
        t.setDaemon(true);
        t.start();
    }

    /** 每周一凌晨 04:15 检查一次平台功能变化。 */
    @Scheduled(cron = "0 15 4 * * MON")
    public void weeklyCheck() {
        try {
            checkQuietly(false);
        } catch (Exception e) {
            log.warn("AI 技能每周学习失败：{}", e.getClass().getSimpleName());
        }
    }

    public Map<String, Object> lastResult() { return lastResult; }

    public void checkQuietly(boolean force) {
        if (!busy.compareAndSet(false, true)) return;
        try {
            doCheck(force);
        } catch (Exception e) {
            log.warn("AI 技能自动学习失败：{}", e.getClass().getSimpleName());
        } finally {
            busy.set(false);
        }
    }

    public Result check(boolean force) {
        if (!busy.compareAndSet(false, true)) throw new BusinessException("平台功能学习正在进行中，请稍后再试");
        try {
            return doCheck(force);
        } finally {
            busy.set(false);
        }
    }

    private Result doCheck(boolean force) {
        PlatformMap current = maps.build();
        JsonNode previous = maps.readStored();
        String prevHash = previous == null ? "" : previous.path("hash").asText("");
        boolean firstRun = previous == null || prevHash.isBlank();
        boolean changed = firstRun || force || !current.hash().equals(prevHash);
        String now = AiSkillStore.nowText();
        if (!changed) {
            Result r = new Result(false, true, 0, 0, 0, 0, 0, 0,
                    current.hash(), prevHash, current.operationCount(), current.menus().size(), now);
            lastResult = r.toMap();
            return r;
        }

        Map<String, Set<String>> prevOps = previousModuleOps(previous);
        Map<String, Skill> autoByModule = new HashMap<>();
        for (Skill s : skills.all()) {
            if ("auto".equals(s.source) && !"deprecated".equalsIgnoreCase(s.status))
                autoByModule.put(s.module.toLowerCase(Locale.ROOT), s);
        }

        int created = 0, updated = 0, unchanged = 0, skipped = 0, deprecated = 0, enriched = 0;
        int enrichBudget = llm == null ? 0 : MAX_LLM_ENRICH_PER_RUN;
        Set<String> currentNames = new HashSet<>();

        for (ModuleEntry module : current.modules()) {
            currentNames.add(module.name());
            Set<String> oldIds = prevOps.get(module.name());
            boolean known = oldIds != null;
            List<OpBrief> newOps = new ArrayList<>();
            for (OpBrief op : module.operations()) {
                if (!known || !oldIds.contains(op.id())) newOps.add(op);
            }
            boolean need = force || !known || !newOps.isEmpty()
                    || !autoByModule.containsKey(module.name().toLowerCase(Locale.ROOT));
            if (!need) continue;

            String name = autoName(module.name());
            String content = renderSkill(module, newOps, now);
            if (enrichBudget > 0) {
                String note = enrich(module, newOps);
                if (note != null && !note.isBlank()) {
                    content = content + "\n\n## 自动学习说明\n" + note.strip() + "\n";
                    enriched++;
                }
                enrichBudget--;
            }
            WriteAction action = skills.writeAuto(name, content);
            switch (action) {
                case CREATED -> created++;
                case UPDATED -> updated++;
                case UNCHANGED -> unchanged++;
                case SKIPPED -> skipped++;
            }
        }

        // 上次存在但这次消失的模块：保留技能文件但标记停用
        for (String oldName : prevOps.keySet()) {
            if (currentNames.contains(oldName)) continue;
            Skill auto = autoByModule.get(oldName.toLowerCase(Locale.ROOT));
            if (auto == null) continue;
            WriteAction act = skills.markDeprecated(auto.name);
            if (act == WriteAction.UPDATED) deprecated++;
            else if (act == WriteAction.SKIPPED) skipped++;
        }

        maps.save(current);
        Result r = new Result(true, false, created, updated, unchanged, skipped, deprecated, enriched,
                current.hash(), prevHash, current.operationCount(), current.menus().size(), now);
        lastResult = r.toMap();
        if (created + updated + deprecated + enriched > 0) {
            log.info("AI 技能自动学习完成：新增 {}、更新 {}、停用 {}、模型补充 {}（平台操作 {} 个）",
                    created, updated, deprecated, enriched, current.operationCount());
        }
        return r;
    }

    private static Map<String, Set<String>> previousModuleOps(JsonNode previous) {
        Map<String, Set<String>> out = new LinkedHashMap<>();
        if (previous == null) return out;
        JsonNode mods = previous.path("modules");
        if (!mods.isArray()) return out;
        for (JsonNode m : mods) {
            String name = m.path("name").asText("");
            if (name.isBlank()) continue;
            Set<String> ids = new LinkedHashSet<>();
            if (m.path("operations").isArray()) {
                for (JsonNode op : m.path("operations")) {
                    String id = op.isTextual() ? op.asText("") : op.path("id").asText("");
                    if (!id.isBlank()) ids.add(id);
                }
            }
            out.put(name, ids);
        }
        return out;
    }

    static String autoName(String module) {
        String slug = (module == null ? "" : module).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
        if (slug.isBlank()) slug = "module";
        if (slug.length() > 40) slug = slug.substring(0, 40).replaceAll("-+$", "");
        try {
            String hex = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest((module == null ? "" : module).getBytes(StandardCharsets.UTF_8))).substring(0, 6);
            return "auto-" + slug + "-" + hex;
        } catch (Exception e) {
            return "auto-" + slug + "-" + Integer.toHexString(String.valueOf(module).hashCode());
        }
    }

    private static String renderSkill(ModuleEntry module, List<OpBrief> newOps, String now) {
        String mod = module.name();
        String name = autoName(mod);
        List<String> menuText = new ArrayList<>();
        for (PlatformMap.MenuEntry m : module.menus()) {
            menuText.add(m.breadcrumb() + (m.route().isBlank() ? "" : "（" + m.route() + "）"));
        }
        List<String> keywords = new ArrayList<>();
        keywords.add(mod);
        for (OpBrief op : newOps.isEmpty() ? module.operations() : newOps) {
            if (keywords.size() >= 6) break;
            String t = sanitizeListValue(op.title());
            if (!t.isBlank() && !keywords.contains(t)) keywords.add(t);
        }
        List<String> opIds = new ArrayList<>();
        for (OpBrief op : module.operations()) {
            if (opIds.size() >= 20) break;
            opIds.add(op.id());
        }
        List<String> menuRefs = new ArrayList<>();
        for (PlatformMap.MenuEntry m : module.menus()) {
            if (menuRefs.size() >= 4) break;
            menuRefs.add(sanitizeListValue(m.breadcrumb()));
        }

        StringBuilder sb = new StringBuilder();
        sb.append("---\n");
        sb.append("name: ").append(name).append('\n');
        sb.append("title: ").append(mod).append("（自动学习）\n");
        sb.append("module: ").append(sanitizeMeta(mod)).append('\n');
        sb.append("description: ").append(sanitizeMeta(mod)).append(" 相关平台功能（自动学习，共 ")
                .append(module.operationCount()).append(" 个操作），遇到相关异常时按此技能核实处理\n");
        sb.append("keywords: [").append(String.join(", ", keywords)).append("]\n");
        sb.append("operations: [").append(String.join(", ", opIds)).append("]\n");
        if (!menuRefs.isEmpty()) sb.append("menus: [").append(String.join(", ", menuRefs)).append("]\n");
        sb.append("source: auto\n");
        sb.append("status: active\n");
        sb.append("learnedAt: ").append(now).append('\n');
        sb.append("---\n\n");
        sb.append("# ").append(mod).append("\n\n");
        sb.append("本技能由系统在平台功能变化时自动学习生成（").append(now).append("），共收录 ")
                .append(module.operationCount()).append(" 个平台操作。\n\n");
        sb.append("## 功能入口\n");
        if (menuText.isEmpty()) sb.append("- 菜单：暂未匹配到直接菜单入口，可用 search_platform_map 按功能关键词查找\n");
        else for (String m : menuText) sb.append("- ").append(sanitizeLine(m, 160)).append('\n');
        sb.append("- 平台操作：在操作目录中搜索模块「").append(mod).append("」或用 search_operations 查具体功能\n\n");
        sb.append("## 本次新发现的功能\n");
        if (newOps.isEmpty()) {
            sb.append("- 本次重新同步该模块已有操作（未发现新增操作）\n");
        } else {
            int i = 0;
            for (OpBrief op : newOps) {
                if (i++ >= 12) { sb.append("- 等共 ").append(newOps.size()).append(" 个新增操作\n"); break; }
                sb.append("- ").append(sanitizeLine(op.title() + "（" + op.method() + " " + op.path() + "，风险 " + op.risk() + "）", 200)).append('\n');
            }
        }
        sb.append("\n## 排查步骤\n");
        sb.append("1. 先查看异常上下文里自动附带的 logs（后端/任务/前端日志）和报错文本，确认错误码、接口和具体原因。\n");
        sb.append("2. 用 search_operations 在「").append(mod).append("」模块查找精确操作，get_operation 查看参数 Schema；先用只读操作核实当前状态。\n");
        sb.append("3. 需要修改时用 run_operation：只读直接查；普通写操作直接执行并在回复中如实汇报；需要确认的操作会弹出确认卡片，等用户确认后再继续，不要声称已执行。\n");
        sb.append("4. 平台明确拒绝或目录里没有对应功能时，不要重复重试同一失败操作；说明原因并给出 1~3 条简洁可执行的建议（含菜单路径/具体操作）。\n");
        sb.append("5. 只有出现内部异常类/堆栈、500/NPE/SQL、接口不存在、字段错配等代码证据时才判疑似代码 bug。\n");
        return sb.toString();
    }

    private String enrich(ModuleEntry module, List<OpBrief> newOps) {
        if (llm == null) return null;
        String sys = "你是 CallFans Lite 平台文档助手。根据给出的模块、菜单入口和平台操作列表，用简洁中文输出 3 条内容："
                + "1) 这个模块主要能做什么；2) 遇到相关异常先用哪些工具核实；3) 无法自动处理时给用户什么替代建议。"
                + "只依据给定信息，不要编造不存在的接口或菜单；总长度不超过 220 字；不要输出代码块或标题。";
        StringBuilder user = new StringBuilder();
        user.append("模块：").append(module.name()).append('\n');
        user.append("菜单入口：").append(module.menus().isEmpty() ? "无" : String.join("；",
                module.menus().stream().map(m -> m.breadcrumb() + " " + m.route()).toList())).append('\n');
        user.append("平台操作（共 ").append(module.operationCount()).append(" 个）：\n");
        int i = 0;
        for (OpBrief op : module.operations()) {
            if (i++ >= 30) { user.append("…\n"); break; }
            user.append("- ").append(op.title()).append(" [").append(op.id()).append("] 风险=").append(op.risk()).append('\n');
        }
        if (!newOps.isEmpty()) {
            user.append("本次新增：");
            user.append(String.join("、", newOps.stream().limit(6).map(OpBrief::title).toList())).append('\n');
        }
        try {
            String out = llm.apply(sys, user.toString());
            if (out == null) return null;
            String s = out.replace("```", "").strip();
            if (s.length() > 600) s = s.substring(0, 600) + "…";
            return s;
        } catch (Exception e) {
            return null;
        }
    }

    private static String sanitizeMeta(String s) {
        if (s == null) return "";
        return s.replaceAll("[\\r\\n:]+", " ").replaceAll("\\s+", " ").trim();
    }

    private static String sanitizeListValue(String s) {
        if (s == null) return "";
        return s.replaceAll("[,\\[\\]\\r\\n]+", " ").replaceAll("\\s+", " ").trim();
    }

    private static String sanitizeLine(String s, int max) {
        if (s == null) return "";
        String t = s.replaceAll("[\\p{Cntrl}\\r\\n]+", " ").replaceAll("\\s+", " ").trim();
        return t.length() > max ? t.substring(0, max) + "…" : t;
    }
}
