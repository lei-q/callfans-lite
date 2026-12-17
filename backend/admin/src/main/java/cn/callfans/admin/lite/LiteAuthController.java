package cn.callfans.admin.lite;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.core.domain.entity.SysMenu;
import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.local.ISysMenuService;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.framework.web.service.SysPermissionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

/**
 * 登录之后前端要的两个接口：当前用户信息、菜单树。
 * 登录本身由 OneCloud 平台账号完成（LiteCloudAuthController）；菜单可见范围由 OneCloud 的权限决定（LiteMenuAccess）。
 */
@RestController
@RequestMapping("/auth")
public class LiteAuthController {
    @Autowired
    private SysPermissionService permissionService;
    @Autowired
    private ISysMenuService menuService;
    @Autowired
    private LiteMenuAccess menuAccess;
    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired(required = false)
    private cn.callfans.admin.lite.team.LiteTeamHostService teamHosts;

    public static class UserInfo<T> extends AjaxResult<T> {
        private SysUser user;
        private Set<String> roles;
        private Set<String> permissions;
        /** OneCloud 授予的授权码（决定「云手机」「platform」等项目切换入口是否显示；与后端权限校验用的 permissions 分开） */
        private Set<String> grants;
        private boolean platform;
        /** 当前登录身份的门户：consumer（个人）/ business（企业）。企业才显示分配入口 */
        private String realm;
        /** 团队共享：当前用户是否正在查看某台主机的数据（active / teamName / hostUrl / permission） */
        private java.util.Map<String, Object> hostMode;
        public java.util.Map<String, Object> getHostMode() { return hostMode; }
        public void setHostMode(java.util.Map<String, Object> hostMode) { this.hostMode = hostMode; }
        public SysUser getUser() { return user; }
        public void setUser(SysUser user) { this.user = user; }
        public Set<String> getRoles() { return roles; }
        public void setRoles(Set<String> roles) { this.roles = roles; }
        public Set<String> getGrants() { return grants; }
        public void setGrants(Set<String> grants) { this.grants = grants; }
        public boolean isPlatform() { return platform; }
        public void setPlatform(boolean platform) { this.platform = platform; }
        public String getRealm() { return realm; }
        public void setRealm(String realm) { this.realm = realm; }
        public Set<String> getPermissions() { return permissions; }
        public void setPermissions(Set<String> permissions) { this.permissions = permissions; }
    }

    /** 获取当前用户信息 */
    @GetMapping(value = {"/getInfo", "/getInfo/"})
    public UserInfo<?> getInfo() {
        SysUser user = SecurityUtils.getLoginUser().getUser();
        // 显示的是登录的平台账号，而不是本机用户表里那个旧的「admin」（本机用户 user_id=1 只是承载数据的壳）
        java.util.List<java.util.Map<String, Object>> idn = jdbc.queryForList("SELECT username, display_name, realm FROM cloud_identity WHERE local_user_id = ? ORDER BY last_login_at DESC LIMIT 1", user.getUserId());
        if (!idn.isEmpty()) {
            Object dn = idn.get(0).get("display_name"), un = idn.get(0).get("username");
            if (dn != null && !String.valueOf(dn).isBlank()) user.setNickName(String.valueOf(dn));
            if (un != null && !String.valueOf(un).isBlank()) user.setUserName(String.valueOf(un));
        }
        UserInfo<?> info = AjaxResult.success(UserInfo.class);
        info.setUser(user);
        info.setRoles(permissionService.getRolePermission(user));
        info.setPermissions(permissionService.getMenuPermission(user));
        if (!idn.isEmpty() && idn.get(0).get("realm") != null) info.setRealm(String.valueOf(idn.get(0).get("realm")));
        info.setGrants(menuAccess.grants(user.getUserId()));
        info.setPlatform(menuAccess.hasPlatform(user.getUserId()));
        java.util.Map<String, Object> hostMode = new java.util.LinkedHashMap<>();
        hostMode.put("active", false);
        if (teamHosts != null) {
            var h = teamHosts.activeFor(user.getUserId());
            if (h != null) {
                hostMode.put("active", true);
                hostMode.put("teamName", h.teamName());
                hostMode.put("hostUrl", h.hostUrl());
                hostMode.put("permission", h.permission());
            }
        }
        info.setHostMode(hostMode);
        return info;
    }

    /** 某个应用的菜单树；企业账号只保留 OneCloud 授予它的菜单。 */
    @GetMapping("/system/menu/{appId}/tree")
    public AjaxResult<List<SysMenu>> menuTree(@PathVariable("appId") Long appId) {
        Long userId = SecurityUtils.getUserId();
        return AjaxResult.success(menuAccess.filter(menuService.displayMenu(appId, userId), userId));
    }
}
