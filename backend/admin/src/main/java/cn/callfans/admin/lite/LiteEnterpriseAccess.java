package cn.callfans.admin.lite;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 企业账号在 OneCloud 平台的租户 / 管理员角色信息。
 * <ul>
 *   <li>登录时从企业 id_token、access_token、/me、/access/me 多来源解析 tenantId 和平台角色并存进 cloud_identity；</li>
 *   <li>每次加载 /auth/getInfo 或菜单树时后台刷新 /access/me，权限快照版本变化就更新 menu_ids；失败沿用旧快照；</li>
 *   <li>入口是否展示：平台角色优先（tenant_admin/platform_admin/owner/admin），平台没给角色信息时回退本机 member_role。</li>
 * </ul>
 */
@Component
public class LiteEnterpriseAccess {
    private static final Logger log = LoggerFactory.getLogger(LiteEnterpriseAccess.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> ADMIN_ROLES = Set.of("tenant_admin", "platform_admin", "owner", "admin");
    private static final long REFRESH_THROTTLE_MS = 3000L;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final JdbcTemplate jdbc;
    private final LiteCloudTokens tokens;
    private final String apiBase;
    private final Map<Long, Long> lastAttemptAt = new ConcurrentHashMap<>();
    private final Map<Long, java.util.concurrent.CompletableFuture<Void>> inFlight = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "lite-enterprise-access");
        t.setDaemon(true);
        return t;
    });

    public LiteEnterpriseAccess(JdbcTemplate jdbc, LiteCloudTokens tokens,
                                @Value("${callfans.lite.cloud.business.api-base:https://console.callfansai.com/api/v1}") String apiBase) {
        this.jdbc = jdbc;
        this.tokens = tokens;
        this.apiBase = apiBase == null ? "" : apiBase.replaceAll("/+$", "");
    }

    /** 平台侧的租户与管理员识别结果；未知字段保持 null，避免覆盖已有值。 */
    public record Meta(String tenantId, Boolean platformAdmin, String platformRoles) { }

    public record AccessSnapshot(String menuIdsJson, String permVersion, boolean permissionListPresent) { }

    // ───────────────────────── 解析（静态，便于单测） ─────────────────────────

    public static JsonNode decodeJwtClaims(String jwt) {
        if (jwt == null || jwt.isBlank()) return null;
        try {
            String[] parts = jwt.split("\\.");
            if (parts.length < 2) return null;
            return JSON.readTree(Base64.getUrlDecoder().decode(parts[1]));
        } catch (Exception e) {
            return null;
        }
    }

    /** 依次从多个响应（id_token claims、access_token claims、/me、/access/me）合并租户与平台角色。 */
    public static Meta metaFrom(JsonNode... sources) {
        String tenantId = null;
        Set<String> roles = new LinkedHashSet<>();
        boolean recognized = false;
        boolean explicitAdmin = false;
        if (sources != null) {
            for (JsonNode src : sources) {
                if (src == null || src.isNull() || src.isMissingNode()) continue;
                if (tenantId == null || tenantId.isBlank()) {
                    String t = findTenantId(src, 0);
                    if (t != null && !t.isBlank()) tenantId = t;
                }
                RoleScan scan = scanRoles(src);
                if (scan.recognized()) recognized = true;
                if (scan.explicitAdmin()) explicitAdmin = true;
                roles.addAll(scan.roles());
            }
        }
        boolean adminRole = roles.stream().anyMatch(LiteEnterpriseAccess::isAdminRole);
        Boolean platformAdmin = recognized ? (explicitAdmin || adminRole) : null;
        String rolesJson = null;
        if (recognized) {
            try {
                rolesJson = JSON.writeValueAsString(new ArrayList<>(roles));
            } catch (Exception e) {
                rolesJson = "[]";
            }
        }
        return new Meta(tenantId, platformAdmin, rolesJson);
    }

    static String findTenantId(JsonNode node, int depth) {
        if (node == null || depth > 4) return null;
        if (node.isArray()) {
            for (JsonNode item : node) {
                String t = findTenantId(item, depth + 1);
                if (t != null) return t;
            }
            return null;
        }
        if (!node.isObject()) return null;
        for (String key : new String[]{"tenantId", "tenant_id"}) {
            JsonNode v = node.path(key);
            if (v.isTextual() || v.isNumber()) {
                String s = v.asText("").trim();
                if (!s.isBlank() && s.length() <= 128 && !"null".equalsIgnoreCase(s)) return s;
            }
        }
        JsonNode tenant = node.path("tenant");
        if (tenant.isTextual() || tenant.isNumber()) {
            String s = tenant.asText("").trim();
            if (!s.isBlank() && s.length() <= 128 && !"null".equalsIgnoreCase(s)) return s;
        } else if (tenant.isObject()) {
            for (String key : new String[]{"id", "tenantId", "tenant_id", "code", "key"}) {
                String s = tenant.path(key).asText("").trim();
                if (!s.isBlank() && s.length() <= 128) return s;
            }
        }
        var fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> e = fields.next();
            String name = e.getKey();
            if ("permissions".equals(name) || "candidates".equals(name) || "menus".equals(name) || "children".equals(name) || "roles".equals(name)) continue;
            String t = findTenantId(e.getValue(), depth + 1);
            if (t != null) return t;
        }
        return null;
    }

    private record RoleScan(boolean recognized, boolean explicitAdmin, Set<String> roles) { }

    static RoleScan scanRoles(JsonNode root) {
        Set<String> roles = new LinkedHashSet<>();
        boolean[] flags = new boolean[2]; // [0]=recognized, [1]=explicitAdmin
        walkRoles(root, roles, flags, 0);
        return new RoleScan(flags[0], flags[1], roles);
    }

    private static void walkRoles(JsonNode node, Set<String> roles, boolean[] flags, int depth) {
        if (node == null || depth > 6) return;
        if (node.isArray()) {
            for (JsonNode item : node) walkRoles(item, roles, flags, depth + 1);
            return;
        }
        if (!node.isObject()) return;
        var fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> e = fields.next();
            String name = e.getKey();
            JsonNode v = e.getValue();
            if ("roles".equals(name) || "authorities".equals(name)) {
                flags[0] = true;
                collectRoleValues(v, roles);
                continue;
            }
            if ("role".equals(name)) {
                if (v.isTextual()) {
                    flags[0] = true;
                    addRole(roles, v.asText(""));
                } else {
                    flags[0] = true;
                    collectRoleValues(v, roles);
                }
                continue;
            }
            if ("realm_access".equals(name) && v.isObject()) {
                if (v.has("roles")) {
                    flags[0] = true;
                    collectRoleValues(v.path("roles"), roles);
                }
                continue;
            }
            if ("resource_access".equals(name) && v.isObject()) {
                var clients = v.fields();
                while (clients.hasNext()) {
                    JsonNode client = clients.next().getValue();
                    if (client.isObject() && client.has("roles")) {
                        flags[0] = true;
                        collectRoleValues(client.path("roles"), roles);
                    }
                }
                continue;
            }
            if (Arrays.asList("isTenantAdmin", "isAdmin", "tenantAdmin").contains(name)) {
                if (v.isBoolean() || v.isTextual()) {
                    flags[0] = true;
                    if (v.asBoolean(false) || "true".equalsIgnoreCase(v.asText("")) || "1".equals(v.asText(""))) {
                        flags[1] = true;
                    }
                }
                continue;
            }
            if ("permissions".equals(name) || "candidates".equals(name) || "menus".equals(name) || "children".equals(name) || "groups".equals(name)) {
                continue;
            }
            if (v.isContainerNode()) walkRoles(v, roles, flags, depth + 1);
        }
    }

    private static void collectRoleValues(JsonNode v, Set<String> roles) {
        if (v == null || v.isNull()) return;
        if (v.isTextual() || v.isNumber()) {
            addRole(roles, v.asText(""));
            return;
        }
        if (v.isArray()) {
            for (JsonNode item : v) collectRoleValues(item, roles);
            return;
        }
        if (v.isObject()) {
            boolean added = false;
            for (String key : new String[]{"code", "key", "name", "role", "value", "id"}) {
                JsonNode f = v.path(key);
                if (f.isTextual() || f.isNumber()) {
                    if (addRole(roles, f.asText(""))) added = true;
                    if ("code".equals(key) || "key".equals(key) || "name".equals(key)) break;
                    if (added) break;
                }
            }
        }
    }

    private static boolean addRole(Set<String> roles, String raw) {
        if (raw == null) return false;
        String s = raw.trim();
        if (s.isEmpty() || s.length() > 120 || "null".equalsIgnoreCase(s)) return false;
        return roles.add(s);
    }

    static boolean isAdminRole(String raw) {
        if (raw == null) return false;
        String n = raw.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (ADMIN_ROLES.contains(n)) return true;
        int cut = Math.max(n.lastIndexOf(':'), n.lastIndexOf('/'));
        if (cut >= 0 && cut + 1 < n.length()) {
            String last = n.substring(cut + 1);
            return ADMIN_ROLES.contains(last);
        }
        return false;
    }

    /**
     * 平台角色 lite_social_menus / lite_platform / lite_cloud_phone 会通过 /access/me 返回大量 lite.menu.&lt;id&gt;
     * 全量菜单权限；企业普通成员应改为使用管理员直绑的权限（目录码为 social.menu.* / platform.menu.*，以及其他角色权限），
     * 否则角色自带的全量菜单会把管理员分配的菜单覆盖成“全部菜单”。
     */
    public static boolean isLegacyRoleMenuCode(String code) {
        return code != null && code.trim().toLowerCase(Locale.ROOT).startsWith("lite.menu.");
    }

    public static AccessSnapshot parseAccessMe(JsonNode j) {
        return parseAccessMe(j, true);
    }

    /** includeRoleMenus=false：忽略 lite.menu.* 角色全量菜单，只保留管理员直绑/其他角色权限（企业普通成员）。 */
    public static AccessSnapshot parseAccessMe(JsonNode j, boolean includeRoleMenus) {
        LinkedHashSet<Long> ids = new LinkedHashSet<>();
        boolean listPresent = j != null && j.has("permissions") && j.path("permissions").isArray();
        if (listPresent) {
            for (JsonNode p : j.path("permissions")) {
                String code = p.isTextual() ? p.asText("")
                        : firstNonBlank(p.path("code").asText(null), p.path("permission").asText(null), p.path("name").asText(null), p.path("key").asText(null));
                if (!includeRoleMenus && isLegacyRoleMenuCode(code)) continue;
                Long id = LiteCloudAuthController.menuIdFromPermission(code);
                if (id != null) ids.add(id);
            }
        }
        String version = j == null ? "" : firstNonBlank(
                j.path("version").asText(null), j.path("permVersion").asText(null), j.path("accessVersion").asText(null));
        String json;
        try {
            json = JSON.writeValueAsString(new ArrayList<>(ids));
        } catch (Exception e) {
            json = "[]";
        }
        return new AccessSnapshot(json, version.isBlank() ? null : version, listPresent);
    }

    // ───────────────────────── 查询 / 刷新 ─────────────────────────

    private Map<String, Object> identity(long localUserId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT realm, sub, username, tenant_id, platform_admin, platform_roles, member_role, menu_ids, perm_version "
                        + "FROM cloud_identity WHERE local_user_id = ? ORDER BY last_login_at DESC LIMIT 1", localUserId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public Map<String, Object> businessIdentity(long localUserId) {
        Map<String, Object> row = identity(localUserId);
        if (row == null || !"business".equals(String.valueOf(row.get("realm")))) return null;
        return row;
    }

    private Map<String, Object> requireBusiness(long localUserId) {
        Map<String, Object> row = businessIdentity(localUserId);
        if (row == null) throw new LiteEnterpriseException(403, "仅企业账号可使用该功能");
        return row;
    }

    /** 平台角色优先；平台没识别到角色信息时回退本机 member_role。 */
    public boolean isEnterpriseAdmin(long localUserId) {
        Map<String, Object> row = businessIdentity(localUserId);
        if (row == null) return false;
        Object pa = row.get("platform_admin");
        if (pa instanceof Number n) return n.intValue() == 1;
        String role = row.get("member_role") == null ? "" : String.valueOf(row.get("member_role"));
        return "owner".equals(role) || "admin".equals(role);
    }

    /** 当前企业的租户 ID；本地还没有时同步刷新一次平台资料，仍取不到就报明确错误。 */
    public String tenantId(long localUserId) {
        Map<String, Object> row = requireBusiness(localUserId);
        String t = row.get("tenant_id") == null ? "" : String.valueOf(row.get("tenant_id")).trim();
        if (!t.isBlank()) return t;
        try {
            refreshNow(localUserId);
        } catch (LiteEnterpriseException e) {
            throw e;
        } catch (Exception e) {
            log.warn("同步企业租户信息失败：{}", e.getClass().getSimpleName());
        }
        row = requireBusiness(localUserId);
        t = row.get("tenant_id") == null ? "" : String.valueOf(row.get("tenant_id")).trim();
        if (t.isBlank()) throw new LiteEnterpriseException(400, "无法获取当前企业的租户信息，请确认企业账号状态后重新登录");
        return t;
    }

    /** 菜单加载时后台刷新权限快照（节流，失败不影响当前请求）。 */
    public void refreshAsync(long localUserId) {
        scheduleRefresh(localUserId);
    }

    /**
     * 菜单树请求前刷新：和后台刷新共用同一个任务，最多等待 1 秒让它完成；
     * 平台响应快时本次加载就能拿到新菜单，平台慢/不可用时到点直接沿用旧快照，不阻断页面。
     */
    public void refreshForMenu(long localUserId) {
        java.util.concurrent.CompletableFuture<Void> f = scheduleRefresh(localUserId);
        if (f == null || f.isDone()) return;
        try {
            f.get(1, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // 等待超时/刷新失败都继续用旧快照
        }
    }

    private java.util.concurrent.CompletableFuture<Void> scheduleRefresh(long localUserId) {
        try {
            if (businessIdentity(localUserId) == null) return null;
            java.util.concurrent.CompletableFuture<Void> running = inFlight.get(localUserId);
            if (running != null && !running.isDone()) return running;
            long now = System.currentTimeMillis();
            Long prev = lastAttemptAt.get(localUserId);
            if (prev != null && now - prev < REFRESH_THROTTLE_MS) return null;
            lastAttemptAt.put(localUserId, now);
            java.util.concurrent.CompletableFuture<Void> f = java.util.concurrent.CompletableFuture.runAsync(() -> {
                try {
                    refreshNow(localUserId);
                } catch (Exception e) {
                    log.debug("刷新企业权限快照失败（沿用旧快照）：{}", e.getMessage());
                }
            }, executor);
            inFlight.put(localUserId, f);
            f.whenComplete((v, e) -> inFlight.remove(localUserId, f));
            return f;
        } catch (Exception e) {
            log.debug("安排企业权限刷新失败：{}", e.getClass().getSimpleName());
            return null;
        }
    }

    void refreshNow(long localUserId) {
        String access;
        try {
            access = tokens.accessToken();
        } catch (LiteCloudTokens.Reauth e) {
            throw new LiteEnterpriseException(401, "平台登录已过期，请重新登录");
        }
        if (access == null || access.isBlank()) return;
        JsonNode claims = decodeJwtClaims(access);
        JsonNode accessMe = getJson(access, "/access/me");
        JsonNode me = null;
        Meta meta = metaFrom(claims, accessMe);
        if (meta.tenantId() == null || meta.platformAdmin() == null) {
            me = getJson(access, "/me");
            if (me != null) meta = metaFrom(claims, accessMe, me);
        }
        // 企业租户 ID 以 /workspace/me 的 member.tenantId 为准（/me 与 /access/me 不一定带）
        if (meta.tenantId() == null || meta.platformAdmin() == null) {
            JsonNode workspaceMe = getJson(access, "/workspace/me");
            if (workspaceMe != null) meta = metaFrom(claims, accessMe, me, workspaceMe);
        }
        Map<String, Object> row = requireBusiness(localUserId);
        // 平台角色优先；普通成员忽略角色下发的 lite.menu.* 全量菜单，只保留管理员直绑（social.menu.* / platform.menu.*）
        boolean includeRoleMenus = meta.platformAdmin() != null ? meta.platformAdmin() : isEnterpriseAdmin(localUserId);
        AccessSnapshot snap = accessMe != null ? parseAccessMe(accessMe, includeRoleMenus) : null;
        if (snap != null) {
            String storedVersion = row.get("perm_version") == null ? "" : String.valueOf(row.get("perm_version"));
            String storedMenus = row.get("menu_ids") == null ? "" : String.valueOf(row.get("menu_ids"));
            boolean versionChanged = snap.permVersion() != null && !snap.permVersion().equals(storedVersion);
            boolean menusChanged = snap.permissionListPresent() && !Objects.equals(snap.menuIdsJson(), storedMenus);
            if (versionChanged || menusChanged) {
                jdbc.update("UPDATE cloud_identity SET menu_ids = ?, perm_version = COALESCE(?, perm_version), perm_at = now() WHERE local_user_id = ? AND realm = 'business'",
                        snap.menuIdsJson(), snap.permVersion(), localUserId);
            }
        }
        if (meta.tenantId() != null && !meta.tenantId().isBlank()) {
            jdbc.update("UPDATE cloud_identity SET tenant_id = ? WHERE local_user_id = ? AND realm = 'business'",
                    meta.tenantId(), localUserId);
        }
        if (meta.platformAdmin() != null) {
            jdbc.update("UPDATE cloud_identity SET platform_admin = ?, platform_roles = COALESCE(?, platform_roles) WHERE local_user_id = ? AND realm = 'business'",
                    meta.platformAdmin() ? 1 : 0, meta.platformRoles(), localUserId);
        }
    }

    private JsonNode getJson(String access, String path) {
        try {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(apiBase + path))
                            .header("Authorization", "Bearer " + access).header("Accept", "application/json")
                            .header("Accept-Language", "zh-CN").timeout(Duration.ofSeconds(12)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() == 200) {
                return r.body() == null || r.body().isBlank() ? null : JSON.readTree(r.body());
            }
            if (r.statusCode() == 401) throw new LiteEnterpriseException(401, "平台登录已过期，请重新登录");
            log.debug("读取平台 {} 返回 HTTP {}", path, r.statusCode());
            return null;
        } catch (LiteEnterpriseException e) {
            throw e;
        } catch (Exception e) {
            log.debug("读取平台 {} 失败：{}", path, e.getClass().getSimpleName());
            return null;
        }
    }

    private static String firstNonBlank(String... vs) {
        if (vs == null) return "";
        for (String v : vs) if (v != null && !v.isBlank() && !"null".equals(v)) return v;
        return "";
    }
}
