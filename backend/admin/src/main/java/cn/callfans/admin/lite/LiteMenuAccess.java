package cn.callfans.admin.lite;

import cn.callfans.commons.core.domain.entity.SysMenu;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * 菜单按 OneCloud 权限过滤：权限码 {@code social.menu.<menu_id>} 在平台上配置，企业账号登录时读取快照并存进 cloud_identity.menu_ids。
 * menu_ids 为 NULL（个人账号）时不过滤；否则只保留有权限的菜单，以及通向它们的上级目录。
 */
@Component
public class LiteMenuAccess {
    private static final ObjectMapper JSON = new ObjectMapper();
    /** 「集群共享」菜单（多机集群，随包新增、与 OneCloud 无关）：所有登录用户都能看到，不区分个人 / 企业账号。 */
    public static final long CLUSTER_MENU_ID = 3076L;
    /** 「AI 异常处理」菜单（后台 / Platform 独立入口）：有 Platform 菜单权限的账号自动可见。 */
    public static final long AI_INCIDENT_MENU_ID = 3077L;
    /** 「AI 异常处理」菜单（前台 / 社媒独立入口，与后台页面共用同一份数据）：有社媒菜单权限的账号自动可见。 */
    public static final long AI_INCIDENT_SOCIAL_MENU_ID = 3079L;
    /** 「AI 技能」菜单：随 Lite 新增，有 Platform 菜单权限的账号自动可见。 */
    public static final long AI_SKILL_MENU_ID = 3078L;
    private final JdbcTemplate jdbc;
    private final cn.callfans.framework.local.LocalMenuService catalog;

    public LiteMenuAccess(JdbcTemplate jdbc, cn.callfans.framework.local.LocalMenuService catalog) { this.jdbc = jdbc; this.catalog = catalog; }

    /**
     * 个人账号（平台不允许个人令牌读权限快照）的菜单：由 OneCloud 的角色 / 应用准入决定。
     * 登录时和每次读取时都按随包菜单目录实时计算，所以新增菜单（例如云手机并入 platform）不需要重新登录。
     */
    public Set<Long> personalMenuIds(Collection<String> roles) {
        Set<Long> ids = new HashSet<>();
        for (String role : roles) {
            switch (role) {
                case "lite_social_menus", "social_menu_all" -> {
                    Set<Long> soc = new HashSet<>(catalog.idsOfApp(4));
                    if (!"social_menu_all".equals(role)) soc.remove(2930L);
                    ids.addAll(soc);
                }
                case "lite_platform", "platform_access" -> ids.addAll(catalog.idsOfApp(15));
                case "lite_cloud_phone", "cloud_phone_access" -> ids.add(2930L);
                default -> { }
            }
        }
        // 平台对个人账号只给出「应用准入」，不给角色：被准入了 callfans-lite 就拥有 Lite 的全部菜单（社媒、Platform）。
        if (ids.isEmpty() && roles.contains("callfans-lite")) {
            ids.addAll(catalog.idsOfApp(4));
            ids.addAll(catalog.idsOfApp(15));
        }
        // 前台独立入口：有社媒菜单权限即可看到 AI 异常处理
        if (ids.stream().anyMatch(catalog.idsOfApp(4)::contains)) ids.add(AI_INCIDENT_SOCIAL_MENU_ID);
        // Platform 里新增的应用（不在随包菜单目录里）：个人账号读不到权限快照，由管理员在 OneCloud 启用后打开的开关决定
        if (ids.stream().anyMatch(catalog.idsOfApp(4)::contains)) {
            for (var d : catalog.dynamicApps()) if (d.onecloudEnabled()) ids.add(d.menuId());
        }
        return ids;
    }

    /** 本机用户可见的菜单 id；空集合表示没有菜单（不默认放开）。 */
    public Set<Long> allowedIds(Long localUserId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT menu_ids, realm, perm_version, roles FROM cloud_identity WHERE local_user_id = ? LIMIT 1", localUserId);
        // 没有分配菜单就是没有菜单：不默认放开全部
        if (rows.isEmpty()) return Collections.emptySet();
        Map<String, Object> row = rows.get(0);
        try {
            // 个人账号（consumer 域且没有权限快照版本）：按角色 / 应用准入实时计算
            if ("consumer".equals(row.get("realm")) && row.get("perm_version") == null && row.get("roles") != null) {
                String[] roles = JSON.readValue(String.valueOf(row.get("roles")), String[].class);
                if (roles.length > 0) {
                    Set<Long> ids = personalMenuIds(Arrays.asList(roles));
                    if (!ids.isEmpty()) ids.add(CLUSTER_MENU_ID);
                    return ids;
                }
            }
            if (row.get("menu_ids") == null) return Collections.emptySet();
            Set<Long> out = new HashSet<>();
            for (long id : JSON.readValue(String.valueOf(row.get("menu_ids")), long[].class)) out.add(id);
            if (!out.isEmpty()) {
                out.add(CLUSTER_MENU_ID);
                Set<Long> socialIds = catalog.idsOfApp(4);
                if (out.stream().anyMatch(socialIds::contains)) out.add(AI_INCIDENT_SOCIAL_MENU_ID);
                Set<Long> platformIds = catalog.idsOfApp(15);
                if (out.stream().anyMatch(platformIds::contains)) {
                    out.add(AI_INCIDENT_MENU_ID);
                    out.add(AI_SKILL_MENU_ID);
                }
            }
            return out;
        } catch (Exception e) {
            return Collections.emptySet();   // 快照损坏：宁可什么都不给，也不要放开
        }
    }

    /**
     * 前端用来决定「项目切换」类入口（云手机、platform）是否显示的授权码（菜单上的 perms 字符串）。
     * 企业账号：OneCloud 授予它的菜单的 perms；个人账号：平台不允许个人令牌读权限快照，查不到就一律不授予这类入口，
     * 只给出社媒项目里普通菜单的 perms（排除「项目切换」类）。
     */
    /** 个人账号在 OneCloud 里被分配的角色 id（登录时从 /app/me 读到，存在 cloud_identity.roles）。 */
    public Set<String> roles(Long localUserId) {
        List<String> rows = jdbc.query("SELECT roles FROM cloud_identity WHERE local_user_id = ? LIMIT 1", (rs, i) -> rs.getString(1), localUserId);
        if (rows.isEmpty() || rows.get(0) == null) return Collections.emptySet();
        try {
            return new HashSet<>(Arrays.asList(JSON.readValue(rows.get(0), String[].class)));
        } catch (Exception e) {
            return Collections.emptySet();
        }
    }

    public Set<String> grants(Long localUserId) {
        Set<Long> allowed = allowedIds(localUserId);
        if (allowed == null || allowed.isEmpty()) return new LinkedHashSet<>();
        return catalog.permsOf(allowed);
    }

    /** 被授予了 platform 项目（app 15）的菜单。 */
    public boolean hasPlatform(Long localUserId) {
        Set<Long> allowed = allowedIds(localUserId);
        return allowed != null && !allowed.isEmpty() && catalog.anyInApp(allowed, 15);
    }

    public List<SysMenu> filter(List<SysMenu> tree, Long localUserId) {
        Set<Long> allowed = allowedIds(localUserId);
        return allowed == null ? tree : prune(tree, allowed);
    }

    private static List<SysMenu> prune(List<SysMenu> nodes, Set<Long> allowed) {
        List<SysMenu> out = new ArrayList<>();
        if (nodes == null) return out;
        for (SysMenu m : nodes) {
            List<SysMenu> kids = prune(m.getChildren(), allowed);
            if (allowed.contains(m.getMenuId()) || !kids.isEmpty()) {
                m.setChildren(kids);
                out.add(m);
            }
        }
        return out;
    }
}
