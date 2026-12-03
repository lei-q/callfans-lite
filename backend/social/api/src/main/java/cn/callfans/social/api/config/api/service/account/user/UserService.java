package cn.callfans.social.api.config.api.service.account.user;

import cn.callfans.social.api.config.api.dto.user.*;
import cn.callfans.social.api.config.api.vo.user.AccountListVO;
import cn.callfans.social.api.config.api.vo.user.UserAccountPageVO;
import cn.callfans.social.api.config.api.vo.user.UserListVO;
import cn.callfans.social.api.config.api.vo.user.UserPageVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;

public interface UserService {
    /**
     * 查询应用账号分页
     *
     * @param dto 分页查询参数
     * @return 结果
     */
    Page<UserAccountPageVO> findPage(AccountPageDTO dto, HttpServletRequest request);

    /**
     * 查询用户分页
     *
     * @param dto 分页查询参数
     * @return 结果
     */
    Page<UserPageVO> findUserPage(UserPageDTO dto, HttpServletRequest request);

    /**
     * 账号绑定用户
     *
     * @param dto 绑定参数
     */
    void bandAccount(AccountBandUserDTO dto, HttpServletRequest request);

    /**
     * 根据账号ID查询用户
     *
     * @param dto 查询参数
     * @return 用户列表
     */
    List<UserListVO> selectUsersByAccountIds(UserListDTO dto, HttpServletRequest request);

    /**
     * 根据用户ID查询账号
     *
     * @param dto 查询参数
     * @return 账号列表
     */
    List<AccountListVO> selectAccountsByUserIds(AccountListDTO dto, HttpServletRequest request);
}
