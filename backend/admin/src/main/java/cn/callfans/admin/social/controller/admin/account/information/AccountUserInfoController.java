package cn.callfans.admin.social.controller.admin.account.information;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.account.AccountUserInfoDTO;
import cn.callfans.social.api.config.api.dto.account.AccountUserInfoUpdateDTO;
import cn.callfans.social.api.config.api.vo.AccountUserInfoVO;
import cn.callfans.social.api.config.api.service.IAccountUserInfoService;
import jakarta.annotation.Resource;
import org.simpleframework.xml.core.Validate;
import org.springframework.web.bind.annotation.*;

/**
 * 账号用户信息同步修改前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/account/user/info")
public class AccountUserInfoController {

    @Resource
    private IAccountUserInfoService accountUserInfoService;

    /**
     * 同步用户信息
     *
     * @param accountUserInfoDTO 请求参数
     * @return 结果
     */
    @PostMapping
    public AjaxResult<?> syncUserInfo(@RequestBody AccountUserInfoDTO accountUserInfoDTO) {
        accountUserInfoService.syncUserInfo(accountUserInfoDTO);
        return AjaxResult.success();
    }

    /**
     * 更新用户信息
     *
     * @param accountUserInfoUpdateDTO 请求参数
     * @return 结果
     */
    @PostMapping("/update")
    public AjaxResult<?> updateAccountInfo(@Validate @RequestBody AccountUserInfoUpdateDTO accountUserInfoUpdateDTO) {
        accountUserInfoService.updateAccountInfo(accountUserInfoUpdateDTO);
        return AjaxResult.success();
    }

    /**
     * 根据id查询账号信息
     * @param id 账号信息id
     * @return 结果
     */
    @GetMapping("/{id}")
    public AjaxResult<AccountUserInfoVO> getAccountUserInfo(@PathVariable("id") String id) {
        AccountUserInfoVO accountUserInfoVO= accountUserInfoService.getAccountUserInfo(id);
        return AjaxResult.success(accountUserInfoVO);
    }
}
