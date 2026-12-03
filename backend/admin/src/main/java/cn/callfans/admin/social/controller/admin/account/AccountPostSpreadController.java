package cn.callfans.admin.social.controller.admin.account;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.account.AccountPostSpareaSaveDTO;
import cn.callfans.social.api.config.api.repository.AccountPostSpreadRepository;
import cn.callfans.social.api.config.api.service.account.AccountPostSpreadAdminService;
import cn.callfans.social.api.config.api.vo.post.AccountPostSpreadDetailVO;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.*;

/**
 * 帖子推广管理
 *
 * @author lay
 * @since 2024-05-12
 */
@RestController
@RequestMapping("/social/postSpread")
public class AccountPostSpreadController {


    @Resource
    private AccountPostSpreadAdminService accountPostSpreadAdminService;

    @Resource
    private AccountPostSpreadRepository accountPostSpreadRepository;

    /**
     * 帖子推广详情
     *
     * @param postTaskId 发帖任务id
     * @param accountId 账号id
     * @return 帖子推广详情
     */
    @GetMapping("/detail")
    public AjaxResult<AccountPostSpreadDetailVO> info(@RequestParam String postTaskId, @RequestParam String accountId){
        AccountPostSpreadDetailVO accountPostSpreadDetailVO = accountPostSpreadAdminService.detail(postTaskId, accountId);

        return AjaxResult.success(accountPostSpreadDetailVO);
    }

    /**
     * 帖子推广参数保存
     *
     * @param accountPostSpareaSaveDTO 帖子推广保存参数
     * @return 操作结果
     */
    @PostMapping("/save")
    public AjaxResult<AccountPostSpreadDetailVO> save(@RequestBody AccountPostSpareaSaveDTO accountPostSpareaSaveDTO){

        accountPostSpreadAdminService.save(accountPostSpareaSaveDTO);

        return AjaxResult.success();
    }

}
