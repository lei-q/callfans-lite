package cn.callfans.admin.lite.team;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.*;

/**
 * 主机侧团队数据：团队（每台 Lite 一个）、一次性邀请码、成员与成员令牌。
 * 邀请码与成员令牌都只存 SHA-256（明文只在生成时返回一次）；所有时间用 epoch 毫秒。
 */
@Service
public class LiteTeamService {
    private static final Logger log = LoggerFactory.getLogger(LiteTeamService.class);
    static final long DEFAULT_INVITE_HOURS = 24;
    static final long MAX_INVITE_HOURS = 168;
    /** 成员最近活跃时间最多每 60 秒写一次库，避免每个转发请求都写 SQLite。 */
    private static final long SEEN_THROTTLE_MS = 60_000L;

    public record Team(long id, String name, long ownerUserId, String permission, String status, long createdAt) { }

    public record InviteResult(String code, String invite, long expiresAt, String permission, List<String> urls) { }

    public record JoinResult(long memberId, long teamId, String teamName, String token, String permission) { }

    public record Member(long id, long teamId, String name, String username, String realm, String permission, String status, long joinedAt, Long lastSeenAt) { }

    private final JdbcTemplate jdbc;
    private final LiteTeamServer server;

    public LiteTeamService(JdbcTemplate jdbc, LiteTeamServer server) {
        this.jdbc = jdbc;
        this.server = server;
    }

    /** 本机的团队（没有返回 null）。 */
    public Team team() {
        try {
            List<Team> rows = jdbc.query(
                    "SELECT id, name, owner_user_id, permission, status, created_at FROM lite_team WHERE status = 'active' ORDER BY id LIMIT 1",
                    (rs, i) -> new Team(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getString(4), rs.getString(5), rs.getLong(6)));
            return rows.isEmpty() ? null : rows.get(0);
        } catch (Exception e) {
            return null;   // 迁移还没跑完 / 表不存在
        }
    }

    /** 创建或修改团队：没有就建，有就改名称和默认权限（同时更新现有在职成员的权限）。 */
    public Team save(String name, String permission, long userId) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty()) n = "我的团队";
        if (n.length() > 60) n = n.substring(0, 60);
        String perm = LiteTeamRules.normalizePermission(permission);
        Team t = team();
        long now = System.currentTimeMillis();
        if (t == null) {
            jdbc.update("INSERT INTO lite_team (name, owner_user_id, permission, status, created_at) VALUES (?,?,?, 'active', ?)",
                    n, userId, perm, now);
        } else {
            jdbc.update("UPDATE lite_team SET name = ?, permission = ? WHERE id = ?", n, perm, t.id());
            jdbc.update("UPDATE lite_team_member SET permission = ? WHERE team_id = ? AND status = 'active'", perm, t.id());
        }
        return team();
    }

    /** 生成一次性邀请串：打开局域网团队端口，返回给主机用户复制/扫码。 */
    public InviteResult createInvite(long userId, String permission, Long hours) throws IOException {
        Team t = team();
        if (t == null) throw new IllegalStateException("请先创建团队");
        server.enable();
        long h = hours == null || hours <= 0 ? DEFAULT_INVITE_HOURS : Math.min(hours, MAX_INVITE_HOURS);
        long now = System.currentTimeMillis();
        long exp = now + h * 3600_000L;
        String perm = permission == null || permission.isBlank() ? t.permission() : LiteTeamRules.normalizePermission(permission);
        String code = LiteTeamCodec.randomCode(8);
        jdbc.update("INSERT INTO lite_team_invite (team_id, code_hash, permission, expires_at, created_by, created_at) VALUES (?,?,?,?,?,?)",
                t.id(), LiteTeamCodec.sha256Hex(code), perm, exp, userId, now);
        String invite = LiteTeamCodec.encode(new LiteTeamCodec.Invite(t.name(), code, server.urls(), server.fingerprint()));
        return new InviteResult(code, invite, exp, perm, server.urls());
    }

    /**
     * 成员加入：校验邀请码（存在、未使用、未过期、团队启用）→ 一次性消费 → 发成员令牌。
     * 校验失败抛 {@link IllegalArgumentException}，消息直接给用户看。
     */
    public JoinResult join(String code, String name, String username, String realm, String ip) {
        if (code == null || code.isBlank()) throw new IllegalArgumentException("缺少邀请码");
        String hash = LiteTeamCodec.sha256Hex(code.trim());
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT i.id, i.team_id, i.permission, i.expires_at, i.used_at, t.name AS team_name "
                        + "FROM lite_team_invite i JOIN lite_team t ON t.id = i.team_id "
                        + "WHERE i.code_hash = ? AND t.status = 'active' ORDER BY i.id DESC LIMIT 1", hash);
        if (rows.isEmpty()) throw new IllegalArgumentException("邀请码无效，请让主机重新生成");
        Map<String, Object> row = rows.get(0);
        long now = System.currentTimeMillis();
        if (row.get("used_at") != null) throw new IllegalArgumentException("邀请码已被使用，请让主机重新生成");
        long exp = ((Number) row.get("expires_at")).longValue();
        if (exp < now) throw new IllegalArgumentException("邀请码已过期，请让主机重新生成");
        long inviteId = ((Number) row.get("id")).longValue();
        long teamId = ((Number) row.get("team_id")).longValue();
        String perm = LiteTeamRules.normalizePermission(String.valueOf(row.get("permission")));
        String token = LiteTeamCodec.randomToken();
        // 原子消费：只有把 used_at 从 NULL 改成非 NULL 的那个请求算数
        int used = jdbc.update("UPDATE lite_team_invite SET used_at = ? WHERE id = ? AND used_at IS NULL", now, inviteId);
        if (used != 1) throw new IllegalArgumentException("邀请码已被使用，请让主机重新生成");
        String safeName = trim(name, 60);
        String safeUser = trim(username, 60);
        String safeRealm = trim(realm, 16);
        String safeIp = trim(ip, 64);
        jdbc.update("INSERT INTO lite_team_member (team_id, name, username, realm, permission, token_hash, status, client_ip, joined_at, last_seen_at) "
                        + "VALUES (?,?,?,?,?,?, 'active', ?, ?, ?)",
                teamId, safeName, safeUser, safeRealm, perm, LiteTeamCodec.sha256Hex(token), safeIp, now, now);
        Long memberId = jdbc.queryForObject("SELECT id FROM lite_team_member WHERE token_hash = ?", Long.class, LiteTeamCodec.sha256Hex(token));
        jdbc.update("UPDATE lite_team_invite SET used_by = ? WHERE id = ?", memberId, inviteId);
        String teamName = String.valueOf(row.get("team_name"));
        log.info("团队「{}」新增成员 {}（user_id={}，权限={}，来自 {}）", teamName, memberId, safeUser, perm, safeIp);
        return new JoinResult(memberId == null ? 0 : memberId, teamId, teamName, token, perm);
    }

    /** 校验成员令牌；无效 / 已吊销返回 null。顺带节流更新最近活跃时间。 */
    public Member authenticate(String token) {
        if (token == null || token.length() < 20 || token.length() > 200) return null;
        String hash = LiteTeamCodec.sha256Hex(token);
        List<Member> rows = jdbc.query(
                "SELECT id, team_id, name, username, realm, permission, status, joined_at, last_seen_at "
                        + "FROM lite_team_member WHERE token_hash = ? AND status = 'active' LIMIT 1",
                (rs, i) -> new Member(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getString(6), rs.getString(7), rs.getLong(8), rs.getObject(9) == null ? null : ((Number) rs.getObject(9)).longValue()),
                hash);
        if (rows.isEmpty()) return null;
        Member m = rows.get(0);
        long now = System.currentTimeMillis();
        if (m.lastSeenAt() == null || now - m.lastSeenAt() > SEEN_THROTTLE_MS) {
            jdbc.update("UPDATE lite_team_member SET last_seen_at = ? WHERE id = ?", now, m.id());
        }
        return m;
    }

    /** 主机查看成员列表（不含令牌）。 */
    public List<Map<String, Object>> members() {
        Team t = team();
        List<Map<String, Object>> out = new ArrayList<>();
        if (t == null) return out;
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT id, name, username, realm, permission, status, client_ip, joined_at, last_seen_at "
                        + "FROM lite_team_member WHERE team_id = ? ORDER BY id DESC", t.id())) {
            Map<String, Object> m = new LinkedHashMap<>(r);
            out.add(m);
        }
        return out;
    }

    /** 吊销成员：令牌立即失效。 */
    public boolean revoke(long memberId) {
        int n = jdbc.update("UPDATE lite_team_member SET status = 'revoked' WHERE id = ? AND status = 'active'", memberId);
        return n > 0;
    }

    /** 成员主动退出团队。 */
    public boolean leave(String token) {
        if (token == null || token.isBlank()) return false;
        int n = jdbc.update("UPDATE lite_team_member SET status = 'left' WHERE token_hash = ? AND status = 'active'",
                LiteTeamCodec.sha256Hex(token));
        return n > 0;
    }

    public void disableServer() {
        server.disable();
    }

    // ───────────────────────── 成员把主机资源拉到本机：列表与导出 ─────────────────────────

    /** 可拉到本机的资源类型 → 主机表名。 */
    private static final Map<String, String> EXPORT_TABLES = Map.of(
            "account", "social_account",
            "proxy", "social_mobile_network",
            "device", "mobile_device"
    );

    private static String exportTable(String type) {
        String t = type == null ? "" : type.trim();
        String table = EXPORT_TABLES.get(t);
        if (table == null) throw new IllegalArgumentException("不支持的资源类型：" + type + "（可选：account / proxy / device）");
        return table;
    }

    /** 主机侧「可拉到本机的资源」下拉列表（id + 名称 + 摘要），供成员端勾选。 */
    public Map<String, Object> listExportable(String type, String keyword, int page, int size) {
        String t = type == null ? "" : type.trim();
        exportTable(t);
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.length() > 100) kw = kw.substring(0, 100);
        int p = Math.max(1, page), sz = Math.max(1, Math.min(size <= 0 ? 20 : size, 100));
        String like = "%" + kw + "%";
        String from, cols, order;
        switch (t) {
            case "account" -> {
                from = " FROM social_account WHERE deleted = 0 AND (? = '' OR nick_name LIKE ? OR app_account LIKE ? OR app_name LIKE ?)";
                cols = "id, nick_name, app_account, app_name, login_status, device_ip, remark";
                order = " ORDER BY id DESC LIMIT ? OFFSET ?";
            }
            case "proxy" -> {
                from = " FROM social_mobile_network WHERE deleted = 0 AND (? = '' OR ip LIKE ? OR area LIKE ? OR remark LIKE ?)";
                cols = "id, ip, area, network_status, proxy_ip, proxy_port, remark";
                order = " ORDER BY id DESC LIMIT ? OFFSET ?";
            }
            default -> {
                from = " FROM mobile_device WHERE deleted = 0 AND (? = '' OR device_name LIKE ? OR device_ip LIKE ? OR remark LIKE ?)";
                cols = "id, device_name, device_ip, device_port, device_category, brand, model, remark";
                order = " ORDER BY id DESC LIMIT ? OFFSET ?";
            }
        }
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + from, Long.class, kw, like, like, like);
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT " + cols + from + order, kw, like, like, like, sz, (p - 1) * sz);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", ((Number) firstValue(r, "id")).longValue());
            m.put("name", exportName(t, r));
            m.put("detail", exportDetail(t, r));
            out.add(m);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("rows", out);
        res.put("total", total == null ? 0 : total);
        return res;
    }

    private static String exportName(String type, Map<String, Object> r) {
        Object id = firstValue(r, "id");
        String name;
        if ("account".equals(type)) name = firstNonBlank(firstValue(r, "nick_name"), firstValue(r, "app_account"));
        else if ("proxy".equals(type)) name = firstNonBlank(firstValue(r, "ip"));
        else name = firstNonBlank(firstValue(r, "device_name"), firstValue(r, "device_ip"));
        if (name.isEmpty()) name = ("account".equals(type) ? "账号 #" : "proxy".equals(type) ? "代理 #" : "设备 #") + id;
        return name;
    }

    private static String exportDetail(String type, Map<String, Object> r) {
        List<String> parts = new ArrayList<>();
        if ("account".equals(type)) {
            addPart(parts, firstValue(r, "app_name"));
            addPart(parts, firstValue(r, "app_account"));
            addPart(parts, firstValue(r, "login_status"));
            String ip = str(firstValue(r, "device_ip"));
            if (!ip.isEmpty() && !"-".equals(ip) && !"UNUSE".equals(ip)) addPart(parts, ip);
            addPart(parts, firstValue(r, "remark"));
        } else if ("proxy".equals(type)) {
            addPart(parts, firstValue(r, "area"));
            addPart(parts, firstValue(r, "network_status"));
            String pip = str(firstValue(r, "proxy_ip"));
            String pport = str(firstValue(r, "proxy_port"));
            if (!pip.isEmpty()) addPart(parts, pport.isEmpty() ? pip : pip + ":" + pport);
            addPart(parts, firstValue(r, "remark"));
        } else {
            String ip = str(firstValue(r, "device_ip"));
            String port = str(firstValue(r, "device_port"));
            if (!ip.isEmpty()) addPart(parts, port.isEmpty() ? ip : ip + ":" + port);
            addPart(parts, firstValue(r, "device_category"));
            String brand = str(firstValue(r, "brand"));
            if (!brand.isEmpty()) addPart(parts, (brand + " " + str(firstValue(r, "model"))).trim());
            addPart(parts, firstValue(r, "remark"));
        }
        return String.join(" · ", parts);
    }

    private static void addPart(List<String> parts, Object v) {
        String s = str(v).trim();
        if (!s.isEmpty()) parts.add(s);
    }

    private static String firstNonBlank(Object... vals) {
        for (Object v : vals) { String s = str(v).trim(); if (!s.isEmpty()) return s; }
        return "";
    }

    /**
     * 导出要拉到成员本机的资源完整行（只导出未删除、确实存在的行）。
     * 设备额外带出它引用的 ARM 服务器 / 节点行，成员端据此在本地补齐引用，避免复制后设备列表查不到。
     */
    public Map<String, Object> exportRows(String type, List<Long> ids) {
        String t = type == null ? "" : type.trim();
        String table = exportTable(t);
        if (ids == null || ids.isEmpty()) throw new IllegalArgumentException("请选择要拉到本机的资源");
        if (ids.size() > 200) throw new IllegalArgumentException("一次最多拉到本机 200 条");
        List<Long> clean = new ArrayList<>(new LinkedHashSet<>(ids));
        String ph = String.join(",", Collections.nCopies(clean.size(), "?"));
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM " + table + " WHERE id IN (" + ph + ") AND deleted = 0", clean.toArray());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("rows", rows);
        if ("device".equals(t)) {
            Set<Long> armIds = new LinkedHashSet<>(), nodeIds = new LinkedHashSet<>();
            for (Map<String, Object> r : rows) {
                Object a = firstValue(r, "arm_id"), n = firstValue(r, "node_id");
                if (a instanceof Number an) armIds.add(an.longValue());
                if (n instanceof Number nn) nodeIds.add(nn.longValue());
            }
            List<Map<String, Object>> nodes = new ArrayList<>();
            if (!nodeIds.isEmpty()) {
                nodes = jdbc.queryForList("SELECT * FROM mobile_arm_node WHERE id IN (" + String.join(",", Collections.nCopies(nodeIds.size(), "?")) + ")", nodeIds.toArray());
                for (Map<String, Object> n : nodes) {
                    Object a = firstValue(n, "arm_id");
                    if (a instanceof Number an) armIds.add(an.longValue());
                }
            }
            List<Map<String, Object>> servers = new ArrayList<>();
            if (!armIds.isEmpty()) {
                servers = jdbc.queryForList("SELECT * FROM mobile_arm_server WHERE id IN (" + String.join(",", Collections.nCopies(armIds.size(), "?")) + ")", armIds.toArray());
            }
            res.put("armServers", servers);
            res.put("armNodes", nodes);
        }
        return res;
    }

    /** 查询结果里按列名找值（不同数据库大小写可能不同） */
    static Object firstValue(Map<String, Object> row, String key) {
        if (row == null) return null;
        if (row.containsKey(key)) return row.get(key);
        for (Map.Entry<String, Object> e : row.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(key)) return e.getValue();
        }
        return null;
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }

    private static String trim(String s, int max) {
        if (s == null) return null;
        String v = s.trim();
        if (v.length() > max) v = v.substring(0, max);
        return v.isEmpty() ? null : v;
    }
}
