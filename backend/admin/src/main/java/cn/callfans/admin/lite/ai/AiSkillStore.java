package cn.callfans.admin.lite.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Stream;

/**
 * AI 技能库：把平台各模块的排查与处理方法沉淀成一个技能一个 Markdown 文件。
 * <ul>
 *   <li>内置技能：classpath {@code /lite/skills/*.md}，随安装包发布；</li>
 *   <li>自动学习技能：{@code ~/.callfans/ai-skills/auto/*.md}，由平台功能变化触发自动生成；</li>
 *   <li>用户技能：{@code ~/.callfans/ai-skills/*.md}，可自行新增或修改。</li>
 * </ul>
 * 文件头部用简单 YAML front-matter（name/title/module/description/keywords/operations/menus/status）。
 * 停用状态与自动生成内容的哈希保存在 {@code ~/.callfans/ai-skills/state.json}，用于避免覆盖用户手改过的技能。
 */
public class AiSkillStore {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    public static final List<String> BUILTIN_NAMES = List.of(
            "runtime-env", "adb-connection", "proxy-network", "account-management", "task-plan",
            "cloud-phone-box", "permission-purchase", "update-performance", "code-bug", "projection-recovery");
    private static final String NAME_RE = "[a-z0-9][a-z0-9-]{0,60}";

    public static final class Skill {
        public String name = "";
        public String title = "";
        public String description = "";
        public String module = "通用";
        public String body = "";
        public String source = "builtin";   // builtin / auto / user
        public String status = "active";    // active / deprecated
        public List<String> keywords = new ArrayList<>();
        public List<String> operations = new ArrayList<>();
        public List<String> menus = new ArrayList<>();
        public Path file;
        public boolean builtin;
        public boolean disabled;
        public String updatedAt = "";

        public boolean active() { return !disabled && !"deprecated".equalsIgnoreCase(status); }
    }

    public static final class State {
        public List<String> disabled = new ArrayList<>();
        public Map<String, String> hashes = new LinkedHashMap<>();
    }

    public enum WriteAction { CREATED, UPDATED, UNCHANGED, SKIPPED }

    private final Path skillsDir;
    private final Path autoDir;
    private final Path stateFile;

    /** @param callfansHome 本机数据目录（如 ~/.callfans）；为 null 时只用内置技能（测试/只读场景）。 */
    public AiSkillStore(Path callfansHome) {
        if (callfansHome == null) {
            this.skillsDir = null;
            this.autoDir = null;
            this.stateFile = null;
        } else {
            this.skillsDir = callfansHome.resolve("ai-skills");
            this.autoDir = this.skillsDir.resolve("auto");
            this.stateFile = this.skillsDir.resolve("state.json");
        }
    }

    public Path skillsDir() { return skillsDir; }
    public Path autoDir() { return autoDir; }

    // ---------------- 查询 ----------------

    public synchronized List<Skill> all() {
        State state = readState();
        Set<String> disabled = new HashSet<>(state.disabled);
        Map<String, Skill> map = new LinkedHashMap<>();
        for (String name : BUILTIN_NAMES) {
            String raw = builtinRaw(name);
            if (raw == null) continue;
            Skill s = parse(raw, name, "builtin", null);
            s.builtin = true;
            s.disabled = disabled.contains(s.name);
            map.put(s.name, s);
        }
        if (skillsDir != null) {
            loadDir(skillsDir, "user", map, disabled);
            loadDir(autoDir, "auto", map, disabled);
        }
        return new ArrayList<>(map.values());
    }

    public List<Skill> activeSkills() {
        List<Skill> out = new ArrayList<>();
        for (Skill s : all()) if (s.active()) out.add(s);
        return out;
    }

    public Skill find(String name) {
        if (name == null || name.isBlank()) return null;
        String n = name.trim().toLowerCase(Locale.ROOT);
        for (Skill s : all()) if (s.name.equals(n)) return s;
        return null;
    }

    /** 系统提示词里的精简技能目录（名称 + 一句话用途），具体步骤用 get_skill 按需读取。 */
    public String catalogForPrompt() {
        List<Skill> active = activeSkills();
        if (active.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("可用排查技能（遇到异常或排查问题先用 search_skills 搜索，再用 get_skill 读取完整步骤并照做）：\n");
        int i = 0;
        for (Skill s : active) {
            if (i++ >= 40) { sb.append("- 等共 ").append(active.size()).append(" 个技能\n"); break; }
            sb.append("- ").append(s.name).append("（").append(cleanLine(s.title, 40)).append("）：")
                    .append(cleanLine(s.description, 90)).append('\n');
        }
        return sb.toString().stripTrailing();
    }

    /** 按关键词搜索技能（名称/标题/描述/关键词/正文），返回精简命中。 */
    public List<Map<String, Object>> search(String query, String module, int limit) {
        List<Skill> pool = activeSkills();
        String mod = module == null ? "" : module.trim().toLowerCase(Locale.ROOT);
        String q = query == null ? "" : query.trim();
        List<Map.Entry<Skill, Integer>> scored = new ArrayList<>();
        Set<String> terms = q.isEmpty() ? Set.of() : DocSearch.terms(q);
        if (!q.isEmpty() && terms.isEmpty()) terms = Set.of(q.toLowerCase(Locale.ROOT));
        for (Skill s : pool) {
            if (!mod.isEmpty() && !s.module.toLowerCase(Locale.ROOT).contains(mod) && !s.name.contains(mod)) continue;
            int score = 0;
            if (!terms.isEmpty()) {
                String title = (s.title + " " + s.description + " " + String.join(" ", s.keywords)).toLowerCase(Locale.ROOT);
                String body = s.body.toLowerCase(Locale.ROOT);
                for (String t : terms) {
                    if (title.contains(t)) score += 4;
                    if (body.contains(t)) score += 1;
                }
                if (score == 0) continue;
            }
            scored.add(Map.entry(s, score));
        }
        scored.sort((a, b) -> {
            int c = Integer.compare(b.getValue(), a.getValue());
            if (c != 0) return c;
            int src = Boolean.compare(b.getKey().builtin, a.getKey().builtin);
            return src != 0 ? src : a.getKey().name.compareTo(b.getKey().name);
        });
        int max = Math.max(1, Math.min(20, limit));
        List<Map<String, Object>> out = new ArrayList<>();
        for (var e : scored) {
            if (out.size() >= max) break;
            Skill s = e.getKey();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", s.name);
            m.put("title", s.title);
            m.put("description", s.description);
            m.put("module", s.module);
            m.put("source", s.source);
            m.put("score", e.getValue());
            if (!q.isEmpty()) m.put("snippet", cleanLine(snippetFor(s, terms), 220));
            out.add(m);
        }
        return out;
    }

    // ---------------- 管理 ----------------

    public boolean setEnabled(String name, boolean enabled) {
        Skill s = find(name);
        if (s == null) return false;
        State st = readState();
        st.disabled.removeIf(n -> n.equals(s.name));
        if (!enabled) st.disabled.add(s.name);
        writeState(st);
        return true;
    }

    /** 删除用户/自动技能文件（内置技能不可删除，只能停用）。 */
    public boolean delete(String name) {
        Skill s = find(name);
        if (s == null || s.builtin || s.file == null) return false;
        try {
            Files.deleteIfExists(s.file);
        } catch (IOException e) {
            return false;
        }
        State st = readState();
        st.disabled.removeIf(n -> n.equals(s.name));
        st.hashes.remove(s.name);
        writeState(st);
        return true;
    }

    /**
     * 写入自动学习技能：已存在时只有「内容仍是上次自动生成的原样」才允许更新，用户手动改过的文件不会被覆盖。
     */
    public synchronized WriteAction writeAuto(String name, String content) {
        if (skillsDir == null || autoDir == null) return WriteAction.SKIPPED;
        if (name == null || !name.matches("auto-[a-z0-9-]{1,60}")) return WriteAction.SKIPPED;
        String hash = sha256(content);
        try {
            Files.createDirectories(autoDir);
            Path target = autoDir.resolve(name + ".md").normalize();
            if (!target.startsWith(autoDir.normalize())) return WriteAction.SKIPPED;
            State st = readState();
            if (Files.exists(target)) {
                String current = Files.readString(target, StandardCharsets.UTF_8);
                if (current.equals(content)) {
                    st.hashes.put(name, hash);
                    writeState(st);
                    return WriteAction.UNCHANGED;
                }
                String recorded = st.hashes.get(name);
                if (recorded == null || !recorded.equals(sha256(current))) return WriteAction.SKIPPED;
                writeAtomic(target, content);
                st.hashes.put(name, hash);
                writeState(st);
                return WriteAction.UPDATED;
            }
            if (Files.exists(skillsDir.resolve(name + ".md"))) return WriteAction.SKIPPED;
            writeAtomic(target, content);
            st.hashes.put(name, hash);
            writeState(st);
            return WriteAction.CREATED;
        } catch (IOException e) {
            return WriteAction.SKIPPED;
        }
    }

    /** 把自动技能标记为停用/废弃（功能已从平台消失时保留文件不删除）。 */
    public synchronized WriteAction markDeprecated(String name) {
        Skill s = find(name);
        if (s == null || !"auto".equals(s.source) || s.file == null) return WriteAction.SKIPPED;
        if ("deprecated".equalsIgnoreCase(s.status)) return WriteAction.UNCHANGED;
        try {
            String current = Files.readString(s.file, StandardCharsets.UTF_8);
            String recorded = readState().hashes.get(name);
            if (recorded == null || !recorded.equals(sha256(current))) return WriteAction.SKIPPED;
            String updated = withFrontMatterStatus(current, "deprecated");
            writeAtomic(s.file, updated);
            State st = readState();
            st.hashes.put(name, sha256(updated));
            writeState(st);
            return WriteAction.UPDATED;
        } catch (IOException e) {
            return WriteAction.SKIPPED;
        }
    }

    /** 自动学习生成时间格式化（统一给 front-matter/界面用）。 */
    public static String nowText() { return LocalDateTime.now().format(TIME_FMT); }

    // ---------------- 内置资源 ----------------

    static String builtinRaw(String name) {
        try (InputStream in = AiSkillStore.class.getResourceAsStream("/lite/skills/" + name + ".md")) {
            if (in != null) return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ignored) { }
        return null;
    }

    /** 合并内置技能正文，供 DocSearch 检索（兼容旧「故障排查手册」检索入口）。 */
    public static String loadBuiltinDocs() {
        StringBuilder sb = new StringBuilder();
        for (String name : BUILTIN_NAMES) {
            String raw = builtinRaw(name);
            if (raw == null) continue;
            Skill s = parse(raw, name, "builtin", null);
            if (sb.length() > 0) sb.append("\n\n");
            sb.append("## ").append(s.title).append("\n\n").append(s.body.strip());
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    // ---------------- 文件读取/解析 ----------------

    private void loadDir(Path dir, String source, Map<String, Skill> map, Set<String> disabled) {
        if (dir == null || !Files.isDirectory(dir)) return;
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".md"))
                    .sorted()
                    .forEach(p -> {
                        try {
                            String raw = Files.readString(p, StandardCharsets.UTF_8);
                            String fallback = p.getFileName().toString().replaceAll("(?i)\\.md$", "");
                            Skill s = parse(raw, fallback, source, p);
                            if (map.containsKey(s.name)) return;
                            // 根目录里的 auto-* 文件归为自动学习来源，便于界面展示
                            if ("user".equals(source) && s.name.startsWith("auto-")) s.source = "auto";
                            s.disabled = disabled.contains(s.name);
                            map.put(s.name, s);
                        } catch (Exception ignored) { }
                    });
        } catch (IOException ignored) { }
    }

    static Skill parse(String raw, String fallbackName, String source, Path file) {
        Skill s = new Skill();
        s.source = source;
        s.file = file;
        Map<String, String> meta = new LinkedHashMap<>();
        String body = raw == null ? "" : raw.replace("\r\n", "\n");
        if (body.startsWith("---")) {
            int first = body.indexOf('\n');
            if (first > 0) {
                int end = body.indexOf("\n---", first);
                if (end > 0) {
                    String head = body.substring(first + 1, end);
                    for (String line : head.split("\n")) {
                        int c = line.indexOf(':');
                        if (c <= 0) continue;
                        String k = line.substring(0, c).trim().toLowerCase(Locale.ROOT);
                        String v = line.substring(c + 1).trim();
                        if (!k.isEmpty()) meta.put(k, unquote(v));
                    }
                    int after = body.indexOf('\n', end + 1);
                    body = after < 0 ? "" : body.substring(after + 1);
                }
            }
        }
        String name = meta.getOrDefault("name", fallbackName == null ? "skill" : fallbackName).trim().toLowerCase(Locale.ROOT);
        if (!name.matches(NAME_RE)) name = (fallbackName == null ? "skill" : fallbackName).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", "-");
        if (name.isBlank()) name = "skill";
        s.name = name;
        s.body = body.strip();
        s.title = meta.getOrDefault("title", name).trim();
        s.module = meta.getOrDefault("module", "通用").trim();
        s.status = meta.getOrDefault("status", "active").trim().toLowerCase(Locale.ROOT);
        if (!"deprecated".equals(s.status)) s.status = "active";
        s.description = meta.getOrDefault("description", "").trim();
        if (s.description.isBlank()) {
            for (String line : s.body.split("\n")) {
                String t = line.replaceAll("^[#>\\-*\\s]+", "").strip();
                if (t.length() >= 4) { s.description = t; break; }
            }
        }
        s.keywords = listValue(meta.get("keywords"));
        s.operations = listValue(meta.get("operations"));
        s.menus = listValue(meta.get("menus"));
        if (file != null) {
            try { s.updatedAt = Files.getLastModifiedTime(file).toInstant().toString(); } catch (Exception ignored) { }
        }
        return s;
    }

    private static List<String> listValue(String v) {
        List<String> out = new ArrayList<>();
        if (v == null || v.isBlank()) return out;
        String t = v.trim();
        if (t.startsWith("[") && t.endsWith("]")) t = t.substring(1, t.length() - 1);
        for (String p : t.split(",")) {
            String x = unquote(p.trim());
            if (!x.isBlank()) out.add(x);
        }
        return out;
    }

    private static String unquote(String v) {
        if (v == null) return "";
        String t = v.trim();
        if (t.length() >= 2 && ((t.startsWith("\"") && t.endsWith("\"")) || (t.startsWith("'") && t.endsWith("'"))))
            return t.substring(1, t.length() - 1);
        return t;
    }

    private static String withFrontMatterStatus(String raw, String status) {
        String text = raw.replace("\r\n", "\n");
        if (!text.startsWith("---")) return "---\nstatus: " + status + "\n---\n\n" + text;
        int first = text.indexOf('\n');
        int end = text.indexOf("\n---", first);
        if (first < 0 || end < 0) return "---\nstatus: " + status + "\n---\n\n" + text;
        String head = text.substring(first + 1, end);
        StringBuilder sb = new StringBuilder();
        boolean replaced = false;
        for (String line : head.split("\n", -1)) {
            if (line.toLowerCase(Locale.ROOT).startsWith("status:")) {
                sb.append("status: ").append(status);
                replaced = true;
            } else if (!line.isBlank()) {
                sb.append(line);
            }
            sb.append('\n');
        }
        if (!replaced) sb.insert(0, "status: " + status + "\n");
        return "---\n" + sb + text.substring(end + 1);
    }

    // ---------------- 状态文件 ----------------

    State readState() {
        State st = new State();
        if (stateFile == null || !Files.isRegularFile(stateFile)) return st;
        try {
            JsonNode n = JSON.readTree(Files.readString(stateFile, StandardCharsets.UTF_8));
            if (n.path("disabled").isArray()) for (JsonNode x : n.get("disabled")) {
                String v = x.asText("").trim();
                if (!v.isEmpty()) st.disabled.add(v);
            }
            JsonNode hashes = n.path("hashes");
            if (hashes.isObject()) hashes.fields().forEachRemaining(e -> st.hashes.put(e.getKey(), e.getValue().asText("")));
        } catch (Exception ignored) { }
        return st;
    }

    private void writeState(State st) {
        if (stateFile == null) return;
        try {
            Files.createDirectories(skillsDir);
            ObjectNode root = JSON.createObjectNode();
            ArrayNode dis = root.putArray("disabled");
            new TreeSet<>(st.disabled).forEach(dis::add);
            ObjectNode h = root.putObject("hashes");
            new TreeMap<>(st.hashes).forEach(h::put);
            writeAtomic(stateFile, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(root));
        } catch (IOException ignored) { }
    }

    private static void writeAtomic(Path target, String content) throws IOException {
        Path parent = target.getParent();
        if (parent != null) Files.createDirectories(parent);
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
    }

    // ---------------- 工具 ----------------

    private static String snippetFor(Skill s, Set<String> terms) {
        for (String line : s.body.split("\n")) {
            String t = line.strip();
            if (t.length() < 4) continue;
            String lower = t.toLowerCase(Locale.ROOT);
            for (String term : terms) if (lower.contains(term)) return t;
        }
        return s.description;
    }

    private static String cleanLine(String s, int max) {
        if (s == null) return "";
        String t = s.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
        return t.length() > max ? t.substring(0, max) + "…" : t;
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return Integer.toHexString(s.hashCode());
        }
    }
}
