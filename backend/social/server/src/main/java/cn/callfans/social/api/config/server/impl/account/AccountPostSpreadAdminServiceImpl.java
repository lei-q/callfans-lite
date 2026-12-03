package cn.callfans.social.api.config.server.impl.account;

import cn.callfans.social.api.config.api.dto.account.AccountPostSpareaQueryDTO;
import cn.callfans.social.api.config.api.dto.account.AccountPostSpareaSaveDTO;
import cn.callfans.social.api.config.api.repository.AccountPostSpreadDetRepository;
import cn.callfans.social.api.config.api.repository.AccountPostSpreadRepository;
import cn.callfans.social.api.config.api.repository.AccountPostTaskDetRepository;
import cn.callfans.social.api.config.api.repository.AccountPostTaskRepository;
import cn.callfans.social.api.config.api.service.account.AccountPostSpreadAdminService;
import cn.callfans.social.api.config.api.vo.post.AccountPostSpreadDetVO;
import cn.callfans.social.api.config.api.vo.post.AccountPostSpreadDetailVO;
import cn.callfans.social.api.config.api.vo.post.AccountPostSpreadVO;
import cn.callfans.social.api.config.api.vo.post.AccountPostTaskDetatilVO;
import cn.callfans.social.api.config.api.entities.AccountPostSpreadDet;
import cn.callfans.social.api.config.api.entities.AccountPostTask;
import cn.callfans.social.api.config.api.entities.AccountPostTaskDet;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import java.util.Objects;


/**
 * @author lay
 */
@Service
@DS(DB.CS)

public class AccountPostSpreadAdminServiceImpl implements AccountPostSpreadAdminService {
    @Resource
    private AccountPostSpreadRepository accountPostSpreadRepository;

    @Resource
    private AccountPostTaskRepository accountPostTaskRepository;

    @Resource
    private AccountPostTaskDetRepository accountPostTaskDetRepository;

    @Resource
    private AccountPostSpreadDetRepository accountPostSpreadDetRepository;


    @Override
    public AccountPostSpreadDetailVO detail(String postTaskId, String accountId) {
        AccountPostSpreadDetailVO accountPostSpreadDetailVO = new AccountPostSpreadDetailVO();

        AccountPostTaskDet accountPostTaskDet = accountPostTaskDetRepository.getOne(Wrappers.lambdaQuery(AccountPostTaskDet.class)
                .eq(AccountPostTaskDet::getPostTaskId, postTaskId)
                .eq(AccountPostTaskDet::getAccountId, accountId));
        if (Objects.nonNull(accountPostTaskDet)) {

            AccountPostTaskDetatilVO accountPostTaskDetatilVO = new AccountPostTaskDetatilVO();
            accountPostTaskDetatilVO.setCreateTime(accountPostTaskDet.getCreateTime());
            accountPostTaskDetatilVO.setStatus(accountPostTaskDet.getStatus());
            accountPostTaskDetatilVO.setStartTime(accountPostTaskDet.getStartTime());
            accountPostTaskDetatilVO.setEndTime(accountPostTaskDet.getEndTime());
            accountPostTaskDetatilVO.setAccountId(accountPostTaskDet.getAccountId());
            accountPostTaskDetatilVO.setAppAccount(accountPostTaskDet.getAppAccount());

            AccountPostTask accountPostTask = accountPostTaskRepository.getById(accountPostTaskDet.getPostTaskId());
            if (Objects.nonNull(accountPostTask)) {
                accountPostTaskDetatilVO.setId(accountPostTask.getId());
                accountPostTaskDetatilVO.setAppName(accountPostTask.getAppName());
                accountPostTaskDetatilVO.setJobName(accountPostTask.getJobName());
                accountPostTaskDetatilVO.setHeadline(accountPostTask.getHeadline());
                accountPostTaskDetatilVO.setIntervalDuration(accountPostTask.getIntervalDuration());
            }

            accountPostSpreadDetailVO.setPostTaskVO(accountPostTaskDetatilVO);
        }

        AccountPostSpreadDet accountPostSpreadDet = accountPostSpreadDetRepository.getOne(Wrappers.lambdaQuery(AccountPostSpreadDet.class)
                .eq(AccountPostSpreadDet::getPostTaskId, postTaskId)
                .eq(AccountPostSpreadDet::getAccountId, accountId));

        if (Objects.nonNull(accountPostSpreadDet)) {

            AccountPostSpreadDetVO accountPostSpreadDetVO = AccountPostSpreadDetVO.convert2Dto(accountPostSpreadDet, AccountPostSpreadDetVO.class);
            accountPostSpreadDetailVO.setPostSpreadVO(accountPostSpreadDetVO);
        }

        return accountPostSpreadDetailVO;
    }

    @Override
    public IPage<AccountPostSpreadVO> pageAccountList(AccountPostSpareaQueryDTO accountPostSpareaQueryDTO) {
        accountPostSpreadRepository.pageList(accountPostSpareaQueryDTO, accountPostSpread -> AccountPostSpreadVO.convert2Dto(accountPostSpread, AccountPostSpreadVO.class));
        return null;
    }

    @Override
    public boolean save(AccountPostSpareaSaveDTO accountPostSpareaSaveDTO) {
        return accountPostSpreadRepository.saveOrUpdate(accountPostSpareaSaveDTO.toEntity());
    }
}
