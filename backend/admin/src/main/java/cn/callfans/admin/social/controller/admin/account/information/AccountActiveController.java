package cn.callfans.admin.social.controller.admin.account.information;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.account.AccountActiveQueryDTO;
import cn.callfans.social.api.config.api.vo.AccountActiveVO;
import cn.callfans.social.api.config.api.service.IAccountActiveService;
import jakarta.annotation.Resource;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 账号活跃度前端控制器
 *
 * @author callfans
 */
@RestController
@RequestMapping("/social/account/active")
public class AccountActiveController {

    @Resource
    private IAccountActiveService accountActiveService;

    /**
     * 根据id查询账号活跃度
     *
     * @param accountActiveQueryDTO 查询参数
     * @return 结果
     */
    @PostMapping
    public AjaxResult<List<AccountActiveVO>> findAccountActive(@RequestBody AccountActiveQueryDTO accountActiveQueryDTO) {
        List<AccountActiveVO> accountActiveVO = accountActiveService.findAccountActive(accountActiveQueryDTO);
        return AjaxResult.success(accountActiveVO);
    }
}
