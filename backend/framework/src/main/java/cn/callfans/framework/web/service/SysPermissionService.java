package cn.callfans.framework.web.service;

import cn.callfans.commons.core.domain.entity.SysUser;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;

/**
 * 用户权限：登录身份来自 OneCloud 平台账号，映射到本机的唯一用户（user_id=1，超级管理员）。
 * 本机不再有角色体系；菜单可见范围由 OneCloud 的权限决定（LiteMenuAccess）。
 */
@Component
public class SysPermissionService {
    public Set<String> getRolePermission(SysUser user) {
        Set<String> roles = new HashSet<>();
        if (user != null && user.isAdmin()) roles.add("admin");
        return roles;
    }

    public Set<String> getMenuPermission(SysUser user) {
        Set<String> perms = new HashSet<>();
        if (user != null && user.isAdmin()) perms.add("*:*:*");
        return perms;
    }
}
