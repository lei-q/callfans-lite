package cn.callfans.admin.lite.ai;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 平台答疑的知识来源，做简单检索（不依赖向量库）：
 * <ul>
 *   <li>用户手册（随安装包的 static/user_manual/index.html；手册内容是页面脚本里的结构化数据，这里按章节/小节解析成段落）；</li>
 *   <li>docs/ 等目录下的 .md/.html 文本。</li>
 * </ul>
 * 打分用词频-逆文档频率（IDF）：越稀有的词权重越大，所以「社媒中心」比「中心」更能定位到相关段落；章节标题命中额外加分。
 */
public class DocSearch {
    public record Hit(String source, String text, int score) { }

    private record Chunk(String source, String heading, String text, String lower) { }

    private final List<Path> roots;
    private final String manualHtml;
    private final String playbook;
    private List<Chunk> chunks;
    private List<String> outline;
    private Map<String, Integer> df;

    /** @param manualHtml 用户手册 index.html 的内容（可为 null） */
    public DocSearch(List<Path> roots, String manualHtml) { this(roots, manualHtml, null); }

    public DocSearch(List<Path> roots, String manualHtml, String playbook) {
        this.roots = roots;
        this.manualHtml = manualHtml;
        this.playbook = playbook;
    }

    public DocSearch(List<Path> roots) { this(roots, null, null); }

    /** 读取随安装包发布的内置排查技能文本（合并为可检索的故障排查内容）。 */
    public static String loadPlaybook() {
        return AiSkillStore.loadBuiltinDocs();
    }

    /** 从 classpath（安装包）或仓库目录读取用户手册。 */
    public static String loadManual(List<Path> fallbackDirs) {
        try (InputStream in = DocSearch.class.getResourceAsStream("/static/user_manual/index.html")) {
            if (in != null) return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ignored) { }
        for (Path d : fallbackDirs) {
            Path f = d.resolve("index.html");
            try { if (Files.isRegularFile(f) && f.toString().contains("manual")) return Files.readString(f, StandardCharsets.UTF_8); } catch (IOException ignored) { }
        }
        return null;
    }

    /** 手册的章节目录（中文标题），用来让模型知道平台有哪些模块。 */
    public synchronized List<String> outline() { chunks(); return outline; }

    private synchronized List<Chunk> chunks() {
        if (chunks != null) return chunks;
        List<Chunk> out = new ArrayList<>();
        outline = new ArrayList<>();
        if (manualHtml != null) parseManual(manualHtml, out, outline);
        if (playbook != null) indexPlaybook(playbook, out);
        for (Path root : roots) {
            if (!Files.isDirectory(root)) continue;
            try (Stream<Path> s = Files.walk(root, 4)) {
                s.filter(Files::isRegularFile).filter(p -> {
                    String n = p.getFileName().toString().toLowerCase();
                    return (n.endsWith(".md") || (n.endsWith(".html") && !root.toString().contains("user-manual") && !root.toString().contains("user_manual")))
                            && !n.contains("ai-bot-design");
                }).limit(200).forEach(p -> index(root, p, out));
            } catch (IOException ignored) { }
        }
        // 文档频率
        Map<String, Integer> d = new HashMap<>();
        chunks = out;
        df = d;
        return chunks;
    }

    /** 把故障排查手册按二级标题分块索引，便于 search_docs 命中具体排查场景。 */
    private static void indexPlaybook(String md, List<Chunk> out) {
        String section = "";
        StringBuilder cur = new StringBuilder();
        for (String line : md.split("\\R")) {
            if (line.startsWith("## ")) {
                flushPlaybook(out, section, cur);
                section = line.substring(3).strip();
            } else if (!line.isBlank()) {
                cur.append(line.strip()).append('\n');
            }
        }
        flushPlaybook(out, section, cur);
    }

    private static void flushPlaybook(List<Chunk> out, String section, StringBuilder cur) {
        String t = cur.toString().strip();
        cur.setLength(0);
        if (t.length() < 8) return;
        String heading = "故障排查手册" + (section.isEmpty() ? "" : " · " + section);
        out.add(new Chunk(heading, heading, t.length() > 1400 ? t.substring(0, 1400) + "…" : t, (heading + "\n" + t).toLowerCase()));
    }

    // ---------------- 用户手册解析 ----------------
    // ---------------- 用户手册解析 ----------------

    private static final String STR = "\"((?:[^\"\\\\]|\\\\.)*)\"";
    private static final Pattern TOKEN = Pattern.compile(
            "id:\\s*\"([\\w-]+)\"\\s*,\\s*title:\\s*" + STR                                  // 1,2 章节
            + "|type:\\s*\"(h1|h2|h3)\"\\s*,\\s*text:\\s*" + STR                              // 3,4 小节标题
            + "|\\btext:\\s*" + STR                                                           // 5 段落/提示
            + "|(\\[\\s*\"(?:[^\"\\\\]|\\\\.)*\"(?:\\s*,\\s*\"(?:[^\"\\\\]|\\\\.)*\")*\\s*\\])"); // 6 字符串数组（表头/行/列表）
    private static final Pattern STR_ITEM = Pattern.compile(STR);

    static void parseManual(String html, List<Chunk> out, List<String> outline) {
        String section = "", sub = "";
        StringBuilder cur = new StringBuilder();
        Set<String> seenSections = new HashSet<>();
        Matcher m = TOKEN.matcher(html);
        while (m.find()) {
            if (m.group(1) != null) {
                flush(out, section, sub, cur);
                String title = plain(unescape(m.group(2)));
                // 中英文两份手册 id 相同，目录只记第一份（中文）
                if (seenSections.add(m.group(1))) outline.add(title);
                section = title; sub = "";
            } else if (m.group(3) != null) {
                flush(out, section, sub, cur);
                sub = plain(unescape(m.group(4)));
            } else if (m.group(5) != null) {
                append(out, section, sub, cur, plain(unescape(m.group(5))));
            } else if (m.group(6) != null) {
                List<String> cells = new ArrayList<>();
                Matcher it = STR_ITEM.matcher(m.group(6));
                while (it.find()) cells.add(plain(unescape(it.group(1))));
                append(out, section, sub, cur, String.join(" | ", cells));
            }
        }
        flush(out, section, sub, cur);
    }

    private static void append(List<Chunk> out, String section, String sub, StringBuilder cur, String line) {
        if (line.isBlank()) return;
        if (cur.length() > 700) flush(out, section, sub, cur);
        cur.append(line).append('\n');
    }

    private static void flush(List<Chunk> out, String section, String sub, StringBuilder cur) {
        String t = cur.toString().strip();
        cur.setLength(0);
        if (t.length() < 8) return;
        String heading = section + (sub.isEmpty() ? "" : " › " + sub);
        out.add(new Chunk("用户手册 · " + heading, heading, t, (heading + "\n" + t).toLowerCase()));
    }

    private static String unescape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                switch (n) {
                    case 'n' -> b.append('\n');
                    case 't' -> b.append(' ');
                    case 'u' -> {
                        if (i + 4 < s.length()) { try { b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; } catch (NumberFormatException e) { b.append('u'); } }
                    }
                    default -> b.append(n);
                }
            } else b.append(c);
        }
        return b.toString();
    }

    private static String plain(String s) {
        return s.replaceAll("<[^>]+>", "").replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replaceAll("[ \\t]+", " ").strip();
    }

    // ---------------- 目录里的文档 ----------------

    private void index(Path root, Path p, List<Chunk> out) {
        try {
            if (Files.size(p) > 3_000_000) return;
            String raw = Files.readString(p, StandardCharsets.UTF_8);
            if (p.toString().toLowerCase().endsWith(".html")) raw = raw.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ").replaceAll("<br\\s*/?>|</(p|div|li|h\\d|tr)>", "\n").replaceAll("<[^>]+>", " ").replace("&nbsp;", " ");
            String src = root.getFileName() + "/" + root.relativize(p);
            StringBuilder cur = new StringBuilder();
            for (String line : raw.split("\\R")) {
                if (line.isBlank() || cur.length() > 600) flush(out, src, "", cur);
                if (!line.isBlank()) cur.append(line.strip()).append('\n');
            }
            flush(out, src, "", cur);
        } catch (IOException ignored) { }
    }

    // ---------------- 检索 ----------------

    private static final String STOP_CHARS = "是的了吗嘛呢啊么什干怎我你吧有在和与或把被这那哪个请问能可以如何";

    static Set<String> terms(String query) {
        Set<String> terms = new LinkedHashSet<>();
        String q = query == null ? "" : query.toLowerCase();
        for (String w : q.split("[^\\p{L}\\p{N}]+")) {
            if (w.length() >= 2 && !w.matches("[\\u4e00-\\u9fff]+")) terms.add(w);
        }
        // 中文：按停用字切成连续片段，再取 2～6 字的所有子串
        StringBuilder run = new StringBuilder();
        List<String> runs = new ArrayList<>();
        for (char c : q.toCharArray()) {
            if (c >= 0x4e00 && c <= 0x9fff && STOP_CHARS.indexOf(c) < 0) run.append(c);
            else { if (run.length() > 0) runs.add(run.toString()); run.setLength(0); }
        }
        if (run.length() > 0) runs.add(run.toString());
        for (String r : runs) {
            for (int len = 2; len <= Math.min(6, r.length()); len++)
                for (int i = 0; i + len <= r.length(); i++) terms.add(r.substring(i, i + len));
        }
        return terms;
    }

    public List<Hit> search(String query, int limit) {
        Set<String> terms = terms(query);
        if (terms.isEmpty()) return List.of();
        List<Chunk> all = chunks();
        if (all.isEmpty()) return List.of();
        // IDF：出现在越少段落里的词越有区分度
        Map<String, Double> weight = new HashMap<>();
        for (String t : terms) {
            int n = 0;
            for (Chunk c : all) if (c.lower().contains(t)) n++;
            if (n > 0) weight.put(t, Math.log(1.0 + (double) all.size() / n) * Math.sqrt(t.length()));
        }
        List<Hit> hits = new ArrayList<>();
        for (Chunk c : all) {
            double score = 0;
            String head = c.heading().toLowerCase();
            for (Map.Entry<String, Double> e : weight.entrySet()) {
                if (!c.lower().contains(e.getKey())) continue;
                score += e.getValue();
                if (head.contains(e.getKey())) score += e.getValue();   // 标题命中加倍
            }
            if (score > 0) hits.add(new Hit(c.source(), c.text().length() > 900 ? c.text().substring(0, 900) + "…" : c.text(), (int) Math.round(score * 10)));
        }
        hits.sort(Comparator.comparingInt(Hit::score).reversed());
        return hits.subList(0, Math.min(limit, hits.size()));
    }
}
