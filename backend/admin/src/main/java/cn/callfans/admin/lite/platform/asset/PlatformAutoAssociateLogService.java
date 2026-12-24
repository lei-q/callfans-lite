package cn.callfans.admin.lite.platform.asset;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import cn.callfans.commons.utils.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Platform 关联中心「自动关联 / 正式启用」执行记录（对齐 platform 的 auto_associate_log）。
 * <p>记录是旁路能力：写入失败只打日志、返回 null，不影响前端关联流程。
 */
@Service
public class PlatformAutoAssociateLogService {
    private static final Logger log = LoggerFactory.getLogger(PlatformAutoAssociateLogService.class);
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final int MAX_LOG_LINES = 200;
    private static final int MAX_DEVICE_IPS_LENGTH = 2048;
    private static final String STATUS_SUCCESS = "SUCCESS";
    private static final String STATUS_PARTIAL = "PARTIAL";
    private static final String STATUS_FAILED = "FAILED";
    private static final String ACTION_AUTO = "AUTO_ASSOCIATE";
    private static final String ACTION_ENABLE = "OFFICIAL_ENABLE";

    private final JdbcTemplate jdbc;
    private final ObjectMapper om;

    public PlatformAutoAssociateLogService(JdbcTemplate jdbc, ObjectMapper om) {
        this.jdbc = jdbc;
        this.om = om;
    }

    public Long save(Map<String, Object> body) {
        return save(body, null);
    }

    /** 供后台任务线程写入审计日志：显式传入提交人快照（后台线程没有 SecurityContext）。 */
    public Long save(Map<String, Object> body, String operatorName) {
        String batchId = trim(body.get("batchId") == null ? null : String.valueOf(body.get("batchId")), 64);
        if (batchId == null) throw new PlatformAssetException("批次号不能为空");
        List<Map<String, Object>> details = maps(body.get("details"));
        List<Map<String, Object>> logs = maps(body.get("logs"));
        String failStage = trim(str(body.get("failStage")), 32);
        String failReason = trim(str(body.get("failReason")), 1024);
        String action = ACTION_ENABLE.equalsIgnoreCase(String.valueOf(body.getOrDefault("action", "")))
                ? ACTION_ENABLE : ACTION_AUTO;
        String status = resolveStatus(body, details, failStage, failReason);
        String ips = joinDeviceIps(details);
        String detailJson = details.isEmpty() ? null : json(details);
        String logJson = logs.isEmpty() ? null : json(truncateLogs(logs));
        Integer costMs = body.get("costMs") == null ? null : (int) num(body.get("costMs"));
        List<Long> existed = jdbc.queryForList(
                "SELECT id FROM auto_associate_log WHERE batch_id = ?", Long.class, batchId);
        if (!existed.isEmpty()) return existed.get(0);
        try {
            jdbc.update("INSERT INTO auto_associate_log(action, batch_id, status, fail_stage, fail_reason, "
                            + "device_count, bind_count, account_count, proxy_count, cost_ms, device_ips, "
                            + "detail_json, log_json, operator_name, create_time, update_time) "
                            + "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    action, batchId, status, failStage, failReason,
                    (int) num(body.get("deviceCount")), (int) num(body.get("bindCount")),
                    (int) num(body.get("accountCount")), (int) num(body.get("proxyCount")),
                    costMs, ips, detailJson, logJson,
                    operatorName != null && !operatorName.isBlank() ? trim(operatorName, 64) : currentUsername(),
                    LocalDateTime.now().format(TIME_FMT), LocalDateTime.now().format(TIME_FMT));
            Long id = jdbc.queryForObject("SELECT id FROM auto_associate_log WHERE batch_id = ?", Long.class, batchId);
            return id;
        } catch (Exception e) {
            // 并发/重试导致唯一键冲突：按幂等处理，返回已有记录
            try {
                List<Long> ids = jdbc.queryForList(
                        "SELECT id FROM auto_associate_log WHERE batch_id = ?", Long.class, batchId);
                if (!ids.isEmpty()) return ids.get(0);
            } catch (Exception ignore) {
                // fall through to log
            }
            log.error("写自动关联执行记录失败, batchId={}", batchId, e);
            return null;
        }
    }

    public Map<String, Object> page(Map<String, Object> body) {
        int current = Math.max(1, (int) num(body.get("current")));
        int size = Math.max(1, Math.min(200, body.get("size") == null ? 20 : (int) num(body.get("size"))));
        StringBuilder where = new StringBuilder(" WHERE deleted = 0");
        List<Object> args = new ArrayList<>();
        String status = trim(str(body.get("status")), 16);
        if (status != null) { where.append(" AND status = ?"); args.add(status); }
        String action = trim(str(body.get("action")), 32);
        if (action != null) { where.append(" AND action = ?"); args.add(action); }
        String startTime = trim(str(body.get("startTime")), 32);
        if (startTime != null) { where.append(" AND create_time >= ?"); args.add(startTime); }
        String endTime = trim(str(body.get("endTime")), 32);
        if (endTime != null) { where.append(" AND create_time <= ?"); args.add(endTime); }
        String keyword = trim(str(body.get("keyword")), 64);
        if (keyword != null) {
            where.append(" AND (device_ips LIKE ? OR operator_name LIKE ? OR batch_id LIKE ? OR fail_reason LIKE ?)");
            String like = "%" + keyword + "%";
            args.add(like); args.add(like); args.add(like); args.add(like);
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM auto_associate_log" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((current - 1) * size);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM auto_associate_log" + where + " ORDER BY create_time DESC, id DESC LIMIT ? OFFSET ?",
                pageArgs.toArray());
        List<Map<String, Object>> records = new ArrayList<>();
        for (Map<String, Object> row : rows) records.add(toVo(row, false));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("records", records);
        out.put("total", total == null ? 0 : total);
        out.put("current", current);
        out.put("size", size);
        return out;
    }

    public Map<String, Object> detail(long id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM auto_associate_log WHERE id = ? AND deleted = 0", id);
        if (rows.isEmpty()) throw new PlatformAssetException("执行记录不存在");
        return toVo(rows.get(0), true);
    }

    // ───────────────────────── 内部 ─────────────────────────

    private Map<String, Object> toVo(Map<String, Object> row, boolean withDetail) {
        Map<String, Object> vo = new LinkedHashMap<>();
        Object id = row.get("id");
        vo.put("id", id == null ? null : String.valueOf(id));
        vo.put("action", row.get("action"));
        vo.put("batchId", row.get("batch_id"));
        vo.put("status", row.get("status"));
        vo.put("failStage", row.get("fail_stage"));
        vo.put("failReason", row.get("fail_reason"));
        vo.put("deviceCount", intVal(row.get("device_count")));
        vo.put("bindCount", intVal(row.get("bind_count")));
        vo.put("accountCount", intVal(row.get("account_count")));
        vo.put("proxyCount", intVal(row.get("proxy_count")));
        vo.put("costMs", row.get("cost_ms") == null ? null : intVal(row.get("cost_ms")));
        vo.put("deviceIps", row.get("device_ips"));
        vo.put("operatorName", row.get("operator_name"));
        vo.put("createTime", row.get("create_time"));
        if (withDetail) {
            vo.put("details", parseList(row.get("detail_json")));
            vo.put("logs", parseList(row.get("log_json")));
        }
        return vo;
    }

    private String resolveStatus(Map<String, Object> body, List<Map<String, Object>> details,
                                 String failStage, String failReason) {
        boolean aborted = failReason != null || failStage != null;
        if (!details.isEmpty()) {
            long success = details.stream()
                    .filter(d -> d != null && STATUS_SUCCESS.equalsIgnoreCase(String.valueOf(d.get("status"))))
                    .count();
            if (success == 0) return STATUS_FAILED;
            return aborted || success < details.size() ? STATUS_PARTIAL : STATUS_SUCCESS;
        }
        String status = trim(str(body.get("status")), 16);
        if (status != null) {
            String upper = status.toUpperCase(Locale.ROOT);
            if (STATUS_SUCCESS.equals(upper) || STATUS_PARTIAL.equals(upper) || STATUS_FAILED.equals(upper)) {
                return upper;
            }
        }
        return aborted ? STATUS_FAILED : STATUS_SUCCESS;
    }

    private String joinDeviceIps(List<Map<String, Object>> details) {
        Set<String> ips = new LinkedHashSet<>();
        for (Map<String, Object> d : details) {
            if (d == null) continue;
            String ip = trim(str(d.get("deviceIp")), 128);
            if (ip != null) ips.add(ip);
        }
        String joined = String.join(",", ips);
        return joined.length() <= MAX_DEVICE_IPS_LENGTH ? joined : joined.substring(0, MAX_DEVICE_IPS_LENGTH);
    }

    private List<Map<String, Object>> truncateLogs(List<Map<String, Object>> logs) {
        if (logs.size() <= MAX_LOG_LINES) return logs;
        return new ArrayList<>(logs.subList(logs.size() - MAX_LOG_LINES, logs.size()));
    }

    private String json(Object value) {
        try {
            return om.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }

    private List<Map<String, Object>> parseList(Object raw) {
        if (raw == null || String.valueOf(raw).isBlank()) return new ArrayList<>();
        try {
            List<Map<String, Object>> parsed = om.readValue(String.valueOf(raw), new TypeReference<List<Map<String, Object>>>() {});
            return parsed == null ? new ArrayList<>() : parsed;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> maps(Object raw) {
        if (!(raw instanceof List<?> list)) return new ArrayList<>();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> m) out.add(new LinkedHashMap<>((Map<String, Object>) m));
            else if (item != null) out.add(om.convertValue(item, new TypeReference<LinkedHashMap<String, Object>>() {}));
        }
        return out;
    }

    private String currentUsername() {
        try {
            String name = SecurityUtils.getUsername();
            return trim(name, 64);
        } catch (Exception e) {
            return null;
        }
    }

    private static int intVal(Object v) {
        return (int) num(v);
    }

    private static long num(Object o) {
        if (o == null) return 0;
        try {
            return new java.math.BigDecimal(String.valueOf(o).trim()).longValue();
        } catch (Exception e) {
            return 0;
        }
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static String trim(String value, int maxLength) {
        if (value == null) return null;
        String v = value.trim();
        if (v.isEmpty()) return null;
        return v.length() <= maxLength ? v : v.substring(0, maxLength);
    }
}
