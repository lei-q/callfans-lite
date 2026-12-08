package cn.callfans.admin.lite.platform.notify;

import cn.callfans.commons.utils.SecurityUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 通知渠道 / 订阅规则 / 发送记录 / 应用凭证（本机 SQLite）。所有对外 VO 都不含 webhook、签名密钥、App Secret 明文或密文。 */
@Service
public class NotifyChannelService {
    private static final Pattern QUIET = Pattern.compile("^([01]\\d|2[0-3]):[0-5]\\d-([01]\\d|2[0-3]):[0-5]\\d$");

    private final JdbcTemplate jdbc;
    private final NotifySecretCipher cipher;

    public NotifyChannelService(JdbcTemplate jdbc, NotifySecretCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    // ---------------- 渠道 ----------------

    public List<Map<String, Object>> list(String scope) {
        String today = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) + " 00:00:00";
        StringBuilder sql = new StringBuilder("SELECT * FROM notify_channel WHERE deleted = 0");
        List<Object> args = new ArrayList<>();
        if (scope != null && !scope.isBlank()) { sql.append(" AND scope = ?"); args.add(scope); }
        sql.append(" ORDER BY id DESC");
        List<Map<String, Object>> rows = jdbc.queryForList(sql.toString(), args.toArray());
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) out.add(toVo(r, today));
        return out;
    }

    public Map<String, Object> detail(long id) {
        String today = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) + " 00:00:00";
        return toVo(require(id), today);
    }

    @Transactional(rollbackFor = Exception.class)
    public long save(ChannelSaveDTO dto, HttpServletRequest request) {
        String name = dto.name() == null ? "" : dto.name().trim();
        if (name.isEmpty()) throw bad("请输入渠道名称");
        if (name.length() > 64) throw bad("渠道名称最多 64 个字");
        String scope = dto.scope() == null || dto.scope().isBlank() ? "INTERNAL" : dto.scope();
        if (!"INTERNAL".equals(scope)) throw bad("Lite 本机只支持内部运营群（INTERNAL）");
        int status = dto.status() == null ? 1 : dto.status();
        if (status != 0 && status != 1) throw bad("启用状态只能是 0 或 1");
        String webhook = blankToNull(dto.webhookUrl());
        String secret = blankToNull(dto.signSecret());
        if (webhook != null) validateWebhook(webhook);
        if (secret != null && secret.length() > 64) throw bad("签名密钥最多 64 个字符");
        String operator = operator();

        if (dto.id() == null) {
            if (webhook == null) throw bad("请粘贴 Webhook 地址");
            String hash = NotifySecretCipher.hash(webhook);
            assertNoDuplicate(hash, null);
            org.springframework.jdbc.support.GeneratedKeyHolder keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
            try {
                jdbc.update(con -> {
                    java.sql.PreparedStatement ps = con.prepareStatement(
                            "INSERT INTO notify_channel (name, webhook_url, webhook_mask, webhook_hash, sign_secret, scope, status, creator_id, updator_id) VALUES (?,?,?,?,?,?,?,?,?)",
                            java.sql.Statement.RETURN_GENERATED_KEYS);
                    Object[] v = {name, cipher.encrypt(webhook), NotifySecretCipher.mask(webhook), hash,
                            secret == null ? null : cipher.encrypt(secret), scope, status, operator, operator};
                    for (int i = 0; i < v.length; i++) ps.setObject(i + 1, v[i]);
                    return ps;
                }, keys);
            } catch (DuplicateKeyException e) {
                throw new NotifyBizException(NotifyBizException.CONFLICT, "该群已配置过渠道，请换一个群");
            }
            // 不用 last_insert_rowid()（SQLite 专用）：用 JDBC 返回的自增键，MySQL / SQLite 都能用
            Number key = keys.getKey();
            Long id = key == null ? null : key.longValue();
            audit(id, "CREATE", "名称=" + name + "，状态=" + status, operator, request);
            return id;
        }

        long id = dto.id();
        require(id);
        List<String> sets = new ArrayList<>(List.of("name = ?", "status = ?", "updator_id = ?", "update_time = now()"));
        List<Object> args = new ArrayList<>(List.of(name, status, operator == null ? "" : operator));
        if (webhook != null) {
            String hash = NotifySecretCipher.hash(webhook);
            assertNoDuplicate(hash, id);
            sets.add("webhook_url = ?"); args.add(cipher.encrypt(webhook));
            sets.add("webhook_mask = ?"); args.add(NotifySecretCipher.mask(webhook));
            sets.add("webhook_hash = ?"); args.add(hash);
        }
        if (secret != null) { sets.add("sign_secret = ?"); args.add(cipher.encrypt(secret)); }
        args.add(id);
        try {
            jdbc.update("UPDATE notify_channel SET " + String.join(", ", sets) + " WHERE id = ? AND deleted = 0", args.toArray());
        } catch (DuplicateKeyException e) {
            throw new NotifyBizException(NotifyBizException.CONFLICT, "该群已配置过渠道，请换一个群");
        }
        audit(id, "UPDATE", "名称=" + name + "，状态=" + status + (webhook != null ? "，已覆盖 Webhook" : "") + (secret != null ? "，已覆盖签名密钥" : ""), operator, request);
        return id;
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(long id, HttpServletRequest request) {
        require(id);
        jdbc.update("UPDATE notify_channel SET deleted = 1, webhook_hash = NULL, update_time = now() WHERE id = ?", id);
        jdbc.update("UPDATE notify_rule SET deleted = 1 WHERE channel_id = ?", id);
        audit(id, "DELETE", null, operator(), request);
    }

    // ---------------- 规则 ----------------

    @Transactional(rollbackFor = Exception.class)
    public void saveRules(RuleBatchDTO dto, HttpServletRequest request) {
        if (dto.channelId() == null) throw bad("channelId 不能为空");
        require(dto.channelId());
        Set<String> codes = new LinkedHashSet<>();
        if (dto.eventCodes() != null) {
            for (String c : dto.eventCodes()) {
                if (NotifyEvent.ofCode(c).filter(e -> e != NotifyEvent.TEST).isEmpty()) throw bad("未知事件：" + c);
                codes.add(c);
            }
        }
        int throttle = dto.throttleSeconds() == null ? 300 : dto.throttleSeconds();
        if (throttle < 0 || throttle > 86400) throw bad("聚合窗口应在 0 ~ 86400 秒之间");
        String quiet = blankToNull(dto.quietHours());
        if (quiet != null && !QUIET.matcher(quiet).matches()) throw bad("静默时段格式应为 HH:mm-HH:mm，例如 23:00-08:00");
        String retry = dto.retryPolicy() == null || dto.retryPolicy().isBlank() ? "BACKOFF_3" : dto.retryPolicy();
        if (!"NONE".equals(retry) && !"BACKOFF_3".equals(retry)) throw bad("失败重试策略只能是 NONE 或 BACKOFF_3");
        String operator = operator();

        jdbc.update("UPDATE notify_channel SET throttle_seconds = ?, quiet_hours = ?, retry_policy = ?, updator_id = ?, update_time = now() WHERE id = ?",
                throttle, quiet, retry, operator == null ? "" : operator, dto.channelId());
        jdbc.update("DELETE FROM notify_rule WHERE channel_id = ?", dto.channelId());
        for (String c : codes) {
            jdbc.update("INSERT INTO notify_rule (channel_id, event_code, enabled, creator_id) VALUES (?,?,1,?)", dto.channelId(), c, operator);
        }
        audit(dto.channelId(), "UPDATE", "规则：订阅 " + codes.size() + " 个事件，聚合 " + throttle + "s，静默 " + (quiet == null ? "无" : quiet) + "，重试 " + retry, operator, request);
    }

    // ---------------- 发送记录 ----------------

    public Map<String, Object> pageLogs(LogQueryDTO q) {
        int current = q.current() == null ? 1 : q.current();
        int size = q.size() == null ? 20 : q.size();
        if (current < 1) throw bad("current 必须从 1 开始");
        if (size < 1 || size > 200) throw bad("size 范围 1 ~ 200");
        StringBuilder where = new StringBuilder(" WHERE l.deleted = 0");
        List<Object> args = new ArrayList<>();
        if (q.channelId() != null) { where.append(" AND l.channel_id = ?"); args.add(q.channelId()); }
        if (q.status() != null) { where.append(" AND l.status = ?"); args.add(q.status()); }
        if (q.eventCode() != null && !q.eventCode().isBlank()) { where.append(" AND l.event_code = ?"); args.add(q.eventCode()); }
        if (q.startTime() != null && !q.startTime().isBlank()) { where.append(" AND l.create_time >= ?"); args.add(q.startTime()); }
        if (q.endTime() != null && !q.endTime().isBlank()) { where.append(" AND l.create_time <= ?"); args.add(q.endTime()); }
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM notify_log l" + where, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(size);
        pageArgs.add((long) (current - 1) * size);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT l.*, c.name AS channel_name FROM notify_log l LEFT JOIN notify_channel c ON c.id = l.channel_id" + where
                        + " ORDER BY l.id DESC LIMIT ? OFFSET ?", pageArgs.toArray());
        List<Map<String, Object>> records = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("id", str(r.get("id")));
            v.put("eventId", r.get("event_id"));
            v.put("eventCode", r.get("event_code"));
            v.put("eventName", NotifyEvent.labelOf((String) r.get("event_code")));
            v.put("channelId", str(r.get("channel_id")));
            v.put("channelName", r.get("channel_name"));
            v.put("customerId", str(r.get("customer_id")));
            v.put("customerName", r.get("customer_name"));
            v.put("httpStatus", r.get("http_status"));
            v.put("respCode", r.get("resp_code"));
            v.put("respMsg", r.get("resp_msg"));
            v.put("retryCount", r.get("retry_count"));
            v.put("status", r.get("status"));
            v.put("costMs", r.get("cost_ms"));
            v.put("originLogId", str(r.get("origin_log_id")));
            v.put("createdAt", r.get("create_time"));
            records.add(v);
        }
        long t = total == null ? 0 : total;
        Map<String, Object> page = new LinkedHashMap<>();
        page.put("records", records);
        page.put("total", t);
        page.put("size", size);
        page.put("current", current);
        page.put("pages", (t + size - 1) / size);
        return page;
    }

    public List<Map<String, Object>> listEvents() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (NotifyEvent e : NotifyEvent.subscribable()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", e.code());
            m.put("name", e.label());
            m.put("level", e.level());
            m.put("description", e.description());
            List<Map<String, String>> fs = new ArrayList<>();
            for (NotifyEvent.Field f : e.fields()) fs.add(Map.of("label", f.label(), "key", f.key()));
            m.put("fields", fs);
            out.add(m);
        }
        return out;
    }

    // ---------------- 应用凭证 ----------------

    public Map<String, Object> getAppConfig() {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT app_id, app_secret FROM notify_app_config ORDER BY id LIMIT 1");
        Map<String, Object> vo = new LinkedHashMap<>();
        String appId = "";
        String secretMask = "";
        boolean has = false;
        if (!rows.isEmpty()) {
            appId = String.valueOf(rows.get(0).get("app_id"));
            String enc = String.valueOf(rows.get(0).get("app_secret"));
            has = !enc.isEmpty();
            if (has) {
                try { secretMask = NotifySecretCipher.maskSecret(cipher.decrypt(enc)); } catch (NotifyBizException e) { secretMask = "••••"; }
            }
        }
        vo.put("appId", appId);
        vo.put("hasAppSecret", has);
        vo.put("appSecretMask", secretMask);
        return vo;
    }

    @Transactional(rollbackFor = Exception.class)
    public void saveAppConfig(AppConfigDTO dto) {
        String appId = dto.appId() == null ? null : dto.appId().trim();
        String secret = blankToNull(dto.appSecret());
        if (appId != null && appId.length() > 64) throw bad("App ID 最多 64 个字符");
        if (secret != null && secret.length() > 128) throw bad("App Secret 最多 128 个字符");
        String operator = operator();
        Long id = jdbc.query("SELECT id FROM notify_app_config ORDER BY id LIMIT 1", rs -> rs.next() ? rs.getLong(1) : null);
        if (id == null) {
            jdbc.update("INSERT INTO notify_app_config (app_id, app_secret, updator_id) VALUES (?,?,?)",
                    appId == null ? "" : appId, secret == null ? "" : cipher.encrypt(secret), operator);
            return;
        }
        // appId 缺失 = 不改；app_secret 缺失 / 空 = 不改（只能覆盖，不能回显）
        if (appId != null) jdbc.update("UPDATE notify_app_config SET app_id = ?, update_time = now(), updator_id = ? WHERE id = ?", appId, operator, id);
        if (secret != null) jdbc.update("UPDATE notify_app_config SET app_secret = ?, update_time = now(), updator_id = ? WHERE id = ?", cipher.encrypt(secret), operator, id);
    }

    // ---------------- 内部 ----------------

    Map<String, Object> require(long id) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM notify_channel WHERE id = ? AND deleted = 0", id);
        if (rows.isEmpty()) throw new NotifyBizException(NotifyBizException.NOT_FOUND, "渠道不存在或已删除");
        return rows.get(0);
    }

    void audit(Long channelId, String action, String detail, String operator, HttpServletRequest request) {
        try {
            jdbc.update("INSERT INTO notify_channel_audit (channel_id, action, detail, operator_name, ip) VALUES (?,?,?,?,?)",
                    channelId, action, detail, operator, request == null ? null : request.getRemoteAddr());
        } catch (Exception ignore) {
            // 审计失败不影响主流程
        }
    }

    static String operator() {
        try { return SecurityUtils.getUsername(); } catch (Exception e) { return null; }
    }

    private Map<String, Object> toVo(Map<String, Object> r, String todayStart) {
        long id = ((Number) r.get("id")).longValue();
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", String.valueOf(id));
        v.put("name", r.get("name"));
        v.put("type", r.get("type"));
        v.put("webhookMask", r.get("webhook_mask"));
        v.put("hasSignSecret", r.get("sign_secret") != null && !String.valueOf(r.get("sign_secret")).isEmpty());
        v.put("scope", r.get("scope"));
        v.put("customerId", null);
        v.put("customerName", null);
        v.put("status", r.get("status"));
        v.put("eventCodes", jdbc.queryForList("SELECT event_code FROM notify_rule WHERE channel_id = ? AND deleted = 0 AND enabled = 1 ORDER BY id", String.class, id));
        v.put("throttleSeconds", r.get("throttle_seconds"));
        v.put("quietHours", r.get("quiet_hours"));
        v.put("retryPolicy", r.get("retry_policy"));
        Map<String, Object> stat = jdbc.queryForMap("SELECT COUNT(*) AS n, COALESCE(SUM(CASE WHEN status = 2 THEN 1 ELSE 0 END),0) AS fail, MAX(create_time) AS last_at FROM notify_log WHERE channel_id = ? AND deleted = 0 AND create_time >= ?", id, todayStart);
        long n = ((Number) stat.get("n")).longValue();
        long fail = ((Number) stat.get("fail")).longValue();
        v.put("todayCount", n);
        v.put("failRate", n == 0 ? 0.0 : Math.round(fail * 10000.0 / n) / 10000.0);
        v.put("lastSentAt", stat.get("last_at"));
        v.put("createTime", r.get("create_time"));
        v.put("creatorId", r.get("creator_id"));
        return v;
    }

    private void assertNoDuplicate(String hash, Long selfId) {
        Long n = selfId == null
                ? jdbc.queryForObject("SELECT COUNT(*) FROM notify_channel WHERE webhook_hash = ? AND deleted = 0", Long.class, hash)
                : jdbc.queryForObject("SELECT COUNT(*) FROM notify_channel WHERE webhook_hash = ? AND deleted = 0 AND id <> ?", Long.class, hash, selfId);
        if (n != null && n > 0) throw new NotifyBizException(NotifyBizException.CONFLICT, "该群已配置过渠道，请换一个群");
    }

    private static void validateWebhook(String url) {
        if (!url.startsWith(FeishuWebhookSender.WEBHOOK_PREFIX) || url.length() <= FeishuWebhookSender.WEBHOOK_PREFIX.length()
                || url.length() > 2048 || url.chars().anyMatch(Character::isWhitespace)) {
            throw bad("地址不像飞书机器人 Webhook，请检查（应以 " + FeishuWebhookSender.WEBHOOK_PREFIX + " 开头）");
        }
    }

    private static NotifyBizException bad(String msg) { return new NotifyBizException(NotifyBizException.BAD_PARAM, msg); }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    private static String str(Object o) { return o == null ? null : String.valueOf(o); }

    // ---------------- 请求体 ----------------

    public record ChannelSaveDTO(Long id, String name, String webhookUrl, String signSecret, String scope, Integer status) { }

    public record RuleBatchDTO(Long channelId, List<String> eventCodes, Integer throttleSeconds, String quietHours, String retryPolicy) { }

    public record LogQueryDTO(Integer current, Integer size, Long channelId, Integer status, String eventCode, String startTime, String endTime) { }

    public record AppConfigDTO(String appId, String appSecret) { }
}
