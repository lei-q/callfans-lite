package cn.callfans.admin.social.controller.admin.account.user;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.user.*;
import cn.callfans.social.api.config.api.service.account.user.UserService;
import cn.callfans.social.api.config.api.vo.user.AccountListVO;
import cn.callfans.social.api.config.api.vo.user.UserAccountPageVO;
import cn.callfans.social.api.config.api.vo.user.UserListVO;
import cn.callfans.social.api.config.api.vo.user.UserPageVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 社媒账号管理前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/accounts")
public class UserAccountController {
    @Resource
    private UserService userService;

    /**
     * 查询应用账号分页
     *
     * @param dto 分页查询参数
     * @return 结果
     */
    @PostMapping("/page")
    public AjaxResult<Page<UserAccountPageVO>> findAccountPage(@RequestBody AccountPageDTO dto, HttpServletRequest request) {
        Page<UserAccountPageVO> page = userService.findPage(dto, request);
        return AjaxResult.success(page);
    }

    /**
     * 查询用户分页
     *
     * @param dto 分页查询参数
     * @return 结果
     */
    @PostMapping("/users/page")
    public AjaxResult<Page<UserPageVO>> findUserPage(@RequestBody UserPageDTO dto, HttpServletRequest request) {
        Page<UserPageVO> page = userService.findUserPage(dto, request);
        return AjaxResult.success(page);
    }

    /**
     * 绑定账号
     *
     * @param dto     绑定参数
     * @param request 请求
     * @return 结果
     */
    @PostMapping("/band")
    public AjaxResult<?> bandAccount(@RequestBody AccountBandUserDTO dto, HttpServletRequest request) {
        userService.bandAccount(dto, request);
        return AjaxResult.success();
    }

    /**
     * 根据账号id查用户
     *
     * @param dto 查询参数
     * @return 结果
     */
    @PostMapping("/users")
    public AjaxResult<List<UserListVO>> selectUsersByAccountIds(@RequestBody UserListDTO dto, HttpServletRequest request) {
        List<UserListVO> users = userService.selectUsersByAccountIds(dto, request);
        return AjaxResult.success(users);
    }

    /**
     * 根据用户id查账号
     *
     * @param dto 查询参数
     * @return 结果
     */
    @PostMapping
    public AjaxResult<List<AccountListVO>> selectAccountsByUserIds(@RequestBody AccountListDTO dto, HttpServletRequest request) {
        List<AccountListVO> accounts = userService.selectAccountsByUserIds(dto, request);
        return AjaxResult.success(accounts);
    }
}
