package cn.callfans.admin.social.controller.admin.suite;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.social.api.config.api.dto.suite.SuiteDelDTO;
import cn.callfans.social.api.config.api.dto.suite.SuiteUpdDTO;
import cn.callfans.social.api.config.api.repository.AccountSuiteRepository;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/**
 * 账号分组关联表 前端控制器
 *
 * @author Harman/Kardon
 * @since 2025-02-26
 */
@RestController
@RequestMapping("/social/account-suite")
public class AccountSuiteController {

    private static final Logger logger = LoggerFactory.getLogger(AccountSuiteController.class);

    @Resource
    private AccountSuiteRepository accountSuiteRepository;

    /**
     * 更新账号分组
     *
     * @param dto 账号分组更新参数
     * @return 更新后的分组编号
     */
    @PostMapping("/update")
    public AjaxResult<String> update(@Validated @RequestBody SuiteUpdDTO dto) {
        logger.info("开始更新账号分组信息");
        return AjaxResult.success(null, accountSuiteRepository.updateAccSuite(dto));
    }

    /**
     * 删除账号分组信息
     *
     * @param dto 分组id列表
     * @return 操作结果
     */
    @DeleteMapping("/del")
    public AjaxResult del(@Validated @RequestBody SuiteDelDTO dto) {
        logger.info("开始删除账号分组信息");
        accountSuiteRepository.removeSuiteAccByIds(dto.getSuiteIds());
        logger.info("删除账号分组信息结束");
        return AjaxResult.success();
    }

    /**
     * 增加账号到分组
     *
     * @param dto 分组新增账号参数
     * @return 操作结果
     */
    @PostMapping("/add")
    public AjaxResult addAccountToSuite(@RequestBody SuiteUpdDTO dto) {
        return AjaxResult.success(this.accountSuiteRepository.addSuiteAcc(dto));
    }
}
