package cn.callfans.commons.local;

import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.entity.SysUsers;

import java.util.List;

/**
 * 本机用户查询（只读，够业务模块查「创建人 / 负责人」的名字用）。
 * 原来的 SSO 用户体系（注册、角色、部门、岗位、改密…）已整体移除：登录和菜单权限统一由 OneCloud 提供，
 * 本机只保留一个由平台账号映射出来的用户（user_id=1）。
 */
public interface ISysUserService {
    SysUser selectUserById(Long userId);

    SysUser selectUserByUserName(String userName);

    /** 按条件查询（userName/nickName 模糊、status、userId）。 */
    List<SysUser> selectUserList(SysUser user);

    /** 按 id 集合 / 关键字查询，只返回 user_id、nick_name、user_name、status。 */
    List<SysUser> selectUser(SysUsers users);
}
