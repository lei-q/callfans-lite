package cn.callfans.admin.lite.ai;

import cn.callfans.admin.lite.ai.PlatformOperationCatalog.Operation;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/**
 * 平台能力底图：由平台操作目录（自动扫描的接口）、随包菜单树和用户手册章节自动生成。
 * 用于让 AI（以及自动学习任务）知道平台有哪些模块、功能入口（菜单/页面路径）和对应平台操作。
 */
public final class PlatformMap {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String[] MODULE_TOKENS = {
            "设备录入", "高性能", "代理", "网络", "账号", "设备", "关联", "任务", "计划", "应用",
            "分配", "数据", "脚本", "盒子", "云机", "真机", "录制", "配置", "集群", "分组", "合规", "投屏", "共享"
    };

    public record MenuEntry(long id, long parentId, int appId, String name, String path, String route,
                            String breadcrumb, String type) { }

    public record OpBrief(String id, String title, String method, String path, String risk) { }

    public record ModuleEntry(String name, List<OpBrief> operations, List<MenuEntry> menus) {
        public int operationCount() { return operations.size(); }
    }

    private final List<MenuEntry> menus;
    private final List<ModuleEntry> modules;
    private final List<String> manualOutline;
    private final String hash;
    private final String builtAt;

    private PlatformMap(List<MenuEntry> menus, List<ModuleEntry> modules, List<String> manualOutline, String hash, String builtAt) {
        this.menus = menus;
        this.modules = modules;
        this.manualOutline = manualOutline;
        this.hash = hash;
        this.builtAt = builtAt;
    }

    public static PlatformMap build(PlatformOperationCatalog catalog, String menusJson, List<String> manualOutline, String builtAt) {
        List<MenuEntry> menus = parseMenus(menusJson);
        List<String> outline = manualOutline == null ? List.of() : List.copyOf(manualOutline);

        Map<String, List<OpBrief>> byModule = new TreeMap<>();
        if (catalog != null) {
            for (Operation op : catalog.all()) {
                String mod = op.module == null || op.module.isBlank() ? "其他" : op.module;
                byModule.computeIfAbsent(mod, k -> new ArrayList<>())
                        .add(new OpBrief(op.id, op.title, op.method, op.pathTemplate, op.risk == null ? "CONFIRM" : op.risk.name()));
            }
        }
        List<ModuleEntry> modules = new ArrayList<>();
        for (Map.Entry<String, List<OpBrief>> e : byModule.entrySet()) {
            List<OpBrief> ops = e.getValue();
            ops.sort(Comparator.comparing(OpBrief::id));
            modules.add(new ModuleEntry(e.getKey(), List.copyOf(ops), menusForModule(e.getKey(), menus)));
        }

        String hash = computeHash(modules, menus);
        return new PlatformMap(List.copyOf(menus), List.copyOf(modules), outline, hash, builtAt == null ? "" : builtAt);
    }

    public List<MenuEntry> menus() { return menus; }
    public List<ModuleEntry> modules() { return modules; }
    public List<String> manualOutline() { return manualOutline; }
    public String hash() { return hash; }
    public String builtAt() { return builtAt; }
    public int operationCount() { return modules.stream().mapToInt(ModuleEntry::operationCount).sum(); }

    /** 简短概览（用于提示词/接口返回）。 */
    public String summary() {
        StringBuilder sb = new StringBuilder();
        sb.append("平台功能底图：").append(operationCount()).append(" 个平台操作，").append(modules.size())
                .append(" 个模块，").append(menus.size()).append(" 个菜单入口。模块：");
        int i = 0;
        for (ModuleEntry m : modules) {
            if (i++ >= 24) { sb.append(" 等"); break; }
            if (i > 1) sb.append("、");
            sb.append(m.name()).append("(").append(m.operationCount()).append(")");
        }
        return sb.toString();
    }

    /** 按关键词查功能入口（菜单）、所属模块和相关平台操作。 */
    public Map<String, Object> search(String query, int limit) {
        int max = Math.max(1, Math.min(15, limit));
        String q = query == null ? "" : query.trim();
        Map<String, Object> out = new LinkedHashMap<>();
        if (q.isEmpty()) {
            List<Map<String, Object>> ms = new ArrayList<>();
            for (MenuEntry m : menus) {
                if (ms.size() >= max) break;
                if (m.type().equals("M") || m.type().equals("C")) ms.add(menuView(m));
            }
            out.put("menus", ms);
            List<Map<String, Object>> mods = new ArrayList<>();
            for (ModuleEntry m : modules) {
                if (mods.size() >= max) break;
                Map<String, Object> mo = new LinkedHashMap<>();
                mo.put("name", m.name());
                mo.put("operationCount", m.operationCount());
                mo.put("menus", menuViews(m.menus(), 4));
                mods.add(mo);
            }
            out.put("modules", mods);
            out.put("hint", "传入 query 可按功能关键词搜索菜单入口和平台操作");
            return out;
        }
        Set<String> terms = DocSearch.terms(q);
        if (terms.isEmpty()) terms = Set.of(q.toLowerCase(Locale.ROOT));

        List<Map.Entry<MenuEntry, Integer>> sm = new ArrayList<>();
        for (MenuEntry m : menus) {
            String text = (m.name() + " " + m.breadcrumb() + " " + m.route()).toLowerCase(Locale.ROOT);
            int score = 0;
            for (String t : terms) if (text.contains(t)) score += t.length() >= 2 ? 3 : 1;
            if (score > 0) sm.add(Map.entry(m, score));
        }
        sm.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        List<Map<String, Object>> menuViews = new ArrayList<>();
        for (var e : sm) {
            if (menuViews.size() >= max) break;
            menuViews.add(menuView(e.getKey()));
        }

        List<Map.Entry<ModuleEntry, Integer>> smod = new ArrayList<>();
        for (ModuleEntry m : modules) {
            int score = moduleScore(m, terms);
            if (score > 0) smod.add(Map.entry(m, score));
        }
        smod.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        List<Map<String, Object>> moduleViews = new ArrayList<>();
        for (var e : smod) {
            if (moduleViews.size() >= 4) break;
            Map<String, Object> mo = new LinkedHashMap<>();
            mo.put("name", e.getKey().name());
            mo.put("operationCount", e.getKey().operationCount());
            mo.put("menus", menuViews(e.getKey().menus(), 4));
            moduleViews.add(mo);
        }

        List<Map.Entry<OpBrief, Integer>> sops = new ArrayList<>();
        for (ModuleEntry m : modules) {
            for (OpBrief op : m.operations()) {
                String text = (op.id() + " " + op.title() + " " + op.method() + " " + op.path() + " " + m.name()).toLowerCase(Locale.ROOT);
                int score = 0;
                for (String t : terms) {
                    if (text.contains(t)) score += op.title().toLowerCase(Locale.ROOT).contains(t) ? 4 : 2;
                }
                if (score > 0) sops.add(Map.entry(op, score));
            }
        }
        sops.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        List<Map<String, Object>> opViews = new ArrayList<>();
        Map<String, String> opModule = new HashMap<>();
        for (ModuleEntry m : modules) for (OpBrief op : m.operations()) opModule.put(op.id(), m.name());
        for (var e : sops) {
            if (opViews.size() >= max) break;
            OpBrief op = e.getKey();
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", op.id());
            o.put("title", op.title());
            o.put("module", opModule.getOrDefault(op.id(), ""));
            o.put("method", op.method());
            o.put("path", op.path());
            o.put("risk", op.risk());
            opViews.add(o);
        }

        out.put("menus", menuViews);
        out.put("modules", moduleViews);
        out.put("operations", opViews);
        out.put("hint", "菜单可在页面路径直接进入；平台操作可先用 get_operation 看参数再用 run_operation 调用");
        return out;
    }

    public ObjectNode toJson() {
        ObjectNode root = JSON.createObjectNode();
        root.put("hash", hash);
        root.put("builtAt", builtAt);
        root.put("operationCount", operationCount());
        root.put("menuCount", menus.size());
        ArrayNode outline = root.putArray("manualOutline");
        manualOutline.forEach(outline::add);
        ArrayNode ms = root.putArray("menus");
        for (MenuEntry m : menus) {
            ObjectNode o = ms.addObject();
            o.put("id", m.id());
            o.put("parentId", m.parentId());
            o.put("appId", m.appId());
            o.put("name", m.name());
            o.put("path", m.path());
            o.put("route", m.route());
            o.put("breadcrumb", m.breadcrumb());
            o.put("type", m.type());
        }
        ArrayNode mods = root.putArray("modules");
        for (ModuleEntry mod : modules) {
            ObjectNode mo = mods.addObject();
            mo.put("name", mod.name());
            mo.put("operationCount", mod.operationCount());
            ArrayNode mm = mo.putArray("menus");
            for (MenuEntry m : mod.menus()) {
                ObjectNode o = mm.addObject();
                o.put("name", m.name());
                o.put("breadcrumb", m.breadcrumb());
                o.put("route", m.route());
            }
            ArrayNode ops = mo.putArray("operations");
            for (OpBrief op : mod.operations()) {
                ObjectNode o = ops.addObject();
                o.put("id", op.id());
                o.put("title", op.title());
                o.put("method", op.method());
                o.put("path", op.path());
                o.put("risk", op.risk());
            }
        }
        return root;
    }

    // ---------------- 构建辅助 ----------------

    private static List<MenuEntry> parseMenus(String menusJson) {
        List<MenuEntry> out = new ArrayList<>();
        if (menusJson == null || menusJson.isBlank()) return out;
        try {
            JsonNode arr = JSON.readTree(menusJson);
            if (!arr.isArray()) return out;
            Map<Long, JsonNode> raw = new LinkedHashMap<>();
            for (JsonNode n : arr) {
                long id = n.path("menuId").asLong(0);
                if (id > 0) raw.put(id, n);
            }
            for (JsonNode n : arr) {
                long id = n.path("menuId").asLong(0);
                String type = n.path("menuType").asText("").trim().toUpperCase(Locale.ROOT);
                if (id <= 0 || "F".equals(type)) continue;
                String name = n.path("menuName").asText("").trim();
                if (name.isEmpty()) continue;
                long parentId = n.path("parentId").asLong(0);
                int appId = n.path("appId").asInt(0);
                String path = n.path("path").asText("").trim();
                String route = routeOf(appId, path);
                String breadcrumb = breadcrumbOf(id, raw);
                out.add(new MenuEntry(id, parentId, appId, name, path, route, breadcrumb, type));
            }
        } catch (Exception ignored) { }
        return out;
    }

    private static String routeOf(int appId, String path) {
        if (path == null || path.isBlank()) return "";
        if (appId == 15) {
            if (path.startsWith("/platform")) return path;
            return path.startsWith("/") ? "/platform" + path : "/platform/" + path;
        }
        return path;
    }

    private static String breadcrumbOf(long id, Map<Long, JsonNode> raw) {
        List<String> parts = new ArrayList<>();
        long cur = id;
        int guard = 0;
        Set<Long> seen = new HashSet<>();
        while (cur > 0 && guard++ < 8 && seen.add(cur)) {
            JsonNode n = raw.get(cur);
            if (n == null) break;
            String name = n.path("menuName").asText("").trim();
            if (!name.isEmpty()) parts.add(name);
            cur = n.path("parentId").asLong(0);
        }
        Collections.reverse(parts);
        return String.join(" → ", parts);
    }

    private static List<MenuEntry> menusForModule(String module, List<MenuEntry> menus) {
        Set<String> keys = new LinkedHashSet<>();
        String m = module == null ? "" : module;
        for (String token : MODULE_TOKENS) if (m.contains(token)) keys.add(token);
        int dash = m.indexOf('-');
        if (dash >= 0 && dash + 1 < m.length()) keys.add(m.substring(dash + 1));
        if (keys.isEmpty()) keys.add(m);
        List<MenuEntry> out = new ArrayList<>();
        for (MenuEntry menu : menus) {
            if (menu.route().isBlank()) continue;
            String text = menu.name() + " " + menu.breadcrumb();
            boolean hit = false;
            for (String k : keys) if (!k.isBlank() && text.contains(k)) { hit = true; break; }
            if (hit) {
                out.add(menu);
                if (out.size() >= 6) break;
            }
        }
        return out;
    }

    private static int moduleScore(ModuleEntry m, Set<String> terms) {
        String text = (m.name() + " " + m.menus().stream().map(MenuEntry::breadcrumb).reduce("", (a, b) -> a + " " + b)).toLowerCase(Locale.ROOT);
        int score = 0;
        for (String t : terms) if (text.contains(t)) score += 3;
        for (OpBrief op : m.operations()) {
            String t = (op.title() + " " + op.id()).toLowerCase(Locale.ROOT);
            for (String term : terms) if (t.contains(term)) score += 1;
        }
        return score;
    }

    private static Map<String, Object> menuView(MenuEntry m) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("name", m.name());
        o.put("breadcrumb", m.breadcrumb());
        o.put("route", m.route());
        return o;
    }

    private static List<Map<String, Object>> menuViews(List<MenuEntry> list, int max) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (MenuEntry m : list) {
            if (out.size() >= max) break;
            out.add(menuView(m));
        }
        return out;
    }

    private static String computeHash(List<ModuleEntry> modules, List<MenuEntry> menus) {
        StringBuilder sb = new StringBuilder();
        for (ModuleEntry m : modules) {
            sb.append("M|").append(m.name()).append('\n');
            for (OpBrief op : m.operations())
                sb.append(op.id()).append('|').append(op.method()).append('|').append(op.path()).append('|').append(op.risk()).append('\n');
        }
        List<MenuEntry> sorted = new ArrayList<>(menus);
        sorted.sort(Comparator.comparingLong(MenuEntry::id));
        for (MenuEntry m : sorted)
            sb.append("N|").append(m.id()).append('|').append(m.parentId()).append('|').append(m.name()).append('|').append(m.path()).append('\n');
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return Integer.toHexString(sb.toString().hashCode());
        }
    }
}
