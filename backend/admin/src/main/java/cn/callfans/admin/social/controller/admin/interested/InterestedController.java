package cn.callfans.admin.social.controller.admin.interested;

import cn.callfans.commons.core.domain.AjaxResult;
import cn.callfans.commons.enums.BusinessCode;
import cn.callfans.social.api.config.api.dto.interes.InterestedOrgDTO;
import cn.callfans.social.api.config.api.dto.interes.InterestedQueryDTO;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.InterestedOrgRepository;
import cn.callfans.social.api.config.api.repository.InterestedRepository;
import cn.callfans.social.api.config.api.service.interested.InterestedManageService;
import cn.callfans.social.api.config.api.vo.InterestedVo;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.AccountInterestedOrg;
import cn.callfans.social.api.config.api.entities.Interested;
import com.baomidou.mybatisplus.core.metadata.IPage;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Objects;

/**
 * 人设管理
 *
 * @author zhuyk
 * @since 2024-05-06
 */
@RestController
@RequestMapping("/social/interested")
public class InterestedController {

    private static final Logger log = LoggerFactory.getLogger(InterestedController.class);

    @Resource
    private InterestedManageService interestedService;
    @Resource
    private InterestedRepository interestedRepository;
    @Resource
    private AccountRepository accountRepository;
    @Resource
    private InterestedOrgRepository orgRepository;

    @Resource
    private MessageSource messageSource;

    /**
     * 获取人设列表分页
     *
     * @param queryDTO 查询条件
     * @return 人设分页结果
     */
//    @DataScope
    @GetMapping("/page")
    @PreAuthorize("@ss.hasPermi('interested:page')")
    public AjaxResult<IPage<InterestedVo>> page(InterestedQueryDTO queryDTO) {
        log.info("获取兴趣列表分页");
        IPage<InterestedVo> interestedVoIPage = interestedService.interestedPage(queryDTO);
        log.info("获取兴趣列表结束");
        return AjaxResult.success(interestedVoIPage);
    }

    /**
     * 为账号设置人设
     *
     * @param dto 人设分配参数
     * @return 设置结果
     */
    @PutMapping("/set")
    public AjaxResult setInterested(@RequestBody InterestedOrgDTO dto) {
        log.info("开始为账号设立人设");
        Account account = accountRepository.getMapper().selectById(dto.getAccountId());
        if (Objects.isNull(account)) {
            log.error("账号信息不存在：【{}】", dto.getAccountId());
            String message = messageSource.getMessage("account.info.not.exists",
                    null, "账号信息不存在", LocaleContextHolder.getLocale());
            return AjaxResult.error(BusinessCode.PARAM_ERROR, message);
        }
        Interested interested = interestedRepository.getMapper().selectById(dto.getInterestedId());
        if (Objects.isNull(interested)) {
            log.error("人设信息不存在：【{}】", dto.getInterestedId());
            String message = messageSource.getMessage("interested.info.not.exists",
                    null, "人设信息不存在", LocaleContextHolder.getLocale());
            return AjaxResult.error(BusinessCode.PARAM_ERROR, message);
        }
        AccountInterestedOrg org = new AccountInterestedOrg();
        org.setInterestedId(interested.getId());
        org.setInterestedName(interested.getInterestedName());
        org.setAccountId(account.getId());
        org.setAppAccount(account.getAppAccount());
        orgRepository.save(org);
        log.info("开始为账号设立人设");
        // TODO 调用RPA TWITTER_SET_BASE_INFO
        log.info("账号设立人设结束");
        return AjaxResult.success();
    }
}
