package cn.callfans.admin.lite.ai;

import cn.callfans.commons.utils.SecurityUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.*;

/**
 * 最近后端异常上下文（内存环形缓存，不落盘）：按 X-Request-Id 关联本次接口异常的后端堆栈，
 * 供「交给 CallFans AI 解决」时作为诊断上下文使用。保留最近 200 条 / 30 分钟，敏感信息由调用方脱敏。
 */
@Component
public class ErrorContextRegistry {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_ENTRIES = 200;
    private static final long TTL_MS = 30 * 60_000L;

    public record Entry(String requestId, String method, String path, String query, String exceptionClass,
                        String message, List<String> causes, String stack, String userId, String operatorName,
                        long time) { }

    private final Map<String, Entry> entries = Collections.synchronizedMap(new LinkedHashMap<>());

    public void record(HttpServletRequest req, Throwable error) {
        if (req == null || error == null) return;
        Object attr = req.getAttribute(RequestIdFilter.ATTR);
        if (attr == null) return;
        String requestId = String.valueOf(attr);
        String userId = "", userName = "";
        try { Long id = SecurityUtils.getUserId(); userId = id == null ? "" : String.valueOf(id); } catch (Exception ignored) { }
        try { userName = SecurityUtils.getUsername(); } catch (Exception ignored) { }
        if (userName == null) userName = "";
        List<String> causes = new ArrayList<>();
        Throwable cur = error.getCause();
        int guard = 0;
        while (cur != null && guard++ < 5) {
            causes.add(cur.getClass().getSimpleName() + ": " + clean(cur.getMessage(), 300));
            cur = cur.getCause();
        }
        StringWriter sw = new StringWriter();
        error.printStackTrace(new PrintWriter(sw));
        String stack = keepCausesInStack(sw.toString());
        Entry e = new Entry(requestId, req.getMethod(), req.getRequestURI(), req.getQueryString(),
                error.getClass().getSimpleName(), clean(error.getMessage(), 600), causes, stack, userId, userName, System.currentTimeMillis());
        synchronized (entries) {
            prune();
            entries.put(requestId, e);
            while (entries.size() > MAX_ENTRIES) entries.remove(entries.keySet().iterator().next());
        }
    }

    public Entry find(String requestId) {
        if (requestId == null || requestId.isBlank()) return null;
        synchronized (entries) {
            prune();
            return entries.get(requestId.trim());
        }
    }

    public Map<String, Object> toMap(Entry e) {
        if (e == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requestId", e.requestId());
        m.put("method", e.method());
        m.put("path", e.path());
        m.put("query", clean(e.query(), 500));
        m.put("exceptionClass", e.exceptionClass());
        m.put("message", e.message());
        m.put("causes", e.causes());
        String upstream = e.causes().isEmpty()
                ? (e.exceptionClass() + ": " + (e.message() == null ? "" : e.message())).trim()
                : e.causes().get(e.causes().size() - 1);
        m.put("upstreamCause", clean(upstream, 500));
        m.put("causedBy", causedByLines(e.stack()));
        m.put("stack", e.stack());
        return m;
    }

    /** 截断长堆栈时保留全部 Caused by 根因行（否则顶层 JUnit/框架栈会把最上游原因挤出前 4000 字）。 */
    private static String keepCausesInStack(String full) {
        if (full == null) return "";
        List<String> causes = new ArrayList<>();
        for (String line : full.split("\\R")) {
            String t = line.strip();
            if (t.startsWith("Caused by:") && causes.size() < 8 && !causes.contains(t)) causes.add(t);
        }
        if (full.length() <= 4000) return full;
        String head = full.substring(0, 3200);
        StringBuilder sb = new StringBuilder(head).append("\n…（堆栈已截断）\n");
        for (String c : causes) if (!head.contains(c)) sb.append(c).append('\n');
        String out = sb.toString();
        return out.length() > 4000 ? out.substring(0, 4000) + "…" : out;
    }

    /** 异常栈里按从外到内顺序的 Caused by 行（最后一个是最上游根因）。 */
    private static List<String> causedByLines(String stack) {
        List<String> out = new ArrayList<>();
        if (stack == null) return out;
        for (String line : stack.split("\\R")) {
            String t = line.strip();
            if (t.startsWith("Caused by:") && out.size() < 8) {
                out.add(clean(t, 400));
            }
        }
        return out;
    }

    private void prune() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, Entry>> it = entries.entrySet().iterator();
        while (it.hasNext()) {
            if (now - it.next().getValue().time() > TTL_MS) it.remove();
        }
    }

    private static String clean(String s, int max) {
        if (s == null) return "";
        String c = s.replaceAll("[\\p{Cntrl}&&[^\\n]]", " ").replace("<", "‹").replace(">", "›").strip();
        return c.length() > max ? c.substring(0, max) + "…" : c;
    }

    static JsonNode toJson(Object value) {
        try { return JSON.valueToTree(value); } catch (Exception e) { return null; }
    }
}
