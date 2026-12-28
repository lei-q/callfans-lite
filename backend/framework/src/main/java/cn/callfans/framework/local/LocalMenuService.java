package cn.callfans.framework.local;

import cn.callfans.commons.core.domain.entity.SysMenu;
import cn.callfans.commons.core.domain.entity.SystemApp;
import cn.callfans.commons.local.ISysMenuService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.*;

/**
 * 菜单目录：随安装包发布的只读资源 {@code lite/menus.json}（由 scripts/export_menus.py 从 sys_menu.csv 导出），不存本机数据库表。
 * 谁能看到哪些菜单由 OneCloud 的权限决定（LiteMenuAccess）；这里只负责「菜单长什么样、挂在哪」——
 * 这些结构信息放不进 OneCloud 的权限码里。
 */
@Service
public class LocalMenuService implements ISysMenuService {
    private List<MenuDef> catalog = List.of();
    private Map<Long, MenuDef> byId = Map.of();
    private final ObjectProvider<JdbcTemplate> jdbcProvider;

    public LocalMenuService(ObjectProvider<JdbcTemplate> jdbcProvider) { this.jdbcProvider = jdbcProvider; }

    /** 社媒中心（动态应用菜单挂在它下面）。 */
    static final long SOCIAL_ROOT = 2026L;
    /** 动态菜单号区间 [7e15, 8e15)：在 JS 安全整数范围内（前端把菜单号当 number 用），且不会和随包菜单（4 位数）冲突。 */
    private static final long DYN_BASE = 7_000_000_000_000_000L;
    private static final long DYN_SPAN = 1_000_000_000_000_000L;

    /** 应用 id → 动态菜单号（OneCloud 权限码就是 lite.menu.<这个号>）。 */
    public static long dynamicMenuId(long appId) { return DYN_BASE + Math.floorMod(appId, DYN_SPAN); }
    public static String permissionCode(long appId) { return "lite.menu." + dynamicMenuId(appId); }

    /** 动态菜单：Platform 里新增、随包菜单目录里没有的应用。onecloudEnabled 是「个人账号」用的开关。 */
    public record DynamicApp(long appId, long menuId, boolean onecloudEnabled, MenuDef def) { }

    public List<DynamicApp> dynamicApps() {
        JdbcTemplate jdbc = jdbcProvider.getIfAvailable();
        if (jdbc == null) return List.of();
        Set<String> known = new HashSet<>();
        for (MenuDef d : catalog) if (d.originId() != null && !d.originId().isEmpty()) known.add(d.originId());
        List<DynamicApp> out = new ArrayList<>();
        try {
            for (Map<String, Object> r : jdbc.queryForList("SELECT id, application_name, application_status, logo_path, order_num, onecloud_enabled FROM social_application_management WHERE deleted = 0")) {
                String id = String.valueOf(r.get("id"));
                if (known.contains(id)) continue;
                long appId = Long.parseLong(id), mid = dynamicMenuId(appId);
                String name = String.valueOf(r.get("application_name"));
                int st = r.get("application_status") == null ? 0 : ((Number) r.get("application_status")).intValue();
                int ord = r.get("order_num") == null ? 0 : ((Number) r.get("order_num")).intValue();
                String logo = r.get("logo_path") == null ? "" : String.valueOf(r.get("logo_path"));
                boolean en = r.get("onecloud_enabled") != null && ((Number) r.get("onecloud_enabled")).intValue() == 1;
                out.add(new DynamicApp(appId, mid, en, new MenuDef(mid, SOCIAL_ROOT, 4L, name, "", "", "", "", ord, "/Account/" + id, "/Account", "",
                        "1", "0", "C", "0", String.valueOf(st), "account:" + id, "#", logo, id)));
            }
        } catch (Exception ignored) { /* 表/列不存在（老库迁移前）：当作没有动态应用 */ }
        return out;
    }

    /** 全部菜单定义 = 随包目录 + 动态应用。 */
    private List<MenuDef> all() {
        List<DynamicApp> dyn = dynamicApps();
        if (dyn.isEmpty()) return catalog;
        List<MenuDef> out = new ArrayList<>(catalog);
        for (DynamicApp d : dyn) out.add(d.def());
        return out;
    }

    /** 目录里的一项（与 menus.json 字段一一对应）。 */
    public record MenuDef(long menuId, long parentId, Long appId, String menuName, String menuNameZhTw, String menuNameEnUs,
                          String menuNameViVn, String menuNameThTh, int orderNum, String path, String component, String query,
                          String isFrame, String isCache, String menuType, String visible, String status, String perms,
                          String icon, String logoPath, String originId) { }

    @PostConstruct
    void load() throws Exception {
        try (InputStream in = new ClassPathResource("lite/menus.json").getInputStream()) {
            catalog = List.of(new ObjectMapper().configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                    .readValue(in, MenuDef[].class));
        }
        Map<Long, MenuDef> m = new HashMap<>();
        for (MenuDef d : catalog) m.put(d.menuId(), d);
        byId = m;
    }

    public List<MenuDef> catalog() { return catalog; }

    /** 按菜单号查定义（随包菜单 + 动态应用），不存在返回 null。 */
    public MenuDef find(long menuId) {
        MenuDef d = byId.get(menuId);
        if (d != null) return d;
        for (DynamicApp a : dynamicApps()) if (a.menuId() == menuId) return a.def();
        return null;
    }

    /** 按当前请求语言显示菜单名。 */
    public String displayName(MenuDef d) {
        return d == null ? "" : localized(LocaleContextHolder.getLocale(), d);
    }

    /** 给定菜单 id 集合里，属于某个应用（4 社媒 / 15 platform）的 id。 */
    public Set<Long> idsOfApp(long appId) {
        Set<Long> out = new HashSet<>();
        for (MenuDef d : catalog) if (d.appId() != null && d.appId() == appId) out.add(d.menuId());
        return out;   // 动态应用不在这里：它们必须经 OneCloud 授权（见 LiteMenuAccess）
    }

    /** 这些菜单上配置的权限标识（perms）。 */
    public Set<String> permsOf(Collection<Long> ids) {
        Set<String> out = new LinkedHashSet<>();
        Map<Long, MenuDef> lookup = new HashMap<>(byId);
        for (DynamicApp d : dynamicApps()) lookup.put(d.menuId(), d.def());
        for (Long id : ids) {
            MenuDef d = lookup.get(id);
            if (d != null && d.perms() != null && !d.perms().isEmpty()) out.add(d.perms());
        }
        return out;
    }

    public boolean anyInApp(Collection<Long> ids, long appId) {
        for (Long id : ids) {
            MenuDef d = byId.get(id);
            if (d != null && d.appId() != null && d.appId() == appId) return true;
        }
        return false;
    }

    @Override
    public List<SysMenu> displayMenu(Long appId, Long userId) {
        Locale locale = LocaleContextHolder.getLocale();
        List<SysMenu> menus = new ArrayList<>();
        // 被停用的菜单（订单中心、资源采购…）连同它的所有下级一起不显示，否则下级会被错当成顶级菜单
        List<MenuDef> catalog = all();
        Set<Long> disabled = new HashSet<>();
        for (MenuDef d : catalog) if ("1".equals(d.status())) disabled.add(d.menuId());
        boolean grew = true;
        while (grew) {
            grew = false;
            for (MenuDef d : catalog) if (disabled.contains(d.parentId()) && disabled.add(d.menuId())) grew = true;
        }
        for (MenuDef d : catalog) {
            if (appId != null && !appId.equals(d.appId())) continue;
            if (disabled.contains(d.menuId())) continue;
            SysMenu m = new SysMenu();
            m.setMenuId(d.menuId()); m.setParentId(d.parentId()); m.setAppId(d.appId());
            m.setMenuName(localized(locale, d)); m.setOrderNum(d.orderNum());
            m.setPath(d.path()); m.setComponent(d.component()); m.setQuery(d.query());
            m.setIsFrame(d.isFrame()); m.setIsCache(d.isCache()); m.setMenuType(d.menuType());
            m.setVisible(d.visible()); m.setStatus(d.status()); m.setPerms(d.perms());
            m.setIcon(d.icon()); m.setLogoPath(d.logoPath()); m.setOriginId(d.originId());
            SystemApp meta = new SystemApp();
            if (d.originId() != null && !d.originId().isEmpty()) meta.setOriginId(d.originId());
            meta.setTitle(m.getMenuName());
            m.setMeta(meta);
            menus.add(m);
        }
        return buildTree(menus);
    }

    private static String pick(String localized, String fallback) { return localized != null && !localized.isEmpty() ? localized : fallback; }

    private static String localized(Locale locale, MenuDef d) {
        String lang = locale.getLanguage();
        if ("en".equals(lang)) return pick(d.menuNameEnUs(), d.menuName());
        if ("zh".equals(lang) && "TW".equalsIgnoreCase(locale.getCountry())) return pick(d.menuNameZhTw(), d.menuName());
        if ("vi".equalsIgnoreCase(lang)) return pick(d.menuNameViVn(), d.menuName());
        if ("th".equalsIgnoreCase(lang)) return pick(d.menuNameThTh(), d.menuName());
        return d.menuName();
    }

    private static List<SysMenu> buildTree(List<SysMenu> menus) {
        Map<Long, SysMenu> byId = new HashMap<>();
        for (SysMenu m : menus) byId.put(m.getMenuId(), m);
        List<SysMenu> roots = new ArrayList<>();
        for (SysMenu m : menus) {
            SysMenu parent = byId.get(m.getParentId());
            if (parent == null) roots.add(m);
            else {
                if (parent.getChildren() == null) parent.setChildren(new ArrayList<>());
                parent.getChildren().add(m);
            }
        }
        return roots;
    }
}
