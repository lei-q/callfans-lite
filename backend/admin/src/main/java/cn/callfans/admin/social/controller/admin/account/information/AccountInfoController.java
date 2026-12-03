package cn.callfans.admin.social.controller.admin.account.information;

import cn.callfans.commons.annotation.DataScope;
import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.account.AccountInfoDeleteDTO;
import cn.callfans.social.api.config.api.dto.account.AccountInfoPageDto;
import cn.callfans.social.api.config.api.dto.account.AccountInfoSyncCancelDTO;
import cn.callfans.social.api.config.api.vo.AccountInfoVO;
import cn.callfans.social.api.config.api.service.IAccountInfoService;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

/**
 * 同步信息前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/account/info")
public class AccountInfoController {

    @Resource
    private IAccountInfoService accountInformationSynService;

    /**
     * 账号信息同步分页
     *
     * @param accountInfoPageDto 分页请求参数
     * @return 结果
     */
    @DataScope
    @PostMapping("/page")
    public AjaxResult<Page<AccountInfoVO>> findPage(@RequestBody AccountInfoPageDto accountInfoPageDto) {
        Page<AccountInfoVO> page = accountInformationSynService.findPage(accountInfoPageDto);
        return AjaxResult.success(page);
    }

    /**
     * 删除账号信息
     *
     * @param accountInfoDeleteDTO 删除请求参数
     * @return 结果
     */
    @DeleteMapping
    public AjaxResult<?> deleteAccountInfo(@RequestBody AccountInfoDeleteDTO accountInfoDeleteDTO) {
        accountInformationSynService.deleteAccountInfo(accountInfoDeleteDTO.getTaskIds());
        return AjaxResult.success();
    }


    /**
     * 取消任务
     *
     * @param accountInfoSyncCancelDTO 取消任务参数
     * @return 结果
     */
    @PostMapping("/cancel")
    public AjaxResult<?> cancel(@RequestBody AccountInfoSyncCancelDTO accountInfoSyncCancelDTO) {
        accountInformationSynService.cancelTask(accountInfoSyncCancelDTO);
        return AjaxResult.success();
    }

}
