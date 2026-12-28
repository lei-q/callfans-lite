package cn.callfans.admin.lite;

import cn.callfans.framework.local.LocalMenuService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 企业管理员给本企业成员分配菜单：代理 OneCloud 租户成员权限外部接口。
 * <ul>
 *   <li>GET  /api/v1/workspace/users：企业成员列表（平台没有再暴露 /external/tenants/{tenantId}/members，404 时兼容回退）</li>
 *   <li>GET  /api/v1/external/tenants/{tenantId}/permissions：租户可用权限目录</li>
 *   <li>GET  /api/v1/workspace/users/{memberRef}/permissions：成员当前直接绑定权限（返回 {userId, candidates, selected}）</li>
 *   <li>PUT  /api/v1/external/tenants/{tenantId}/members/{memberRef}/permissions：全量替换成员直接绑定权限</li>
 * </ul>
 * 接口文档返回字段可能随平台版本略有差异，这里对成员/目录/selected 的常见字段名做兼容解析，并记录字段名便于对账。
 */
@Service
public class LiteEnterpriseMembersService {
    private static final Logger log = LoggerFactory.getLogger(LiteEnterpriseMembersService.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final JdbcTemplate jdbc;
    private final LiteCloudTokens tokens;
    private final LocalMenuService menus;
    private final LiteEnterpriseAccess access;
    private final String apiBase;
    private final AtomicBoolean loggedMemberShape = new AtomicBoolean(false);

    public LiteEnterpriseMembersService(JdbcTemplate jdbc, LiteCloudTokens tokens, LocalMenuService menus,
                                        LiteEnterpriseAccess access,
                                        @Value("${callfans.lite.cloud.business.api-base:https://console.callfansai.com/api/v1}") String apiBase) {
        this.jdbc = jdbc;
        this.tokens = tokens;
        this.menus = menus;
        this.access = access;
        this.apiBase = apiBase == null ? "" : apiBase.replaceAll("/+$", "");
    }

    // ───────────────────────── 对外方法 ─────────────────────────

    public Map<String, Object> members(long localUserId) {
        String tenantId = access.tenantId(localUserId);
        JsonNode root;
        try {
            // 生产平台成员目录实际路径是 /workspace/users（返回数组）；旧的 external 成员列表路径 404 时回退
            root = call("GET", "/workspace/users", null);
        } catch (LiteEnterpriseException e) {
            if (e.getStatus() != 404) throw e;
            root = call("GET", "/external/tenants/" + seg(tenantId) + "/members", null);
        }
        JsonNode arr = arrayFrom(root, "members", "records", "list", "items");
        Map<String, Object> current = access.businessIdentity(localUserId);
        String currentSub = current == null || current.get("sub") == null ? "" : String.valueOf(current.get("sub")).trim();
        String currentUserName = current == null || current.get("username") == null ? "" : String.valueOf(current.get("username")).trim();

        List<Map<String, Object>> list = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (arr != null) {
            for (JsonNode n : arr) {
                if (n == null || !n.isObject()) continue;
                Map<String, Object> m = normalizeMember(n, currentSub, currentUserName);
                if (m == null) continue;
                String ref = String.valueOf(m.get("memberRef"));
                if (!seen.add(ref)) continue;
                list.add(m);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tenantId", tenantId);
        out.put("members", list);
        return out;
    }

    public Map<String, Object> catalog(long localUserId) {
        String tenantId = access.tenantId(localUserId);
        JsonNode root = call("GET", "/external/tenants/" + seg(tenantId) + "/permissions", null);
        List<Map<String, Object>> groups = parseCatalogGroups(root);
        Map<Long, Map<String, Object>> menuDefs = new LinkedHashMap<>();
        for (Map<String, Object> g : groups) {
            Object perms = g.get("permissions");
            if (!(perms instanceof List<?> list)) continue;
            for (Object item : list) {
                if (!(item instanceof Map<?, ?> raw)) continue;
                @SuppressWarnings("unchecked")
                Map<String, Object> p = (Map<String, Object>) raw;
                String code = p.get("code") == null ? "" : String.valueOf(p.get("code"));
                Long menuId = LiteCloudAuthController.menuIdFromPermission(code);
                if (menuId == null) continue;
                LocalMenuService.MenuDef def = menus.find(menuId);
                if (def == null) continue;
                p.put("menuId", menuId);
                addWithAncestors(menuDefs, menuId);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("tenantId", tenantId);
        out.put("groups", groups);
        out.put("menus", new ArrayList<>(menuDefs.values()));
        return out;
    }

    public Map<String, Object> memberPermissions(long localUserId, String memberRef) {
        access.tenantId(localUserId);
        String ref = requireMemberRef(memberRef);
        // 外部路径只提供 PUT（GET 会返回 405）；成员当前权限由 workspace 用户接口读取，返回 {userId, candidates, selected}
        JsonNode root = call("GET", "/workspace/users/" + seg(ref) + "/permissions", null);
        List<String> selected;
        if (root == null) {
            selected = List.of();
        } else {
            selected = parseSelected(root);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        String userId = firstText(root, "userId", "id", "memberId");
        if (userId.isBlank() && root != null && root.path("data").isObject()) {
            userId = firstText(root.get("data"), "userId", "id", "memberId");
        }
        if (!userId.isBlank()) out.put("userId", userId);
        out.put("selected", selected);
        return out;
    }

    public Map<String, Object> saveMemberPermissions(long localUserId, String memberRef, Map<String, Object> body) {
        String tenantId = access.tenantId(localUserId);
        String ref = requireMemberRef(memberRef);
        List<String> permissions = parsePermissionsInput(body);
        ObjectNode payload = JSON.createObjectNode();
        ArrayNode arr = payload.putArray("permissions");
        permissions.forEach(arr::add);
        JsonNode root = call("PUT", "/external/tenants/" + seg(tenantId) + "/members/" + seg(ref) + "/permissions", payload);
        List<String> selected = root == null ? List.of() : parseSelected(root);
        if (selected.isEmpty() && permissions.isEmpty()) selected = List.of();
        if (root == null || !hasSelectedField(root)) selected = permissions;

        String username = body == null || body.get("username") == null ? "" : String.valueOf(body.get("username"));
        String email = body == null || body.get("email") == null ? "" : String.valueOf(body.get("email"));
        String userId = firstText(root, "userId", "id", "memberId");
        if (userId.isBlank() && root != null && root.path("data").isObject()) {
            userId = firstText(root.get("data"), "userId", "id", "memberId");
        }
        updateLocalSnapshot(ref, username, email, selected);

        Map<String, Object> out = new LinkedHashMap<>();
        if (!userId.isBlank()) out.put("userId", userId);
        out.put("selected", selected);
        return out;
    }

    // ───────────────────────── 成员解析 ─────────────────────────

    private Map<String, Object> normalizeMember(JsonNode n, String currentSub, String currentUserName) {
        if (loggedMemberShape.compareAndSet(false, true)) {
            List<String> fields = new ArrayList<>();
            n.fieldNames().forEachRemaining(fields::add);
            log.info("平台企业成员列表字段：{}", fields);
        }
        String id = firstText(n, "id", "memberId", "userId", "memberRef", "uid", "sub");
        String username = firstText(n, "username", "loginName", "login", "account", "userName");
        String email = firstText(n, "email", "mail", "emailAddress");
        String displayName = firstText(n, "displayName", "name", "nickName", "realName", "nickname");
        String memberRef = !id.isBlank() ? id : (!username.isBlank() ? username : email);
        if (memberRef.isBlank()) return null;
        String status = firstText(n, "status", "state", "memberStatus");
        boolean active = isActive(n, status);
        boolean isSelf = (!currentSub.isBlank() && equalsIgnoreCaseAny(currentSub, id, memberRef, username, email))
                || (!currentUserName.isBlank() && equalsIgnoreCaseAny(currentUserName, username, email, id, memberRef));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("memberRef", memberRef);
        m.put("id", id);
        m.put("username", username);
        m.put("displayName", displayName);
        m.put("email", email);
        m.put("status", status);
        m.put("active", active);
        m.put("isSelf", isSelf);
        return m;
    }

    private static boolean isActive(JsonNode n, String status) {
        for (String key : new String[]{"enabled", "active", "isActive"}) {
            JsonNode v = n.path(key);
            if (v.isBoolean()) return v.asBoolean();
            if (v.isTextual()) {
                String s = v.asText("").trim().toLowerCase(Locale.ROOT);
                if (s.equals("true") || s.equals("1")) return true;
                if (s.equals("false") || s.equals("0")) return false;
            }
        }
        for (String key : new String[]{"disabled", "deleted", "locked", "suspended"}) {
            if (n.path(key).asBoolean(false)) return false;
        }
        String s = status == null ? "" : status.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) return true;
        return !(s.equals("disabled") || s.equals("inactive") || s.equals("locked") || s.equals("suspended")
                || s.equals("deleted") || s.equals("left") || s.equals("resigned") || s.equals("停用")
                || s.equals("禁用") || s.equals("冻结") || s.equals("离职") || s.equals("已停用"));
    }

    private static boolean equalsIgnoreCaseAny(String target, String... values) {
        for (String v : values) if (v != null && !v.isBlank() && target.equalsIgnoreCase(v.trim())) return true;
        return false;
    }

    // ───────────────────────── 目录解析 ─────────────────────────

    private List<Map<String, Object>> parseCatalogGroups(JsonNode root) {
        List<Map<String, Object>> out = new ArrayList<>();
        JsonNode arr = findCatalogArray(root);
        if (arr == null) return out;
        boolean grouped = false;
        for (JsonNode n : arr) {
            if (n.isObject() && (n.path("permissions").isArray() || n.path("permissionList").isArray())) {
                grouped = true;
                break;
            }
        }
        Set<String> seenCodes = new HashSet<>();
        if (grouped) {
            for (JsonNode g : arr) {
                if (!g.isObject()) continue;
                Map<String, Object> group = new LinkedHashMap<>();
                String appId = firstText(g, "appId", "app_id", "appCode");
                String appName = firstText(g, "appName", "appTitle");
                JsonNode appObj = g.path("app");
                if (appObj.isObject()) {
                    if (appId.isBlank()) appId = firstText(appObj, "id", "appId", "code");
                    if (appName.isBlank()) appName = firstText(appObj, "name", "title", "displayName");
                } else if (appName.isBlank() && appObj.isTextual()) {
                    appName = appObj.asText("");
                }
                String groupName = firstText(g, "groupName", "group", "groupCode", "groupKey");
                String groupLabel = firstText(g, "groupLabel", "groupTitle", "label", "groupName", "group");
                JsonNode perms = g.path("permissions").isArray() ? g.path("permissions") : g.path("permissionList");
                group.put("appId", appId);
                group.put("appName", appName);
                group.put("groupName", groupName);
                group.put("groupLabel", groupLabel);
                group.put("permissions", parsePermissionItems(perms, seenCodes));
                if (!((List<?>) group.get("permissions")).isEmpty()) out.add(group);
            }
        } else {
            Map<String, Object> group = new LinkedHashMap<>();
            group.put("appId", "");
            group.put("appName", "");
            group.put("groupName", "");
            group.put("groupLabel", "");
            group.put("permissions", parsePermissionItems(arr, seenCodes));
            if (!((List<?>) group.get("permissions")).isEmpty()) out.add(group);
        }
        return out;
    }

    private static JsonNode findCatalogArray(JsonNode root) {
        if (root == null) return null;
        if (root.isArray()) return root;
        JsonNode[] containers = {root, root.path("data"), root.path("result")};
        String[] names = {"permissions", "groups", "list", "records", "items"};
        for (JsonNode c : containers) {
            if (c == null || !c.isObject()) continue;
            for (String name : names) {
                JsonNode v = c.path(name);
                if (v.isArray()) return v;
            }
        }
        return null;
    }

    private List<Map<String, Object>> parsePermissionItems(JsonNode perms, Set<String> seenCodes) {
        List<Map<String, Object>> list = new ArrayList<>();
        if (perms == null || !perms.isArray()) return list;
        for (JsonNode item : perms) {
            if (item == null || item.isNull()) continue;
            String code;
            String desc = "";
            String risk = "";
            if (item.isTextual()) {
                code = item.asText("").trim();
            } else if (item.isObject()) {
                code = firstText(item, "code", "permission", "permissionCode", "key", "name");
                desc = firstText(item, "description", "desc", "label", "title", "name");
                risk = firstText(item, "risk", "riskLevel", "level");
            } else {
                continue;
            }
            if (code.isBlank() || code.length() > 200 || !seenCodes.add(code)) continue;
            if (desc.isBlank()) desc = "";
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("code", code);
            p.put("description", desc);
            p.put("risk", risk);
            p.put("menuId", null);
            list.add(p);
        }
        return list;
    }

    private void addWithAncestors(Map<Long, Map<String, Object>> out, long menuId) {
        Set<Long> seen = new HashSet<>();
        Long cur = menuId;
        while (cur != null && cur > 0 && seen.add(cur)) {
            LocalMenuService.MenuDef d = menus.find(cur);
            if (d == null) break;
            out.putIfAbsent(cur, menuDefMap(d));
            long parent = d.parentId();
            cur = parent == 0 ? null : parent;
        }
    }

    private Map<String, Object> menuDefMap(LocalMenuService.MenuDef d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("menuId", d.menuId());
        m.put("parentId", d.parentId());
        m.put("appId", d.appId());
        m.put("menuName", menus.displayName(d));
        m.put("menuType", d.menuType());
        m.put("orderNum", d.orderNum());
        m.put("icon", d.icon());
        m.put("logoPath", d.logoPath());
        m.put("path", d.path());
        m.put("perms", d.perms());
        return m;
    }

    // ───────────────────────── selected / 输入解析 ─────────────────────────

    private static boolean hasSelectedField(JsonNode root) {
        if (root == null) return false;
        if (root.isObject() && (root.has("selected") || root.has("directPermissions") || root.has("boundPermissions"))) return true;
        if (root.path("data").isObject()) {
            JsonNode d = root.path("data");
            return d.has("selected") || d.has("directPermissions") || d.has("boundPermissions");
        }
        return false;
    }

    private static List<String> parseSelected(JsonNode root) {
        List<String> out = selectedFromNode(root);
        if (out == null && root != null && root.path("data").isObject()) out = selectedFromNode(root.path("data"));
        return out == null ? List.of() : out;
    }

    private static List<String> selectedFromNode(JsonNode n) {
        if (n == null || !n.isObject()) return null;
        for (String key : new String[]{"selected", "directPermissions", "boundPermissions", "permissions"}) {
            JsonNode v = n.path(key);
            if (!v.isArray()) continue;
            List<String> out = new ArrayList<>();
            boolean ok = true;
            for (JsonNode item : v) {
                if (item.isTextual()) {
                    String c = item.asText("").trim();
                    if (!c.isEmpty()) out.add(c);
                } else if (item.isObject()) {
                    String c = firstText(item, "code", "permission", "permissionCode", "key");
                    if (!c.isBlank()) out.add(c);
                    else { ok = false; break; }
                } else { ok = false; break; }
            }
            if (ok) return out;
        }
        return null;
    }

    private static List<String> parsePermissionsInput(Map<String, Object> body) {
        if (body == null || !body.containsKey("permissions")) {
            throw new LiteEnterpriseException(400, "缺少 permissions 字段");
        }
        Object raw = body.get("permissions");
        if (!(raw instanceof List<?> list)) throw new LiteEnterpriseException(400, "permissions 必须是数组");
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (Object o : list) {
            if (o == null) throw new LiteEnterpriseException(400, "权限码不能为空");
            String c = String.valueOf(o).trim();
            if (c.isEmpty()) throw new LiteEnterpriseException(400, "权限码不能为空");
            if (c.length() > 200) throw new LiteEnterpriseException(400, "权限码过长");
            out.add(c);
        }
        return new ArrayList<>(out);
    }

    private static String requireMemberRef(String memberRef) {
        String ref = memberRef == null ? "" : memberRef.trim();
        if (ref.isEmpty() || ref.length() > 200) throw new LiteEnterpriseException(400, "成员标识不能为空");
        return ref;
    }

    // ───────────────────────── 本机快照回写 ─────────────────────────

    private void updateLocalSnapshot(String memberRef, String username, String email, List<String> selected) {
        try {
            Long localUserId = null;
            try {
                localUserId = queryLong("SELECT local_user_id FROM lite_platform_user WHERE platform_id = ? LIMIT 1", memberRef);
            } catch (Exception ignored) { /* 老库/测试库可能没有这张表 */ }
            if (localUserId == null) {
                localUserId = queryLong("SELECT local_user_id FROM cloud_identity WHERE realm = 'business' AND (sub = ? OR lower(username) = lower(?)) ORDER BY last_login_at DESC LIMIT 1", memberRef, memberRef);
            }
            if (localUserId == null && username != null && !username.isBlank()) {
                localUserId = queryLong("SELECT local_user_id FROM cloud_identity WHERE realm = 'business' AND lower(username) = lower(?) ORDER BY last_login_at DESC LIMIT 1", username);
            }
            if (localUserId == null && email != null && !email.isBlank()) {
                localUserId = queryLong("SELECT ci.local_user_id FROM cloud_identity ci JOIN sys_user su ON su.user_id = ci.local_user_id WHERE ci.realm = 'business' AND lower(su.email) = lower(?) LIMIT 1", email);
                if (localUserId == null) {
                    localUserId = queryLong("SELECT local_user_id FROM cloud_identity WHERE realm = 'business' AND lower(username) = lower(?) ORDER BY last_login_at DESC LIMIT 1", email);
                }
            }
            if (localUserId == null) return;
            LinkedHashSet<Long> menuIds = new LinkedHashSet<>();
            for (String code : selected) {
                Long id = LiteCloudAuthController.menuIdFromPermission(code);
                if (id != null) menuIds.add(id);
            }
            String json = JSON.writeValueAsString(new ArrayList<>(menuIds));
            jdbc.update("UPDATE cloud_identity SET menu_ids = ?, perm_at = now() WHERE local_user_id = ? AND realm = 'business'", json, localUserId);
        } catch (Exception e) {
            log.warn("回写本机成员菜单快照失败：{}", e.getClass().getSimpleName());
        }
    }

    private Long queryLong(String sql, Object... args) {
        try {
            List<Long> rows = jdbc.query(sql, (rs, i) -> {
                long v = rs.getLong(1);
                return rs.wasNull() ? null : v;
            }, args);
            for (Long v : rows) if (v != null) return v;
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    // ───────────────────────── 平台 HTTP 调用 ─────────────────────────

    private JsonNode call(String method, String path, JsonNode body) {
        String token;
        try {
            token = tokens.accessToken();
        } catch (LiteCloudTokens.Reauth e) {
            throw new LiteEnterpriseException(401, "平台登录已过期，请重新登录");
        } catch (Exception e) {
            throw new LiteEnterpriseException(401, "无法获取平台登录状态，请重新登录");
        }
        if (token == null || token.isBlank()) throw new LiteEnterpriseException(401, "平台登录已过期，请重新登录");
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(apiBase + path))
                .timeout(Duration.ofSeconds(20))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .header("Accept-Language", "zh-CN");
        try {
            if ("PUT".equals(method) || "POST".equals(method)) {
                b.header("Content-Type", "application/json");
                b.method(method, HttpRequest.BodyPublishers.ofString(body == null ? "{}" : body.toString()));
            } else {
                b.method(method, HttpRequest.BodyPublishers.noBody());
            }
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            int status = r.statusCode();
            JsonNode json = null;
            if (r.body() != null && !r.body().isBlank()) {
                try {
                    json = JSON.readTree(r.body());
                } catch (Exception ignored) { /* 非 JSON 响应按空处理 */ }
            }
            if (status >= 200 && status < 300) {
                return json == null ? JSON.createObjectNode() : json;
            }
            String msg = firstText(json, "message", "msg", "error", "detail", "error_description");
            throw mapPlatformError(status, msg);
        } catch (LiteEnterpriseException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LiteEnterpriseException(502, "调用平台接口已中断，请重试");
        } catch (Exception e) {
            log.warn("调用平台企业成员接口失败（{}）：{}", method, e.getClass().getSimpleName());
            throw new LiteEnterpriseException(502, "无法连接平台，请检查网络后重试");
        }
    }

    private static LiteEnterpriseException mapPlatformError(int status, String platformMsg) {
        String msg = platformMsg == null ? "" : platformMsg.trim();
        if (status == 400) return new LiteEnterpriseException(400, msg.isBlank() ? "请求参数不正确" : msg);
        if (status == 401) return new LiteEnterpriseException(401, "平台登录已过期，请重新登录");
        if (status == 403) return new LiteEnterpriseException(403, msg.isBlank() ? "仅企业管理员可操作" : msg);
        if (status == 404) return new LiteEnterpriseException(404, msg.isBlank() ? "成员不存在或不属于当前企业" : msg);
        if (status == 429) return new LiteEnterpriseException(429, msg.isBlank() ? "操作太频繁，请稍后再试" : msg);
        return new LiteEnterpriseException(502, msg.isBlank() ? "平台接口异常（HTTP " + status + "）" : msg);
    }

    private static JsonNode arrayFrom(JsonNode root, String... names) {
        if (root == null) return null;
        if (root.isArray()) return root;
        JsonNode[] containers = {root, root.path("data"), root.path("result")};
        for (JsonNode c : containers) {
            if (c == null || !c.isObject()) continue;
            for (String name : names) {
                JsonNode v = c.path(name);
                if (v.isArray()) return v;
            }
        }
        return null;
    }

    private static String firstText(JsonNode n, String... keys) {
        if (n == null || !n.isObject()) return "";
        for (String key : keys) {
            JsonNode v = n.path(key);
            if (v.isTextual() || v.isNumber()) {
                String s = v.asText("").trim();
                if (!s.isEmpty() && !"null".equalsIgnoreCase(s)) return s;
            }
        }
        return "";
    }

    private static String seg(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
