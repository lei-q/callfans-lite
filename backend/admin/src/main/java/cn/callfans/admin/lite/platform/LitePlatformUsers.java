package cn.callfans.admin.lite.platform;

import cn.callfans.admin.lite.LiteCloudTokens;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 企业用户目录：来自 OneCloud 平台 {@code GET /api/v1/access/users}（Bearer 用的是当前企业账号的令牌）。
 * <p>
 * 平台用户 id 是 UUID，本机分配关系用的是本地 user_id，所以这里把平台用户**映射成本机用户**
 * （先按邮箱/用户名匹配，匹配不到就建一个成员用户并记在 lite_platform_user），
 * 分配弹窗右侧拿到的仍是本地 user_id，现有本地分配逻辑不用改。
 */
@Component
public class LitePlatformUsers {
    private static final Logger log = LoggerFactory.getLogger(LitePlatformUsers.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final long CACHE_MS = 60_000;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final JdbcTemplate jdbc;
    private final LiteCloudTokens tokens;

    @Value("${callfans.lite.cloud.business.api-base:https://console.callfansai.com/api/v1}")
    private String apiBase;

    private volatile List<PlatformUser> cache;
    private volatile long cacheAt;

    public LitePlatformUsers(JdbcTemplate jdbc, LiteCloudTokens tokens) {
        this.jdbc = jdbc;
        this.tokens = tokens;
    }

    public record PlatformUser(String id, String name, String email, String username) { }

    /** 候选路径：不同版本的 OneCloud 暴露的"用户目录"接口不一样，逐个试并记录各自状态码 */
    private static final String[] CANDIDATES = {
            "/workspace/users", "/workspace/members", "/access/users", "/tenant/users", "/users", "/members", "/tenant/members", "/org/users"
    };

    /** 拉平台用户目录（企业账号才可用），失败抛异常由调用方兜底 */
    public List<PlatformUser> fetch() {
        String base = apiBase.replaceAll("/+$", "");
        StringBuilder tried = new StringBuilder();
        for (String path : CANDIDATES) {
            String url = base + path;
            HttpResponse<String> r;
            try {
                r = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
                                .header("Authorization", "Bearer " + tokens.accessToken())
                                .header("Accept", "application/json").GET().build(),
                        HttpResponse.BodyHandlers.ofString());
            } catch (LiteCloudTokens.Reauth e) {
                throw e;
            } catch (Exception e) {
                tried.append(path).append("→").append(e.getClass().getSimpleName()).append(' ');
                continue;
            }
            tried.append(path).append("→").append(r.statusCode()).append(' ');
            if (r.statusCode() != 200) continue;
            JsonNode arr;
            try {
                JsonNode root = JSON.readTree(r.body());
                arr = root.isArray() ? root : root.path("data");
                if (arr == null || !arr.isArray()) continue;
            } catch (Exception e) {
                continue;
            }
            List<PlatformUser> out = new ArrayList<>();
            for (JsonNode n : arr) {
                String id = n.path("id").asText("");
                if (id.isBlank()) continue;
                out.add(new PlatformUser(id,
                        firstNotBlank(n.path("name").asText(""), n.path("displayName").asText(""), n.path("email").asText(""), id),
                        n.path("email").asText(""),
                        n.path("username").asText("")));
            }
            if (out.isEmpty()) continue;
            log.info("平台用户目录 {}：{} 人（尝试记录：{}）", path, out.size(), tried.toString().trim());
            return out;
        }
        // 候选都不行：看一眼 /me 里有没有租户 id，再试租户维度的路径（只记字段名，不记值）
        try {
            HttpResponse<String> me = http.send(HttpRequest.newBuilder(URI.create(base + "/me")).timeout(Duration.ofSeconds(15))
                            .header("Authorization", "Bearer " + tokens.accessToken())
                            .header("Accept", "application/json").GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            if (me.statusCode() == 200) {
                JsonNode j = JSON.readTree(me.body());
                List<String> fields = new ArrayList<>();
                j.fieldNames().forEachRemaining(fields::add);
                log.info("/me 字段：{}", fields);
                for (String key : new String[]{"tenantId", "tenant_id", "tenant", "orgId", "organizationId", "teamId"}) {
                    String tenant = j.path(key).asText("");
                    if (tenant.isBlank() || tenant.length() > 64) continue;
                    for (String path : new String[]{"/tenants/" + tenant + "/users", "/tenant/" + tenant + "/users", "/organizations/" + tenant + "/users"}) {
                        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(15))
                                        .header("Authorization", "Bearer " + tokens.accessToken())
                                        .header("Accept", "application/json").GET().build(),
                                HttpResponse.BodyHandlers.ofString());
                        tried.append(path).append("→").append(r.statusCode()).append(' ');
                        if (r.statusCode() == 200) {
                            JsonNode root = JSON.readTree(r.body());
                            JsonNode arr = root.isArray() ? root : root.path("data");
                            if (arr.isArray()) {
                                List<PlatformUser> out = new ArrayList<>();
                                for (JsonNode n : arr) {
                                    String id = n.path("id").asText("");
                                    if (id.isBlank()) continue;
                                    out.add(new PlatformUser(id,
                                            firstNotBlank(n.path("name").asText(""), n.path("displayName").asText(""), n.path("email").asText(""), id),
                                            n.path("email").asText(""),
                                            n.path("username").asText("")));
                                }
                                if (!out.isEmpty()) {
                                    log.info("平台用户目录 {}：{} 人（尝试记录：{}）", path, out.size(), tried.toString().trim());
                                    return out;
                                }
                            }
                        }
                    }
                }
                // /me 里有 groups：试一下按组（≈企业/组织）查用户
                for (String path : new String[]{"/access/groups", "/access/apps", "/access/roles"}) {
                    HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(15))
                                    .header("Authorization", "Bearer " + tokens.accessToken())
                                    .header("Accept", "application/json").GET().build(),
                            HttpResponse.BodyHandlers.ofString());
                    tried.append(path).append("→").append(r.statusCode()).append(' ');
                    if (r.statusCode() == 200) {
                        JsonNode root = JSON.readTree(r.body());
                        JsonNode arr = root.isArray() ? root : root.path("data");
                        if (arr.isArray() && !arr.isEmpty()) {
                            List<String> first = new ArrayList<>();
                            arr.get(0).fieldNames().forEachRemaining(first::add);
                            log.info("{} 可用，{} 条；首条字段 {}", path, arr.size(), first);
                            for (JsonNode g : arr) {
                                String gid = firstNotBlank(g.path("id").asText(""), g.path("groupId").asText(""), g.path("key").asText(""));
                                if (gid.isBlank()) continue;
                                for (String sub : new String[]{"/access/groups/" + gid + "/users", "/access/groups/" + gid + "/members"}) {
                                    HttpResponse<String> ur = http.send(HttpRequest.newBuilder(URI.create(base + sub)).timeout(Duration.ofSeconds(15))
                                                    .header("Authorization", "Bearer " + tokens.accessToken())
                                                    .header("Accept", "application/json").GET().build(),
                                            HttpResponse.BodyHandlers.ofString());
                                    tried.append(sub).append("→").append(ur.statusCode()).append(' ');
                                    if (ur.statusCode() == 200) {
                                        JsonNode uroot = JSON.readTree(ur.body());
                                        JsonNode uarr = uroot.isArray() ? uroot : uroot.path("data");
                                        if (uarr.isArray() && !uarr.isEmpty()) {
                                            List<PlatformUser> out = new ArrayList<>();
                                            for (JsonNode n : uarr) {
                                                String id = n.path("id").asText("");
                                                if (id.isBlank()) continue;
                                                out.add(new PlatformUser(id,
                                                        firstNotBlank(n.path("name").asText(""), n.path("displayName").asText(""), n.path("email").asText(""), id),
                                                        n.path("email").asText(""), n.path("username").asText("")));
                                            }
                                            if (!out.isEmpty()) {
                                                log.info("平台用户目录 {}：{} 人（尝试记录：{}）", sub, out.size(), tried.toString().trim());
                                                return out;
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                log.info("探测 /me 返回 HTTP {}", me.statusCode());
            }
        } catch (Exception e) {
            log.info("探测租户用户目录失败：{}", e.getClass().getSimpleName());
        }
        throw new IllegalStateException("平台用户目录不可用（尝试：" + tried.toString().trim() + "）");
    }

    /** 平台用户 → 本机用户（匹配不到就创建），返回与 UserPageVO 对齐的行 */
    public List<Map<String, Object>> ensureLocal(List<PlatformUser> users) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (PlatformUser u : users) {
            Long localId = findByPlatformId(u.id());
            if (localId == null) localId = matchLocal(u);
            if (localId == null) localId = createLocal(u);
            if (localId == null) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("userId", localId);
            row.put("id", localId);
            row.put("userName", usernameOf(localId));
            row.put("nickName", u.name());
            row.put("email", u.email());
            row.put("platformId", u.id());
            row.put("status", "0");
            rows.add(row);
        }
        return rows;
    }

    private Long findByPlatformId(String platformId) {
        List<Long> ids = jdbc.query("SELECT local_user_id FROM lite_platform_user WHERE platform_id = ?",
                (rs, i) -> rs.getLong(1), platformId);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private Long matchLocal(PlatformUser u) {
        List<String> keys = new ArrayList<>();
        if (!u.email().isBlank()) keys.add(u.email().trim());
        if (!u.username().isBlank()) keys.add(u.username().trim());
        if (!u.email().isBlank() && u.email().contains("@")) keys.add(u.email().substring(0, u.email().indexOf('@')));
        for (String k : keys) {
            for (String col : new String[]{"email", "user_name"}) {
                List<Long> ids = jdbc.query("SELECT user_id FROM sys_user WHERE del_flag = '0' AND lower(" + col + ") = lower(?) ORDER BY user_id LIMIT 1",
                        (rs, i) -> rs.getLong(1), k);
                if (!ids.isEmpty()) {
                    saveLink(u, ids.get(0));
                    return ids.get(0);
                }
            }
        }
        return null;
    }

    private Long createLocal(PlatformUser u) {
        String name = u.email().contains("@") ? u.email().substring(0, u.email().indexOf('@')) : (u.username().isBlank() ? u.name() : u.username());
        name = String.valueOf(name).replaceAll("[^A-Za-z0-9_.@+-]", "_");
        if (name.length() > 30) name = name.substring(0, 30);
        if (name.isBlank()) name = "user";
        String nick = u.name().isBlank() ? name : u.name();
        if (nick.length() > 30) nick = nick.substring(0, 30);
        Long max = jdbc.queryForObject("SELECT COALESCE(MAX(user_id), 0) FROM sys_user", Long.class);
        long id = (max == null ? 0 : max) + 1;
        try {
            jdbc.update("INSERT INTO sys_user (user_id, dept_id, user_name, nick_name, user_type, password, status, del_flag, create_by, create_time) "
                    + "VALUES (?, 100, ?, ?, '00', '', '0', '0', 'platform', now())", id, name, nick);
            jdbc.update("INSERT INTO sys_user_role (user_id, role_id) VALUES (?, 1)", id);
            jdbc.update("UPDATE sys_user SET email = ? WHERE user_id = ? AND (email IS NULL OR email = '')", u.email(), id);
            saveLink(u, id);
            log.info("按平台目录新建本机用户 {}（{}）", id, name);
            return id;
        } catch (Exception e) {
            log.warn("按平台目录建用户失败：{}", e.getMessage());
            return null;
        }
    }

    private void saveLink(PlatformUser u, long localId) {
        try {
            jdbc.update("INSERT INTO lite_platform_user (platform_id, local_user_id, username, name, email, updated_at) VALUES (?, ?, ?, ?, ?, now()) "
                            + "ON CONFLICT(platform_id) DO UPDATE SET local_user_id = excluded.local_user_id, name = excluded.name, email = excluded.email, updated_at = now()",
                    u.id(), localId, u.username(), u.name(), u.email());
        } catch (Exception e) {
            log.warn("保存平台用户映射失败：{}", e.getMessage());
        }
    }

    private String usernameOf(long localId) {
        List<String> names = jdbc.query("SELECT user_name FROM sys_user WHERE user_id = ?", (rs, i) -> rs.getString(1), localId);
        return names.isEmpty() ? String.valueOf(localId) : names.get(0);
    }

    private static String firstNotBlank(String... vs) {
        for (String v : vs) if (v != null && !v.isBlank()) return v;
        return "";
    }

    /** 给控制器用：60 秒缓存，避免每次翻页都打平台 */
    public List<PlatformUser> fetchCached() {
        List<PlatformUser> c = cache;
        if (c != null && System.currentTimeMillis() - cacheAt < CACHE_MS) return c;
        List<PlatformUser> fresh = fetch();
        cache = fresh;
        cacheAt = System.currentTimeMillis();
        return fresh;
    }
}
