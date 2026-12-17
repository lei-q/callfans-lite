package cn.callfans.admin.lite.team;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 成员端「把主机资源拉到本机（分配到本机）」：
 * 成员连着主机时，从主机导出选中的社媒账号 / 代理 / 设备的完整记录，复制进本机库并绑定到当前本机用户
 * （账号写入 social_user_account，代理写入 social_user_network，设备写入 mobile_device_org）。
 * 同一主机同一资源用 lite_team_pulled 去重，重复拉取显示「已在本机」并跳过。
 * <p>
 * 拉到本机后：返回本机数据即可在本机看到并使用这些资源。复制账号时清掉主机设备/登录绑定（本机需重新绑设备再登录）。
 */
@Service
public class LiteTeamPullService {
    private static final Logger log = LoggerFactory.getLogger(LiteTeamPullService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Map<String, String> TABLE = Map.of(
            "account", "social_account",
            "proxy", "social_mobile_network",
            "device", "mobile_device"
    );

    private final JdbcTemplate jdbc;
    private final LiteTeamHostService hosts;
    private final Map<String, LinkedHashSet<String>> columnCache = new ConcurrentHashMap<>();

    public LiteTeamPullService(JdbcTemplate jdbc, LiteTeamHostService hosts) {
        this.jdbc = jdbc;
        this.hosts = hosts;
    }

    // ───────────────────────── 对外（本机接口） ─────────────────────────

    /** 列出当前启用主机上可拉到本机的资源（透传主机的 /team/pull/list）。 */
    public Map<String, Object> list(Long userId, String type, String keyword, int page, int size) {
        String t = normalizeType(type);
        LiteTeamHostService.Host host = requireHost(userId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", t);
        body.put("keyword", keyword == null ? "" : keyword);
        body.put("current", Math.max(1, page));
        body.put("size", size <= 0 ? 20 : Math.min(size, 100));
        JsonNode r = callHost(host, "/team/pull/list", body);
        Map<String, Object> out = new LinkedHashMap<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (JsonNode n : r.path("rows")) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", n.path("id").asLong());
            m.put("name", n.path("name").asText(""));
            m.put("detail", n.path("detail").asText(""));
            rows.add(m);
        }
        out.put("rows", rows);
        out.put("total", r.path("total").asLong(0));
        return out;
    }

    /** 把选中的主机资源拉到本机：从主机导出完整行 → 复制进本机库 → 绑定当前本机用户。 */
    public Map<String, Object> pull(Long userId, String type, List<Long> ids) {
        String t = normalizeType(type);
        if (ids == null || ids.isEmpty()) throw new IllegalArgumentException("请选择要拉到本机的资源");
        if (ids.size() > 200) throw new IllegalArgumentException("一次最多拉到本机 200 条");
        LiteTeamHostService.Host host = requireHost(userId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", t);
        body.put("ids", ids);
        JsonNode r = callHost(host, "/team/export", body);
        Map<String, Object> payload = JSON.convertValue(r, Map.class);
        return copy(userId, t, host.hostUrl(), payload);
    }

    // ───────────────────────── 复制逻辑（可单测） ─────────────────────────

    /** 把主机导出的资源行复制到本机库并绑定当前用户；payload = {rows, armServers, armNodes}。 */
    @SuppressWarnings("unchecked")
    Map<String, Object> copy(Long userId, String type, String hostUrl, Map<String, Object> payload) {
        String t = normalizeType(type);
        String table = TABLE.get(t);
        List<Map<String, Object>> rows = mapList(payload == null ? null : payload.get("rows"));
        List<Map<String, Object>> armServers = "device".equals(t) ? mapList(payload.get("armServers")) : List.of();
        List<Map<String, Object>> armNodes = "device".equals(t) ? mapList(payload.get("armNodes")) : List.of();

        Map<Long, Long> serverMap = new HashMap<>();
        Map<Long, Long> nodeMap = new HashMap<>();
        if ("device".equals(t)) {
            for (Map<String, Object> s : armServers) {
                Long hid = longOf(LiteTeamService.firstValue(s, "id"));
                if (hid != null) serverMap.put(hid, mapArmServer(userId, s));
            }
            for (Map<String, Object> n : armNodes) {
                Long hid = longOf(LiteTeamService.firstValue(n, "id"));
                if (hid != null) nodeMap.put(hid, mapArmNode(userId, n, serverMap));
            }
        }

        List<Map<String, Object>> items = new ArrayList<>();
        List<Map<String, Object>> failed = new ArrayList<>();
        int pulled = 0, skipped = 0;
        for (Map<String, Object> hr : rows) {
            Long hostId = longOf(LiteTeamService.firstValue(hr, "id"));
            if (hostId == null) continue;
            try {
                Long existing = findPulled(hostUrl, t, hostId);
                if (existing != null && rowExists(table, existing)) {
                    ensureBinding(userId, t, existing, lower(hr));
                    items.add(item(hostId, existing, "exists"));
                    skipped++;
                    continue;
                }
                Map<String, Object> row = lower(hr);
                if ("account".equals(t)) {
                    // 主机设备/登录绑定不属于本机：清掉，本机绑定本地设备后重新登录
                    putIfCol(table, row, "device_id", "-");
                    putIfCol(table, row, "device_ip", "-");
                    putIfCol(table, row, "device_idx", "-");
                    putIfCol(table, row, "device_aliases", null);
                    putIfCol(table, row, "device_port", null);
                    putIfCol(table, row, "arm_id", null);
                    putIfCol(table, row, "node_id", null);
                    putIfCol(table, row, "proxy_ip", null);
                    putIfCol(table, row, "job_id", null);
                    putIfCol(table, row, "failed_reason", null);
                    putIfCol(table, row, "login_status", "NOT_LOGIN");
                    putIfCol(table, row, "login_time", null);
                } else if ("device".equals(t)) {
                    Long ha = longOf(firstValueInsensitive(row, "arm_id"));
                    if (ha != null) {
                        Long mapped = serverMap.get(ha);
                        putIfCol(table, row, "arm_id", mapped != null ? mapped : ha);
                    }
                    Long hn = longOf(firstValueInsensitive(row, "node_id"));
                    if (hn != null) {
                        Long mapped = nodeMap.get(hn);
                        putIfCol(table, row, "node_id", mapped != null ? mapped : hn);
                    }
                }
                long localId = insertRow(table, row, userId);
                jdbc.update("DELETE FROM lite_team_pulled WHERE host_url = ? AND type = ? AND host_id = ?", hostUrl, t, hostId);
                jdbc.update("INSERT INTO lite_team_pulled (host_url, type, host_id, local_id, pulled_at) VALUES (?,?,?,?,?)",
                        hostUrl, t, hostId, localId, System.currentTimeMillis());
                ensureBinding(userId, t, localId, lower(hr));
                items.add(item(hostId, localId, "created"));
                pulled++;
            } catch (Exception e) {
                Map<String, Object> f = new LinkedHashMap<>();
                f.put("hostId", hostId);
                f.put("msg", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                failed.add(f);
                log.warn("拉取 {} #{} 失败：{}", t, hostId, f.get("msg"));
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("pulled", pulled);
        out.put("skipped", skipped);
        out.put("items", items);
        out.put("failed", failed);
        return out;
    }

    /** 本机缺 ARM 服务器时复制一份（或复用同地址的），返回本机 id。 */
    private long mapArmServer(Long userId, Map<String, Object> s) {
        Long hostId = longOf(LiteTeamService.firstValue(s, "id"));
        String address = str(LiteTeamService.firstValue(s, "address"));
        String name = str(LiteTeamService.firstValue(s, "arm_name"));
        if (hostId != null) {
            List<Map<String, Object>> local = jdbc.queryForList("SELECT id, address, arm_name FROM mobile_arm_server WHERE id = ?", hostId);
            if (!local.isEmpty()) {
                Map<String, Object> r = local.get(0);
                String la = str(LiteTeamService.firstValue(r, "address"));
                if ((!address.isEmpty() && address.equalsIgnoreCase(la)) || (address.isEmpty() && la.isEmpty())) {
                    return ((Number) LiteTeamService.firstValue(r, "id")).longValue();
                }
            }
        }
        if (!address.isEmpty()) {
            List<Long> same = jdbc.query("SELECT id FROM mobile_arm_server WHERE address = ? AND deleted = 0 ORDER BY id LIMIT 1",
                    (rs, i) -> rs.getLong(1), address);
            if (!same.isEmpty()) return same.get(0);
        } else if (!name.isEmpty()) {
            List<Long> same = jdbc.query("SELECT id FROM mobile_arm_server WHERE arm_name = ? AND address IS NULL AND deleted = 0 ORDER BY id LIMIT 1",
                    (rs, i) -> rs.getLong(1), name);
            if (!same.isEmpty()) return same.get(0);
        }
        return insertRow("mobile_arm_server", lower(s), userId);
    }

    /** 本机缺 ARM 节点时复制一份（或复用同地址的），返回本机 id；复制时把 arm_id 换成本机服务器 id。 */
    private long mapArmNode(Long userId, Map<String, Object> n, Map<Long, Long> serverMap) {
        Long hostId = longOf(LiteTeamService.firstValue(n, "id"));
        String addr = str(LiteTeamService.firstValue(n, "node_address"));
        if (hostId != null) {
            List<Map<String, Object>> local = jdbc.queryForList("SELECT id, node_address FROM mobile_arm_node WHERE id = ?", hostId);
            if (!local.isEmpty()) {
                String la = str(LiteTeamService.firstValue(local.get(0), "node_address"));
                if ((!addr.isEmpty() && addr.equalsIgnoreCase(la)) || (addr.isEmpty() && la.isEmpty())) {
                    return ((Number) LiteTeamService.firstValue(local.get(0), "id")).longValue();
                }
            }
        }
        if (!addr.isEmpty()) {
            List<Long> same = jdbc.query("SELECT id FROM mobile_arm_node WHERE node_address = ? AND deleted = 0 ORDER BY id LIMIT 1",
                    (rs, i) -> rs.getLong(1), addr);
            if (!same.isEmpty()) return same.get(0);
        }
        Map<String, Object> row = lower(n);
        Long ha = longOf(firstValueInsensitive(row, "arm_id"));
        if (ha != null) {
            Long mapped = serverMap.get(ha);
            if (mapped != null) row.put("arm_id", mapped);
        }
        return insertRow("mobile_arm_node", row, userId);
    }

    // ───────────────────────── 数据库工具 ─────────────────────────

    private LinkedHashSet<String> columns(String table) {
        return columnCache.computeIfAbsent(table, t -> {
            try {
                LinkedHashSet<String> cols = jdbc.execute((ConnectionCallback<LinkedHashSet<String>>) con -> {
                    LinkedHashSet<String> set = new LinkedHashSet<>();
                    try (PreparedStatement ps = con.prepareStatement("SELECT * FROM " + t + " WHERE 1=0");
                         ResultSet rs = ps.executeQuery()) {
                        ResultSetMetaData md = rs.getMetaData();
                        for (int i = 1; i <= md.getColumnCount(); i++) set.add(md.getColumnLabel(i).toLowerCase(Locale.ROOT));
                    }
                    return set;
                });
                return cols == null ? new LinkedHashSet<>() : cols;
            } catch (Exception e) {
                throw new IllegalStateException("读取本机表结构失败：" + table);
            }
        });
    }

    private void putIfCol(String table, Map<String, Object> row, String col, Object value) {
        if (columns(table).contains(col)) row.put(col, value);
    }

    /** 插入一行（去掉主键自增，creator/updator 记为当前本机用户，deleted=0），返回新 id。 */
    private long insertRow(String table, Map<String, Object> hostRow, Long userId) {
        Map<String, Object> hv = lower(hostRow);
        List<String> useCols = new ArrayList<>();
        List<Object> vals = new ArrayList<>();
        for (String col : columns(table)) {
            if ("id".equals(col)) continue;
            if ("creator_id".equals(col) || "updator_id".equals(col)) {
                // 有些表该列允许 NULL：能填就填成本机用户
                useCols.add(col); vals.add(String.valueOf(userId));
                continue;
            }
            if ("deleted".equals(col)) { useCols.add(col); vals.add(0); continue; }
            if (!hv.containsKey(col)) continue;
            useCols.add(col);
            vals.add(hv.get(col));
        }
        if (useCols.isEmpty()) throw new IllegalStateException("本机表没有可写入的列：" + table);
        String sql = "INSERT INTO " + table + " (" + String.join(", ", useCols) + ") VALUES ("
                + String.join(", ", Collections.nCopies(useCols.size(), "?")) + ")";
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < vals.size(); i++) ps.setObject(i + 1, vals.get(i));
            return ps;
        }, keys);
        Number key = keys.getKey();
        long id = key == null ? -1 : key.longValue();
        if (id <= 0) {
            // 某些驱动拿不到自增键：退回取该表当前最大 id（本机单写者，够用）
            Number max = jdbc.queryForObject("SELECT MAX(id) FROM " + table, Number.class);
            id = max == null ? -1 : max.longValue();
        }
        if (id <= 0) throw new IllegalStateException("写入 " + table + " 后没有拿到 id");
        return id;
    }

    private void ensureBinding(Long userId, String type, long localId, Map<String, Object> hostRow) {
        List<Map<String, Object>> users = jdbc.queryForList("SELECT user_name, nick_name FROM sys_user WHERE user_id = ?", userId);
        String userName = users.isEmpty() ? "" : str(LiteTeamService.firstValue(users.get(0), "user_name"));
        String nickName = users.isEmpty() ? "" : str(LiteTeamService.firstValue(users.get(0), "nick_name"));
        String now = LocalDateTime.now().format(TS);
        String uid = String.valueOf(userId);
        switch (type) {
            case "account" -> {
                Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM social_user_account WHERE user_id = ? AND account_id = ? AND deleted = 0",
                        Integer.class, userId, localId);
                if (n != null && n > 0) return;
                String accountName = firstNonBlank(LiteTeamService.firstValue(hostRow, "nick_name"), LiteTeamService.firstValue(hostRow, "app_account"));
                String appId = str(LiteTeamService.firstValue(hostRow, "app_id"));
                jdbc.update("INSERT INTO social_user_account (user_id, user_name, nick_name, account_id, account_name, app_id, version, create_time, update_time, creator_id, updator_id, deleted, dept_id) "
                                + "VALUES (?,?,?,?,?,?,0,?,?,?,?,0,100)",
                        userId, userName, nickName, localId, accountName, appId, now, now, uid, uid);
            }
            case "proxy" -> {
                Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM social_user_network WHERE user_id = ? AND network_id = ? AND deleted = 0",
                        Integer.class, userId, localId);
                if (n != null && n > 0) return;
                jdbc.update("INSERT INTO social_user_network (user_id, user_name, nick_name, network_id, version, create_time, update_time, creator_id, updator_id, deleted, dept_id) "
                                + "VALUES (?,?,?,?,0,?,?,?,?,0,100)",
                        userId, userName, nickName, localId, now, now, uid, uid);
            }
            case "device" -> {
                Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM mobile_device_org WHERE user_id = ? AND device_id = ?",
                        Integer.class, uid, localId);
                if (n != null && n > 0) return;
                jdbc.update("INSERT INTO mobile_device_org (user_id, device_id, create_time, is_has_all, creator_id, updator_id, update_time, version, dept_id) "
                                + "VALUES (?,?,?,0,?,?,?,0,0)",
                        uid, localId, now, uid, uid, LocalDate.now().toString());
            }
            default -> { }
        }
    }

    private Long findPulled(String hostUrl, String type, long hostId) {
        List<Long> ids = jdbc.query("SELECT local_id FROM lite_team_pulled WHERE host_url = ? AND type = ? AND host_id = ?",
                (rs, i) -> rs.getLong(1), hostUrl, type, hostId);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private boolean rowExists(String table, long id) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE id = ? AND deleted = 0", Integer.class, id);
        return n != null && n > 0;
    }

    // ───────────────────────── 主机调用 ─────────────────────────

    private LiteTeamHostService.Host requireHost(Long userId) {
        LiteTeamHostService.Host h = hosts.activeFor(userId);
        if (h == null) throw new IllegalArgumentException("当前没有启用主机：请先在「团队共享 → 加入的主机」里切换到要拉取资源的主机");
        return h;
    }

    private JsonNode callHost(LiteTeamHostService.Host host, String path, Map<String, Object> body) {
        try {
            String payload = JSON.writeValueAsString(body);
            HttpRequest req = HttpRequest.newBuilder(URI.create(host.hostUrl() + path))
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/json;charset=UTF-8")
                    .header("X-Team-Token", host.memberToken())
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();
            HttpResponse<String> r = hosts.client(host.fingerprint()).send(req, HttpResponse.BodyHandlers.ofString());
            JsonNode node = r.body() == null || r.body().isBlank() ? null : JSON.readTree(r.body());
            if (r.statusCode() == 200 && node != null) return node;
            String msg = node == null ? "" : node.path("msg").asText("");
            if (r.statusCode() == 401) throw new IllegalArgumentException(msg.isEmpty() ? "成员身份已失效或已被移除，请让主机重新邀请" : msg);
            if (r.statusCode() == 400 || r.statusCode() == 403 || r.statusCode() == 404 || r.statusCode() == 409)
                throw new IllegalArgumentException(msg.isEmpty() ? "主机拒绝了请求（HTTP " + r.statusCode() + "）" : msg);
            throw new IllegalStateException("主机处理失败（HTTP " + r.statusCode() + "）");
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new IllegalStateException("主机不可达或连接已断开，请确认主机 Lite 正在运行且在同一局域网");
        }
    }

    // ───────────────────────── 小工具 ─────────────────────────

    static String normalizeType(String type) {
        String t = type == null ? "" : type.trim();
        if (!TABLE.containsKey(t)) throw new IllegalArgumentException("不支持的资源类型：" + type + "（可选：account / proxy / device）");
        return t;
    }

    private static Map<String, Object> item(long hostId, long localId, String status) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("hostId", hostId);
        m.put("localId", localId);
        m.put("status", status);
        return m;
    }

    private static Map<String, Object> lower(Map<String, Object> m) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (m != null) for (Map.Entry<String, Object> e : m.entrySet()) out.put(e.getKey() == null ? "" : e.getKey().toLowerCase(Locale.ROOT), e.getValue());
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> mapList(Object o) {
        if (!(o instanceof List<?> l)) return List.of();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object x : l) if (x instanceof Map<?, ?> m) out.add((Map<String, Object>) m);
        return out;
    }

    private static Object firstValueInsensitive(Map<String, Object> row, String key) {
        Object v = LiteTeamService.firstValue(row, key);
        if (v != null) return v;
        for (Map.Entry<String, Object> e : row.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(key)) return e.getValue();
        }
        return null;
    }

    private static Long longOf(Object o) {
        if (o instanceof Number n) return n.longValue();
        if (o instanceof String s && !s.isBlank()) {
            try { return Long.parseLong(s.trim()); } catch (NumberFormatException ignored) { }
        }
        return null;
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }

    private static String firstNonBlank(Object... vals) {
        for (Object v : vals) { String s = str(v).trim(); if (!s.isEmpty()) return s; }
        return "";
    }
}
