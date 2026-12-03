package cn.callfans.commons.local;

import cn.callfans.commons.core.domain.entity.SysMenu;

import java.util.List;

/** 菜单查询：菜单定义在本机 sys_menu 表，谁能看到哪些菜单由 OneCloud 的权限决定（见 LiteMenuAccess）。 */
public interface ISysMenuService {
    /** 某个应用的菜单树（含按钮项）；菜单名按当前语言取译名。 */
    List<SysMenu> displayMenu(Long appId, Long userId);
}
