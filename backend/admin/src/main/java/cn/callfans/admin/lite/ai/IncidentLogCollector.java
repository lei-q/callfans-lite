package cn.callfans.admin.lite.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 异常提交时自动收集日志并追溯到最上游错误（约 6KB 以内，脱敏后随上下文交给 AI）：
 * <ul>
 *   <li>后端日志 logs/backend-console.log：按异常时间和请求线程/请求 ID 向前追溯（默认向前 20 秒），
 *       优先提取最早出现的 ERROR/WARN 与异常栈最深层 Caused by，生成 errorTrace（chain 按时间从早到晚）；</li>
 *   <li>任务日志 task-logs/*.log：按任务 ID 或最近修改匹配，并标出最早出现的错误行 rootError。</li>
 * </ul>
 * 目的：不要只根据前端弹窗里的最终异常提示（可能是包装后的「操作失败」）就让 AI 下结论。
 */
@Component
public class IncidentLogCollector {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int BACKEND_MAX_CHARS = 3500;
    private static final int TASK_TOTAL_CHARS = 2400;
    private static final Pattern TASK_ID_PATTERN = Pattern.compile("(?i)(?:task[_-]?id|taskId)[\"']?\\s*[:=]\\s*[\"']?(\\d{1,20})|任务\\s*[#:：]?\\s*(\\d{1,20})");
    private static final Pattern ANSI = Pattern.compile("\\u001B\\[[0-9;]*m");
    private static final Pattern LOG_LINE = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}\\.\\d{3}) \\|\\s*(TRACE|DEBUG|INFO|WARN|ERROR)\\b[^|]*\\|\\s*([^|]*?)\\s*\\|\\s*(.*)$");
    private static final Pattern REQ_PREFIX = Pattern.compile("^\\[([A-Za-z0-9_-]{8,64})]\\s*(.*)$");
    private static final DateTimeFormatter LOG_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static final long LOOKBACK_MS = 20_000L;
    private static final long LOOKAHEAD_MS = 4_000L;
    private static final String[] TASK_ERROR_KEYWORDS = {
            "error", "exception", "traceback", "failed", "failure", "timeout", "refused", "denied",
            "失败", "异常", "错误", "超时", "拒绝", "无法", "缺少", "未找到", "不存在", "未安装", "不支持", "中断"
    };

    private final Path home;

    @Autowired
    public IncidentLogCollector(Environment env) {
        this(Paths.get(env.getProperty("callfans.home", System.getProperty("user.home") + "/.callfans")));
    }

    public IncidentLogCollector(Path home) { this.home = home; }

    public ObjectNode collect(String requestId, String message, JsonNode params, String pagePath) {
        return collect(requestId, message, params, pagePath, null, null, 0L);
    }

    /**
     * @param errorTimeMs 异常发生时间（后端异常捕获时间或前端上报时间）；<=0 时以日志最后时间为准
     */
    public ObjectNode collect(String requestId, String message, JsonNode params, String pagePath,
                              String method, String apiPath, long errorTimeMs) {
        ObjectNode out = JSON.createObjectNode();
        if (home == null) return out;
        BackendResult backend = backendTrace(requestId, message, method, apiPath, errorTimeMs);
        if (backend != null && !backend.text.isBlank()) {
            out.put("backendLog", backend.text);
            if (backend.trace != null) out.set("errorTrace", backend.trace);
        }
        ArrayNode taskLogs = taskLogs(message, params);
        int total = backend == null ? 0 : backend.text.length();
        ArrayNode trimmed = JSON.createArrayNode();
        for (JsonNode t : taskLogs) {
            String text = t.path("text").asText("");
            if (total + text.length() > BACKEND_MAX_CHARS + TASK_TOTAL_CHARS) break;
            trimmed.add(t);
            total += text.length();
        }
        if (!trimmed.isEmpty()) out.set("taskLogs", trimmed);
        if (!out.isEmpty()) out.put("note", "日志已自动脱敏；errorTrace.rootError 为追溯到的最上游错误日志，deepestCause 为异常栈最深层 Caused by，chain 按时间从早到晚排列，请勿只看弹窗里的最终异常提示");
        return out;
    }

    // ---------------- 后端日志：向上追溯 ----------------

    private static final class LogEntry {
        long timeMs;
        String timeText = "";
        String level = "";
        String thread = "";
        String logger = "";
        String message = "";
        String requestId = "";
        final List<String> causedBy = new ArrayList<>();
        final List<String> stackLines = new ArrayList<>();
        final List<String> extraLines = new ArrayList<>();

        boolean isError() {
            return "ERROR".equals(level) || "WARN".equals(level) || !causedBy.isEmpty();
        }

        String brief() {
            return timeText + " | " + level + " | " + (logger.isBlank() ? thread : logger) + " | " + message;
        }
    }

    private static final class BackendResult {
        final String text;
        final ObjectNode trace;
        BackendResult(String text, ObjectNode trace) { this.text = text; this.trace = trace; }
    }

    private BackendResult backendTrace(String requestId, String message, String method, String apiPath, long errorTimeMs) {
        Path log = home.resolve("logs").resolve("backend-console.log");
        if (!Files.isRegularFile(log)) return null;
        List<String> rawLines = stripAnsi(tailLines(log, 768 * 1024));
        List<LogEntry> entries = parseEntries(rawLines);
        if (entries.isEmpty()) return legacyBackendLog(requestId, rawLines);

        long target = errorTimeMs > 0 ? errorTimeMs : entries.get(entries.size() - 1).timeMs;
        String rid = requestId == null ? "" : requestId.trim();
        List<LogEntry> ridMatched = new ArrayList<>();
        if (rid.length() >= 4) {
            for (LogEntry e : entries) {
                if (rid.equals(e.requestId) || e.message.contains(rid)) ridMatched.add(e);
            }
        }

        long from = target - LOOKBACK_MS;
        long to = target + LOOKAHEAD_MS;
        List<LogEntry> selected = new ArrayList<>();
        if (!ridMatched.isEmpty()) {
            long anchor = ridMatched.get(ridMatched.size() - 1).timeMs;
            from = Math.min(from, anchor - LOOKBACK_MS);
            to = Math.max(to, anchor + LOOKAHEAD_MS);
            Set<String> threads = new HashSet<>();
            for (LogEntry e : ridMatched) threads.add(e.thread);
            long f = from, t = to;
            for (LogEntry e : entries) {
                if (e.timeMs < f || e.timeMs > t) continue;
                if (rid.equals(e.requestId) || e.message.contains(rid) || threads.contains(e.thread)) selected.add(e);
            }
        } else {
            List<LogEntry> windowErrors = new ArrayList<>();
            for (LogEntry e : entries) {
                if (e.timeMs >= from && e.timeMs <= to && e.isError()) windowErrors.add(e);
            }
            List<LogEntry> httpErrors = new ArrayList<>();
            for (LogEntry e : windowErrors) {
                if (e.thread.startsWith("http-") || e.thread.contains("http-nio")) httpErrors.add(e);
            }
            if (!httpErrors.isEmpty()) {
                selected.addAll(httpErrors);
            } else {
                // 非 HTTP 线程（异步/定时任务）：取最接近异常时间、带异常栈或明确错误信息的条目
                List<LogEntry> withStack = new ArrayList<>();
                for (LogEntry e : windowErrors) {
                    if (!e.causedBy.isEmpty() || e.message.contains("Exception") || e.message.contains("异常")) withStack.add(e);
                }
                List<LogEntry> pool = withStack.isEmpty() ? windowErrors : withStack;
                if (pool.size() > 12) pool = pool.subList(pool.size() - 12, pool.size());
                selected.addAll(pool);
            }
            // 同一线程里可能还有更早的上游日志（非 ERROR 级别）；把更早 3 秒同线程日志补进 chain 前面
            if (!selected.isEmpty()) {
                Set<String> threads = new HashSet<>();
                for (LogEntry e : selected) threads.add(e.thread);
                long earliest = selected.stream().mapToLong(e -> e.timeMs).min().orElse(from);
                List<LogEntry> before = new ArrayList<>();
                for (LogEntry e : entries) {
                    if (e.timeMs >= earliest - 3000 && e.timeMs < earliest && threads.contains(e.thread) && e.isError())
                        before.add(e);
                }
                before.addAll(selected);
                selected = before;
            }
        }
        selected.sort(Comparator.comparingLong(e -> e.timeMs));
        if (selected.size() > 25) {
            List<LogEntry> trimmed = new ArrayList<>();
            trimmed.addAll(selected.subList(0, 8));
            trimmed.addAll(selected.subList(selected.size() - 17, selected.size()));
            selected = trimmed;
        }

        if (selected.isEmpty()) {
            // 没找到可关联的错误日志：返回最近日志尾部，不伪造 errorTrace
            String tail = redact(truncateTail(String.join("\n", rawLines.subList(Math.max(0, rawLines.size() - 70), rawLines.size())), 1800));
            return tail.isBlank() ? null : new BackendResult(tail, null);
        }

        String deepestCause = "";
        for (LogEntry e : selected) {
            if (!e.causedBy.isEmpty()) deepestCause = e.causedBy.get(e.causedBy.size() - 1);
        }
        LogEntry earliest = selected.get(0);
        for (LogEntry e : selected) {
            if (e.isError()) { earliest = e; break; }
        }
        String earliestLine = earliest.brief();
        String rootError = !deepestCause.isBlank() && isGenericMessage(earliest.message)
                ? "Caused by: " + deepestCause
                : earliestLine;

        ObjectNode trace = JSON.createObjectNode();
        trace.put("source", "logs/backend-console.log");
        if (method != null && !method.isBlank()) trace.put("method", method);
        if (apiPath != null && !apiPath.isBlank()) trace.put("path", apiPath);
        if (!rid.isBlank()) trace.put("requestId", rid);
        trace.put("matchedBy", ridMatched.isEmpty() ? "time+thread" : "requestId");
        trace.put("rootError", cleanTraceText(redact(rootError), 500));
        if (!deepestCause.isBlank()) trace.put("deepestCause", cleanTraceText(redact("Caused by: " + deepestCause), 500));
        ArrayNode chain = trace.putArray("chain");
        int chainChars = 0;
        for (LogEntry e : selected) {
            String line = cleanTraceText(redact(e.brief()), 400);
            if (chainChars + line.length() <= 2600) { chain.add(line); chainChars += line.length(); }
            for (String cause : e.causedBy) {
                String c = cleanTraceText(redact("  Caused by: " + cause), 400);
                if (chainChars + c.length() <= 2600) { chain.add(c); chainChars += c.length(); }
            }
        }

        StringBuilder text = new StringBuilder();
        for (LogEntry e : selected) {
            appendLimited(text, redact(e.brief()), BACKEND_MAX_CHARS);
            int frames = 0;
            for (String frame : e.stackLines) {
                if (++frames > 4) break;
                appendLimited(text, redact("  " + frame), BACKEND_MAX_CHARS);
            }
            for (String cause : e.causedBy) {
                appendLimited(text, redact("  Caused by: " + cause), BACKEND_MAX_CHARS);
            }
        }
        if (text.length() + 80 < BACKEND_MAX_CHARS) {
            Set<String> selectedThreads = new HashSet<>();
            for (LogEntry e : selected) selectedThreads.add(e.thread);
            List<String> lines = new ArrayList<>();
            for (LogEntry e : entries) {
                if (e.timeMs >= from && e.timeMs <= to && selectedThreads.contains(e.thread)) lines.add(e.brief());
            }
            String tail = truncateTail(redact(String.join("\n", lines)), 1400);
            if (!tail.isBlank()) appendLimited(text, "\n[同线程同时间段日志]\n" + tail, BACKEND_MAX_CHARS);
        }
        return new BackendResult(text.toString().strip(), trace);
    }

    private List<LogEntry> parseEntries(List<String> rawLines) {
        List<LogEntry> out = new ArrayList<>();
        LogEntry current = null;
        for (String raw : rawLines) {
            if (raw == null || raw.isBlank()) continue;
            Matcher m = LOG_LINE.matcher(raw);
            if (m.matches()) {
                LogEntry e = new LogEntry();
                e.timeText = m.group(1);
                try {
                    e.timeMs = LocalDateTime.parse(e.timeText, LOG_TS).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                } catch (Exception ex) {
                    e.timeMs = 0;
                }
                e.level = m.group(2);
                String threadLogger = m.group(3).trim();
                String[] parts = threadLogger.split("\\s+", 2);
                e.thread = parts.length > 0 ? parts[0] : "";
                e.logger = parts.length > 1 ? parts[1] : "";
                e.message = m.group(4).trim();
                Matcher rp = REQ_PREFIX.matcher(e.message);
                if (rp.matches()) {
                    e.requestId = rp.group(1);
                    e.message = rp.group(2);
                }
                current = e;
                out.add(e);
            } else if (current != null) {
                String stripped = raw.stripLeading();
                if (stripped.startsWith("Caused by:") || stripped.startsWith("Suppressed:")) {
                    current.causedBy.add(stripped.replaceFirst("^(Caused by:|Suppressed:)\\s*", ""));
                } else if (raw.startsWith("\t") || raw.startsWith(" ") || stripped.startsWith("at ") || stripped.startsWith("...")) {
                    if (current.stackLines.size() < 12) current.stackLines.add(stripped);
                } else if (current.extraLines.size() < 6) {
                    current.extraLines.add(stripped);
                }
            }
        }
        return out;
    }

    /** 旧格式（没有 | 分隔）日志的兼容路径：按请求 ID/错误关键词匹配行 + 最近若干行。 */
    private BackendResult legacyBackendLog(String requestId, List<String> lines) {
        if (lines.isEmpty()) return null;
        String rid = requestId == null ? "" : requestId.trim();
        List<String> matched = new ArrayList<>();
        if (rid.length() >= 4) {
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).contains(rid)) {
                    for (int j = Math.max(0, i - 2); j <= Math.min(lines.size() - 1, i + 2); j++) {
                        if (!matched.contains(lines.get(j))) matched.add(lines.get(j));
                    }
                }
            }
        }
        if (matched.isEmpty()) {
            for (String line : lines) {
                String l = line.toLowerCase(Locale.ROOT);
                if (l.contains("error") || l.contains("exception") || l.contains("warn")) {
                    if (matched.size() < 25) matched.add(line);
                }
            }
        }
        String tail = String.join("\n", lines.subList(Math.max(0, lines.size() - 70), lines.size()));
        String matchedText = matched.isEmpty() ? "" : truncateTail(redact(String.join("\n", matched)), 1600);
        String tailText = truncateTail(redact(tail), 1800);
        String combined = matchedText.isBlank() ? tailText
                : ("[匹配请求]\n" + matchedText + (tailText.isBlank() ? "" : "\n[最近日志]\n" + tailText));
        if (combined.length() > BACKEND_MAX_CHARS) combined = combined.substring(0, BACKEND_MAX_CHARS) + "…";
        ObjectNode trace = null;
        if (!matched.isEmpty()) {
            trace = JSON.createObjectNode();
            trace.put("source", "logs/backend-console.log");
            trace.put("matchedBy", rid.isBlank() ? "error-keyword" : "requestId");
            trace.put("rootError", cleanTraceText(redact(matched.get(0)), 500));
            ArrayNode chain = trace.putArray("chain");
            for (String line : matched) {
                if (chain.size() >= 20) break;
                chain.add(cleanTraceText(redact(line), 400));
            }
        }
        return new BackendResult(combined, trace);
    }

    private static void appendLimited(StringBuilder sb, String text, int max) {
        if (text == null || text.isBlank()) return;
        if (sb.length() >= max) return;
        int room = max - sb.length();
        if (text.length() + 1 > room) {
            sb.append(text, 0, Math.max(0, room - 1)).append("…");
        } else {
            sb.append(text).append('\n');
        }
    }

    private static boolean isGenericMessage(String msg) {
        if (msg == null || msg.isBlank()) return true;
        String s = msg.replaceAll("[：:，,。.\\s\\-（）()]+", "");
        if (s.length() <= 4) return true;
        return s.matches("(?i).*(发生未知异常|未知异常|系统异常|系统繁忙|内部错误|服务异常|操作失败|请求失败|处理失败|业务异常).*");
    }

    private static String cleanTraceText(String s, int max) {
        if (s == null) return "";
        String t = s.replaceAll("[\\p{Cntrl}&&[^\\n]]", " ").strip();
        return t.length() > max ? t.substring(0, max) + "…" : t;
    }

    private static List<String> stripAnsi(List<String> lines) {
        List<String> out = new ArrayList<>(lines.size());
        for (String line : lines) out.add(ANSI.matcher(line).replaceAll(""));
        return out;
    }

    // ---------------- 任务日志 ----------------

    private ArrayNode taskLogs(String message, JsonNode params) {
        ArrayNode out = JSON.createArrayNode();
        Path dir = home.resolve("task-logs");
        if (!Files.isDirectory(dir)) return out;
        Set<String> ids = new LinkedHashSet<>();
        String hay = (message == null ? "" : message) + "\n" + (params == null ? "" : params.toString());
        Matcher m = TASK_ID_PATTERN.matcher(hay);
        while (m.find() && ids.size() < 3) {
            String id = m.group(1) != null ? m.group(1) : m.group(2);
            if (id != null && !id.isBlank()) ids.add(id);
        }
        List<Path> candidates = new ArrayList<>();
        if (!ids.isEmpty()) {
            for (String id : ids) {
                try {
                    Path f = dir.resolve(id + ".log").normalize();
                    if (f.startsWith(dir.normalize()) && Files.isRegularFile(f)) candidates.add(f);
                } catch (Exception ignored) { }
            }
        }
        if (candidates.isEmpty()) {
            long cutoff = Instant.now().toEpochMilli() - 10 * 60_000L;
            try (Stream<Path> s = Files.list(dir)) {
                s.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".log"))
                        .filter(p -> {
                            try { return Files.getLastModifiedTime(p).toMillis() >= cutoff; } catch (Exception e) { return false; }
                        })
                        .sorted((a, b) -> {
                            try { return Long.compare(Files.getLastModifiedTime(b).toMillis(), Files.getLastModifiedTime(a).toMillis()); }
                            catch (Exception e) { return 0; }
                        })
                        .limit(2)
                        .forEach(candidates::add);
            } catch (Exception ignored) { }
        }
        for (Path f : candidates) {
            try {
                List<String> lines = stripAnsi(tailLines(f, 128 * 1024));
                if (lines.isEmpty()) continue;
                int errIdx = earliestTaskError(lines);
                String rootError = errIdx >= 0 ? cleanTraceText(redact(lines.get(errIdx).strip()), 400) : "";
                List<String> context = new ArrayList<>();
                if (errIdx >= 0) {
                    for (int i = Math.max(0, errIdx - 2); i <= Math.min(lines.size() - 1, errIdx + 4); i++) {
                        context.add(lines.get(i));
                    }
                }
                int tailFrom = Math.max(0, lines.size() - 30);
                List<String> tail = lines.subList(tailFrom, lines.size());
                StringBuilder sb = new StringBuilder();
                if (!context.isEmpty()) {
                    sb.append("[最上游错误日志]\n").append(String.join("\n", context)).append('\n');
                    if (tailFrom > errIdx + 4) sb.append("[最近日志]\n");
                }
                if (tailFrom > errIdx + 4 || context.isEmpty()) sb.append(String.join("\n", tail));
                String text = truncateTail(redact(sb.toString().strip()), 1500);
                ObjectNode o = out.addObject();
                o.put("source", "task-logs/" + f.getFileName());
                if (!rootError.isBlank()) o.put("rootError", rootError);
                o.put("text", text);
            } catch (Exception ignored) { }
        }
        return out;
    }

    private static int earliestTaskError(List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String stripped = line.strip();
            if (stripped.isEmpty()) continue;
            String upper = stripped.toUpperCase(Locale.ROOT);
            if (upper.contains("| ERROR") || upper.contains("| CRITICAL") || upper.startsWith("ERROR")
                    || upper.startsWith("TRACEBACK") || upper.contains("EXCEPTION")) {
                return i;
            }
            String lower = stripped.toLowerCase(Locale.ROOT);
            for (String kw : TASK_ERROR_KEYWORDS) {
                if (lower.contains(kw)) return i;
            }
        }
        return -1;
    }

    // ---------------- 读取/脱敏 ----------------

    private static List<String> tailLines(Path file, int maxBytes) {
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            long len = raf.length();
            int read = (int) Math.min(len, maxBytes);
            byte[] buf = new byte[read];
            raf.seek(len - read);
            raf.readFully(buf);
            String text = new String(buf, StandardCharsets.UTF_8).replace("\r\n", "\n");
            int nl = text.indexOf('\n');
            if (read < len && nl >= 0 && nl + 1 < text.length()) text = text.substring(nl + 1);
            List<String> lines = new ArrayList<>();
            for (String line : text.split("\n")) lines.add(line);
            return lines;
        } catch (Exception e) {
            return List.of();
        }
    }

    private static String truncateTail(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        return "…" + s.substring(s.length() - max);
    }

    static String redact(String text) {
        if (text == null) return "";
        String s = text.replaceAll("[\\p{Cntrl}&&[^\\n]]", " ");
        s = s.replaceAll("(?i)(Bearer\\s+)[A-Za-z0-9._\\-]{8,}", "$1***");
        s = s.replaceAll("(?i)(://[^:/@\\s]+):[^@/\\s]+@", "$1:***@");
        s = s.replaceAll("(?i)((?:password|passwd|pwd|token|api[_-]?key|access[_-]?key|secret|authorization|cookie|username)\\s*\"?\\s*[=:]\\s*\"?)[^\\s\",}]+", "$1***");
        s = s.replaceAll("<", "‹").replace(">", "›");
        return s;
    }
}
