package cn.callfans.framework.local;

import cn.callfans.commons.core.domain.entity.SysMenu;
import cn.callfans.commons.core.domain.entity.SystemApp;
import cn.callfans.commons.local.ISysMenuService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.io.ClassPathResource;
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

    /** 给定菜单 id 集合里，属于某个应用（4 社媒 / 15 platform）的 id。 */
    public Set<Long> idsOfApp(long appId) {
        Set<Long> out = new HashSet<>();
        for (MenuDef d : catalog) if (d.appId() != null && d.appId() == appId) out.add(d.menuId());
        return out;
    }

    /** 这些菜单上配置的权限标识（perms）。 */
    public Set<String> permsOf(Collection<Long> ids) {
        Set<String> out = new LinkedHashSet<>();
        for (Long id : ids) {
            MenuDef d = byId.get(id);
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
