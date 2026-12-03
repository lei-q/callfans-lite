package cn.callfans.framework.web.service;

import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.enums.UserStatus;
import cn.callfans.commons.exception.ServiceException;
import cn.callfans.commons.local.ISysUserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/** 用户详情：只用来给「已通过平台登录的本机用户」构造 LoginUser（不再有本机密码登录）。 */
@Service
public class UserDetailsServiceImpl implements UserDetailsService {
    @Autowired
    private ISysUserService userService;

    @Autowired
    private SysPermissionService permissionService;

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        SysUser user = userService.selectUserByUserName(username);
        if (user == null) throw new ServiceException("用户不存在");
        if (UserStatus.DELETED.getCode().equals(user.getDelFlag())) throw new ServiceException("用户已被删除");
        if (UserStatus.DISABLE.getCode().equals(user.getStatus())) throw new ServiceException("用户已被停用");
        return createLoginUser(user);
    }

    public UserDetails createLoginUser(SysUser user) {
        return new LoginUser(user.getUserId(), user.getDeptId(), user, permissionService.getMenuPermission(user));
    }
}
