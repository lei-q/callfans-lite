package cn.callfans.admin.lite.platform.system;

import cn.callfans.admin.social.controller.admin.account.user.UserAccountController;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.user.AccountBandUserDTO;
import cn.callfans.social.api.config.api.dto.user.AccountListDTO;
import cn.callfans.social.api.config.api.dto.user.AccountPageDTO;
import cn.callfans.social.api.config.api.dto.user.UserListDTO;
import cn.callfans.social.api.config.api.dto.user.UserPageDTO;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Platform「社媒账号」（为社媒账号分配系统用户 / 为系统用户分配社媒账号）：路径与 platform 的 {@code /accounts/**} 一致。
 * 账号、用户（sys_user）、账号-用户关系表（social_user_account）都在本机库，复用本机的绑定逻辑。
 */
@RestController
@RequestMapping("/platform/accounts")
public class PlatformAccountAllocationController {
    private final UserAccountController accounts;

    public PlatformAccountAllocationController(UserAccountController accounts) {
        this.accounts = accounts;
    }

    @PostMapping("/page")
    public AjaxResult<?> accountPage(@RequestBody AccountPageDTO dto, HttpServletRequest request) {
        return accounts.findAccountPage(dto, request);
    }

    @PostMapping("/users/page")
    public AjaxResult<?> userPage(@RequestBody UserPageDTO dto, HttpServletRequest request) {
        return accounts.findUserPage(dto, request);
    }

    @PostMapping("/band")
    public AjaxResult<?> band(@RequestBody AccountBandUserDTO dto, HttpServletRequest request) {
        return accounts.bandAccount(dto, request);
    }

    @PostMapping("/users")
    public AjaxResult<?> usersByAccounts(@RequestBody UserListDTO dto, HttpServletRequest request) {
        return accounts.selectUsersByAccountIds(dto, request);
    }

    @PostMapping
    public AjaxResult<?> accountsByUsers(@RequestBody AccountListDTO dto, HttpServletRequest request) {
        return accounts.selectAccountsByUserIds(dto, request);
    }
}
