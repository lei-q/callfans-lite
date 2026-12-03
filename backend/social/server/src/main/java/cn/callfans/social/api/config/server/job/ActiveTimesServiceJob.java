package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.MeasurePointData;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.MeasurePointDataRepository;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xxl.job.core.handler.annotation.XxlJob;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 发帖数量统计job
 * @author CallFans
 */
@Component
@Slf4j
public class ActiveTimesServiceJob {

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private MeasurePointDataRepository measurePointDataRepository;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @XxlJob(value = "activeTimesServiceJob")
    public void execute() {

        // 根据账号列表执行拉取数据
        List<Account> accounts = accountRepository.list();
        if (CollUtil.isEmpty(accounts)) {
            return;
        }
        // 过滤绑定设备的账号
        accounts = accounts.stream().filter(account -> !account.getDeviceIp().equals("-")).toList();

        List<MeasurePointData> measurePointDatum = new ArrayList<>();
        LocalDate today = LocalDate.now();

        for (Account account : accounts) {
            String key = RedisKeyUtils.CURRENT_ACTIVE_KEY + account.getId();
            if (Boolean.TRUE.equals(redisTemplate.hasKey(key))) {
                log.info("{} 账号数据已存在", account.getDeviceIp());
                // 查询今天的记录是否存在
                MeasurePointData existingData = measurePointDataRepository.getOne(
                        new LambdaQueryWrapper<MeasurePointData>()
                                .eq(MeasurePointData::getAccountId, account.getId())
                                .eq(MeasurePointData::getPoint, "active")
                                .eq(MeasurePointData::getStatisticalDate, today)
                );

                int activeTime = Integer.parseInt(Objects.requireNonNull(redisTemplate.opsForValue().get(key)).toString());
                if (existingData != null) {
                    // 更新现有数据
                    existingData.setPointValue(activeTime);
                    existingData.setUpdateTime(LocalDateTime.now());
                    measurePointDatum.add(existingData);
                } else {
                    // 新增数据
                    MeasurePointData measurePointData = new MeasurePointData();
                    measurePointData.setAppId(account.getAppId().toString());
                    measurePointData.setAccountId(account.getId());
                    measurePointData.setPoint("active");
                    measurePointData.setPointValue(activeTime);
                    measurePointData.setStatisticalDate(today);
                    measurePointDatum.add(measurePointData);
                }
            }
        }

        if (!measurePointDatum.isEmpty()) {
            measurePointDataRepository.getService().saveOrUpdateBatch(measurePointDatum);
        }
    }

}
