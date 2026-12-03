package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.commons.enums.LoginStatusEnum;
import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.dto.account.AccountDTO;
import cn.callfans.social.api.config.api.dto.account.AccountUpdateDTO;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.AccountSuiteRepository;
import cn.callfans.social.api.config.api.repository.ApplicationRepository;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.ApplicationManagement;
import cn.callfans.social.api.config.api.service.IAccountService;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.conditions.update.LambdaUpdateChainWrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;


/**
 * @author lay
 */
@Service
@DS(DB.CS)

public class AccountRepositoryImpl extends BaseRepositoryImpl<Account> implements AccountRepository {

    @Resource
    private IAccountService accountService;

    @Resource
    private MessageSource messageSource;

    @Resource
    private AccountSuiteRepository accountSuiteRepository;

    @Resource
    private ApplicationRepository applicationRepository;


    @Override
    public boolean accountUpload(List<AccountDTO> dtos) {
        List<Account> accounts = new ArrayList<>();
        dtos.forEach(dto -> {
            accounts.add(dto.toEntity());
        });
        if (accountService.saveBatch(accounts)) {
            dtos.clear();
            accounts.forEach(account -> {
                dtos.add(BaseDTO.convert2Dto(account, AccountDTO.class));
            });
        }
        return true;
    }

    @Override
    public List<Account> listAccounts(List<String> accountIds) {
        if (accountIds == null || accountIds.isEmpty()) return new ArrayList<>();
        return accountService.getBaseMapper().selectList(Wrappers.lambdaQuery(Account.class).in(Account::getId, accountIds));
    }

    @Override
    public List<Account> listAccountsByDeviceIds(List<String> deviceIds) {
        if (deviceIds == null || deviceIds.isEmpty()) return new ArrayList<>();
        return accountService.getBaseMapper().selectList(Wrappers.lambdaQuery(Account.class)
                .in(Account::getDeviceId, deviceIds));
    }


    @Override
    public void unbindAccount(Account account) {
        accountService.updateById(Account.builder().deviceId("-").devicePort("-").deviceIp("-")
                .nodeId("-").deviceIdx("-").armId("-").id(account.getId()).deviceAliases("-").loginStatus(LoginStatusEnum.NOT_LOGIN).build());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public String addOrUpdateAccount(AccountUpdateDTO accountDTO) {
        Account account = this.getMapper().selectOne(Wrappers.lambdaQuery(Account.class).eq(StrUtil.isNotEmpty(accountDTO.getAppAccount())
                , Account::getAppAccount, accountDTO.getAppAccount()).eq(Account::getAppId, accountDTO.getAppId()));
        if (Objects.nonNull(account) && !StrUtil.equals(account.getId().toString(), accountDTO.getId())) {
            String message = messageSource.getMessage("account.login.duplicate",
                    null, "登录账号信息重复", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        String accountId = "";
        Account entity = accountDTO.toEntity();
        if (StrUtil.isNotBlank(accountDTO.getRemark())){
            entity.setRemark(accountDTO.getRemark());
        }
        if (StrUtil.isNotBlank(accountDTO.getNickName())){
            entity.setNickName(accountDTO.getNickName());
        }
        ApplicationManagement management = applicationRepository.getById(accountDTO.getAppId());
        if (Objects.nonNull(management)) {
            entity.setAppName(management.getApplicationName());
        }
        if (StrUtil.isNotEmpty(accountDTO.getId())) {
            BeanUtil.copyProperties(accountDTO, entity);
            addOrUpdateSuite(accountDTO, accountDTO.getId());
            this.getMapper().updateById(entity);
        } else {
            this.getMapper().insert(entity);
            accountId = entity.getId().toString();
            addOrUpdateSuite(accountDTO, accountId);
        }
        accountId = entity.getId().toString();
        return accountId;
    }

    private void addOrUpdateSuite(AccountUpdateDTO accountDTO, String accountId) {
        if (Objects.isNull(accountDTO.getSuiteId()) && Objects.isNull(accountDTO.getSuiteName())) {
            // 未提交分组信息，不改动账号已有的分组归属
            return;
        }
        // 同步分组归属：一个账号可属于多个分组，提交的分组列表即为账号最终归属的分组
        accountSuiteRepository.syncAccountSuites(accountId, accountDTO.getSuiteId(), accountDTO.getSuiteName());
    }

    @Override
    public BaseMapper<Account> getMapper() {
        return buildMapper(Account.class);
    }

    @Override
    public IService<Account> getService() {
        return accountService;
    }

    public LambdaUpdateChainWrapper<Account> getWrapper() {
        return accountService.lambdaUpdate();
    }
}
