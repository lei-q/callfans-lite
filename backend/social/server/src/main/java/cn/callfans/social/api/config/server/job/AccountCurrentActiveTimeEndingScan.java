package cn.callfans.social.api.config.server.job;

import cn.callfans.commons.enums.LoginStatusEnum;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xxl.job.core.handler.annotation.XxlJob;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * @描述：定时扫描账号今日活跃时间
 * @創建人： Harman/Kardon
 * @創建時間：2024年05月27日 16:28
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
public class AccountCurrentActiveTimeEndingScan {

    private static final Logger LOGGER = LoggerFactory.getLogger(AccountCurrentActiveTimeEndingScan.class);
    @Resource
    private AccountRepository accountRepository;
    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @XxlJob(value = "accountCurrentActiveTimeEndingScan")
    public void scan() {
        LOGGER.debug("账号今日活跃时间扫描任务开始");
        List<Account> loginedAccounts = accountRepository.getService().list(new LambdaQueryWrapper<Account>()
                .eq(Account::getLoginStatus, LoginStatusEnum.LOGINED.getName()));
        List<Account> updates = new ArrayList<>();
        for (Account loginedAccount : loginedAccounts) {
            String accKey = RedisKeyUtils.CURRENT_ACTIVE_KEY.concat(loginedAccount.getId().toString());
            if (Boolean.TRUE.equals(redisTemplate.hasKey(accKey))) {
                loginedAccount.setTotalActiveTime(loginedAccount.getTotalActiveTime() + Integer.parseInt(Objects.requireNonNull(redisTemplate.opsForValue().get(accKey)).toString()));
                updates.add(loginedAccount);
                redisTemplate.delete(accKey);
            }
        }
        if (!updates.isEmpty()) {
            accountRepository.updateBatch(loginedAccounts);
        }
        LOGGER.debug("账号今日活跃时间扫描任务结束");
    }
}
