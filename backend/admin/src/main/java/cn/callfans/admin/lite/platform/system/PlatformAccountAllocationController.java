package cn.callfans.admin.lite.platform.system;

import cn.callfans.admin.lite.LiteCloudTokens;
import cn.callfans.admin.lite.platform.LitePlatformUsers;
import cn.callfans.admin.social.controller.admin.account.user.UserAccountController;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.user.AccountBandUserDTO;
import cn.callfans.social.api.config.api.dto.user.AccountListDTO;
import cn.callfans.social.api.config.api.dto.user.AccountPageDTO;
import cn.callfans.social.api.config.api.dto.user.UserListDTO;
import cn.callfans.social.api.config.api.dto.user.UserPageDTO;
import jakarta.servlet.http.HttpServletRequest;

import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    private static final Logger log = LoggerFactory.getLogger(PlatformAccountAllocationController.class);
    private final UserAccountController accounts;
    private final LiteCloudTokens tokens;
    private final LitePlatformUsers platformUsers;

    public PlatformAccountAllocationController(UserAccountController accounts, LiteCloudTokens tokens, LitePlatformUsers platformUsers) {
        this.accounts = accounts;
        this.tokens = tokens;
        this.platformUsers = platformUsers;
    }

    @PostMapping("/page")
    public AjaxResult<?> accountPage(@RequestBody AccountPageDTO dto, HttpServletRequest request) {
        return accounts.findAccountPage(dto, request);
    }

    /**
     * 分配弹窗右侧的用户目录：企业账号从 OneCloud（GET /api/v1/access/users）取，并映射成本机用户；
     * 个人账号直接使用本机 sys_user 用户目录。
     */
    @PostMapping("/users/page")
    public AjaxResult<?> userPage(@RequestBody UserPageDTO dto, HttpServletRequest request) {
        if (tokens.isBusiness()) {
            try {
                List<Map<String, Object>> rows = platformUsers.ensureLocal(platformUsers.fetchCached());
                String kw = dto.getKeyword();
                if (kw != null && !kw.isBlank()) {
                    String k = kw.trim().toLowerCase();
                    rows = rows.stream().filter(r -> (r.get("userName") + " " + r.get("nickName") + " " + r.get("email")).toLowerCase().contains(k)).toList();
                }
                long current = Math.max(1, dto.getCurrent());
                long size = dto.getSize() <= 0 ? 20 : dto.getSize();
                int from = (int) Math.min(rows.size(), (current - 1) * size);
                int to = (int) Math.min(rows.size(), from + size);
                com.baomidou.mybatisplus.extension.plugins.pagination.Page<Map<String, Object>> page =
                        new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(current, size, rows.size());
                page.setRecords(rows.subList(from, to));
                return AjaxResult.success(page);
            } catch (Exception e) {
                // 企业用户以平台为准：拿不到就返回空列表（不再退回本机用户表）
                log.warn("平台用户目录不可用：{}", e.getMessage());
                com.baomidou.mybatisplus.extension.plugins.pagination.Page<Map<String, Object>> empty =
                        new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(Math.max(1, dto.getCurrent()), dto.getSize() <= 0 ? 20 : dto.getSize(), 0);
                return AjaxResult.success(empty);
            }
        }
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
