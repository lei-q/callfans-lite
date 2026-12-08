package cn.callfans.admin.lite.ai;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/** 平台答疑的知识来源：扫描指定目录下的 .md / .html 文本，切成段落后做简单关键词检索（先做简单版，不依赖向量库）。 */
public class DocSearch {
    public record Hit(String source, String text, int score) { }

    private final List<Path> roots;
    private List<Chunk> chunks;
    private record Chunk(String source, String text, String lower) { }

    public DocSearch(List<Path> roots) { this.roots = roots; }

    private synchronized List<Chunk> chunks() {
        if (chunks != null) return chunks;
        List<Chunk> out = new ArrayList<>();
        for (Path root : roots) {
            if (!Files.isDirectory(root)) continue;
            try (Stream<Path> s = Files.walk(root, 4)) {
                s.filter(Files::isRegularFile).filter(p -> {
                    String n = p.getFileName().toString().toLowerCase();
                    return (n.endsWith(".md") || n.endsWith(".html")) && !n.contains("ai-bot-design");
                }).limit(200).forEach(p -> index(root, p, out));
            } catch (IOException ignored) { }
        }
        return chunks = out;
    }

    private void index(Path root, Path p, List<Chunk> out) {
        try {
            if (Files.size(p) > 3_000_000) return;
            String raw = Files.readString(p, StandardCharsets.UTF_8);
            if (p.toString().toLowerCase().endsWith(".html")) raw = raw.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ").replaceAll("<br\\s*/?>|</(p|div|li|h\\d|tr)>", "\n").replaceAll("<[^>]+>", " ").replace("&nbsp;", " ");
            String src = root.getFileName() + "/" + root.relativize(p);
            StringBuilder cur = new StringBuilder();
            for (String line : raw.split("\\R")) {
                if (line.isBlank() || cur.length() > 600) { flush(src, cur, out); }
                if (!line.isBlank()) cur.append(line.strip()).append('\n');
            }
            flush(src, cur, out);
        } catch (IOException ignored) { }
    }

    private static void flush(String src, StringBuilder cur, List<Chunk> out) {
        String t = cur.toString().strip();
        cur.setLength(0);
        if (t.length() >= 12) out.add(new Chunk(src, t, t.toLowerCase()));
    }

    public List<Hit> search(String query, int limit) {
        Set<String> terms = new LinkedHashSet<>();
        String q = query == null ? "" : query.toLowerCase();
        for (String w : q.split("[^\\p{L}\\p{N}]+")) if (w.length() >= 2) terms.add(w);
        // 中文没有空格：补充二元组
        String cjk = q.replaceAll("[^\\u4e00-\\u9fff]", "");
        for (int i = 0; i + 1 < cjk.length(); i++) terms.add(cjk.substring(i, i + 2));
        if (terms.isEmpty()) return List.of();
        List<Hit> hits = new ArrayList<>();
        for (Chunk c : chunks()) {
            int score = 0;
            for (String t : terms) if (c.lower().contains(t)) score += t.length() > 2 ? 3 : 1;
            if (score > 0) hits.add(new Hit(c.source(), c.text().length() > 700 ? c.text().substring(0, 700) + "…" : c.text(), score));
        }
        hits.sort(Comparator.comparingInt(Hit::score).reversed());
        return hits.subList(0, Math.min(limit, hits.size()));
    }
}
