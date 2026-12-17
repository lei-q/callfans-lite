package cn.callfans.framework.web.service;

import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.utils.LiteAdminRegistry;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;

/**
 * 用户权限：登录身份来自 OneCloud 平台账号，映射到本机的唯一用户（user_id=1，超级管理员）。
 * 本机不再有角色体系；菜单可见范围由 OneCloud 的权限决定（LiteMenuAccess）。
 * <p>
 * Lite 企业版允许一台机器多个本机用户：{@code cloud_identity.member_role = owner/admin} 的用户
 * （由 {@link LiteAdminRegistry} 维护名单）与内置 user_id=1 一样是管理员；普通成员不在此列，
 * 他们的数据范围由各查询按 social_user_account 收窄。
 */
@Component
public class SysPermissionService {
    private static boolean isAdmin(SysUser user) {
        return user != null && (user.isAdmin() || LiteAdminRegistry.isAdmin(user.getUserId()));
    }

    public Set<String> getRolePermission(SysUser user) {
        Set<String> roles = new HashSet<>();
        if (isAdmin(user)) roles.add("admin");
        return roles;
    }

    public Set<String> getMenuPermission(SysUser user) {
        Set<String> perms = new HashSet<>();
        if (isAdmin(user)) perms.add("*:*:*");
        return perms;
    }
}
