package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.MeasurePointData;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.MeasurePointDataRepository;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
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
        accounts = accounts.stream()
                .filter(account -> StrUtil.isNotBlank(account.getDeviceIp()) && !"-".equals(account.getDeviceIp()))
                .toList();

        List<MeasurePointData> measurePointDatum = new ArrayList<>();
        LocalDate today = LocalDate.now();

        for (Account account : accounts) {
            String key = RedisKeyUtils.CURRENT_ACTIVE_KEY + account.getId();
            if (Boolean.TRUE.equals(redisTemplate.hasKey(key))) {
                log.debug("{} 账号数据已存在", account.getDeviceIp());
                // 查询今天的记录是否存在（多行历史脏数据时取第一条，不让 getOne 抛 TooManyResultsException）
                MeasurePointData existingData = measurePointDataRepository.getService().getOne(
                        new LambdaQueryWrapper<MeasurePointData>()
                                .eq(MeasurePointData::getAccountId, account.getId())
                                .eq(MeasurePointData::getPoint, "active")
                                .eq(MeasurePointData::getStatisticalDate, today)
                                .last("LIMIT 1"),
                        false
                );

                Object activeValue = redisTemplate.opsForValue().get(key);
                if (activeValue == null) {
                    continue;
                }
                int activeTime;
                try {
                    activeTime = Integer.parseInt(activeValue.toString().trim());
                } catch (NumberFormatException e) {
                    log.warn("活跃时长数据格式异常, accountId={}, value={}", account.getId(), activeValue);
                    continue;
                }
                if (existingData != null) {
                    // 更新现有数据
                    existingData.setPointValue(activeTime);
                    existingData.setUpdateTime(LocalDateTime.now());
                    measurePointDatum.add(existingData);
                } else {
                    // 新增数据
                    MeasurePointData measurePointData = new MeasurePointData();
                    measurePointData.setAppId(account.getAppId() == null ? null : account.getAppId().toString());
                    measurePointData.setAccountId(account.getId());
                    measurePointData.setPoint("active");
                    measurePointData.setPointValue(activeTime);
                    measurePointData.setStatisticalDate(today);
                    measurePointDatum.add(measurePointData);
                }
            }
        }

        if (!measurePointDatum.isEmpty()) {
            saveWithSqliteBusyRetry(measurePointDatum);
        }
    }

    /** SQLite 写锁偶尔被其它事务占用时重试，避免定时任务因瞬时锁冲突直接失败/刷 ERROR 堆栈。 */
    private void saveWithSqliteBusyRetry(List<MeasurePointData> rows) {
        for (int attempt = 1; ; attempt++) {
            try {
                measurePointDataRepository.getService().saveOrUpdateBatch(rows, 100);
                return;
            } catch (RuntimeException e) {
                if (attempt >= 3 || !isSqliteBusy(e)) {
                    throw e;
                }
                log.warn("activeTimesServiceJob 保存活跃时长遇到 SQLite 锁，第 {} 次重试: {}", attempt, e.getMessage());
                try {
                    Thread.sleep(200L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    private static boolean isSqliteBusy(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            String msg = t.getMessage();
            if (msg != null && (msg.contains("SQLITE_BUSY") || msg.contains("database is locked"))) {
                return true;
            }
            if (t.getCause() == t) break;
        }
        return false;
    }

}
