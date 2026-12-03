package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.MeasurePointData;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.MeasurePointDataRepository;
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
public class PostNumServiceJob {

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private MeasurePointDataRepository measurePointDataRepository;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @XxlJob(value = "PostNumServiceJob")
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
            String postNumKey = "account:" + "post_num:" + account.getId();
            if (Boolean.TRUE.equals(redisTemplate.hasKey(postNumKey))) {
                log.info("{} 账号数据已存在", account.getDeviceIp());
                // 查询今天的记录是否存在
                MeasurePointData existingData = measurePointDataRepository.getOne(
                        new LambdaQueryWrapper<MeasurePointData>()
                                .eq(MeasurePointData::getAccountId, account.getId())
                                .eq(MeasurePointData::getPoint, "posts")
                                .eq(MeasurePointData::getStatisticalDate, today)
                );

                int postNum = Integer.parseInt(Objects.requireNonNull(redisTemplate.opsForValue().get(postNumKey)).toString());
                if (existingData != null) {
                    // 更新现有数据
                    existingData.setPointValue(postNum);
                    existingData.setUpdateTime(LocalDateTime.now());
                    measurePointDatum.add(existingData);
                } else {
                    // 构建新记录
                    MeasurePointData measurePointData = new MeasurePointData();
                    measurePointData.setAppId(account.getAppId().toString());
                    measurePointData.setAccountId(account.getId());
                    measurePointData.setPoint("posts");
                    measurePointData.setPointValue(postNum);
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
