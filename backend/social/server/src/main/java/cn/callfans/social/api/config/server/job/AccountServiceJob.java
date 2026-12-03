package cn.callfans.social.api.config.server.job;

import cn.callfans.commons.enums.LoginStatusEnum;
import cn.callfans.social.api.config.api.dto.account.AccountUserInfoDTO;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.service.IAccountUserInfoService;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xxl.job.core.handler.annotation.XxlJob;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Slf4j
public class AccountServiceJob {

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private IAccountUserInfoService accountUserInfoService;

    private static final String APP_ID = "1866687481668411393";

    @XxlJob(value = "accountServiceJob")
    public void execute() {
        // 根据账号列表执行拉取数据
        List<Account> accounts = accountRepository.list(new LambdaQueryWrapper<Account>()
                .eq(Account::getAppId, APP_ID)
                .eq(Account::getLoginStatus, LoginStatusEnum.LOGINED));
        if (CollUtil.isEmpty(accounts)) {
            return;
        }
        // 过滤绑定设备的账号
        accounts = accounts.stream().filter(account -> !account.getDeviceIp().equals("-")).toList();

        for (Account account : accounts) {
            System.out.println(JSONUtil.toJsonStr(account));
            AccountUserInfoDTO accountUserInfoDTO = new AccountUserInfoDTO();
            accountUserInfoDTO.setDeviceIp(account.getDeviceIp());
            accountUserInfoDTO.setAccountId(account.getId().toString());
            accountUserInfoDTO.setAppAccount(account.getAppAccount());
            accountUserInfoDTO.setAppId(APP_ID);
            accountUserInfoService.syncUserInfo(accountUserInfoDTO);
        }
    }
}
