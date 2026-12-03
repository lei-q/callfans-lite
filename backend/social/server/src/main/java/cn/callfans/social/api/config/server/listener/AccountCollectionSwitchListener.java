package cn.callfans.social.api.config.server.listener;

import cn.callfans.commons.config.DB;
import cn.callfans.commons.enums.ScheduleType;
import cn.callfans.commons.utils.DateUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.social.api.config.api.dto.plan.PlanUpdDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleUpdDTO;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.SystemTaskSchedule;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.ApplicationManagementRepository;
import cn.callfans.social.api.config.api.repository.DynamicFormRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskScheduleRepository;
import cn.callfans.social.api.config.server.event.AccountCollectionSwitchEvent;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.*;

import static cn.callfans.social.api.config.api.enums.TaskCategory.DATA_COLLECTION;

@Slf4j
@Component
@DS(DB.CS)
public class AccountCollectionSwitchListener {

    @Resource
    private CallfansJobService callfansJobService;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private SystemTaskScheduleRepository scheduleRepository;
    @Resource
    private DynamicFormRepository dynamicFormRepository;
    @Resource
    private ApplicationManagementRepository applicationManagementRepository;

    @Resource
    private RedisUtil redisUtil;
    @Value("${callfans.job.groupId}")
    private Integer jobGroup;

    private static final String LOCK_PREFIX = "lock:account:collection:";
    private static final int LOCK_TIMEOUT_SECONDS = 30;
    private static final String TASK_CATEGORY_COLLECTION = "COLLECTION";

    @Async
    @EventListener
    public void handleCollectionSwitch(AccountCollectionSwitchEvent event) {
        String accountId = event.getAccountId();
        Boolean isOpen = event.getIsOpen();

        if (StrUtil.isBlank(accountId)) {
            log.warn("accountId 为空，跳过处理");
            return;
        }

        String lockKey = LOCK_PREFIX + accountId;
        try {
            if (redisUtil.hasKey(lockKey)) {
                log.warn("账号 {} 正在处理数据采集开关，跳过本次请求", accountId);
                return;
            }
            redisUtil.set(lockKey, DateUtils.getNowDate(), LOCK_TIMEOUT_SECONDS);

            Account account = accountRepository.getById(accountId);
            if (ObjectUtil.isNull(account)) {
                log.error("账号信息不存在，accountId：{}", accountId);
                return;
            }

            if (Boolean.TRUE.equals(isOpen)) {
                if (!scheduleRepository.getService().exists(Wrappers.lambdaQuery(SystemTaskSchedule.class)
                        .eq(SystemTaskSchedule::getAccountId, account.getId())
                        .eq(SystemTaskSchedule::getTaskCategory, DATA_COLLECTION))) {
                    openCollection(account, event.getProgramId());
                }
            } else {
                closeCollection(account);
            }

        } catch (Exception e) {
            log.error("处理账号 {} 数据采集开关异常: {}", accountId, e.getMessage(), e);
            throw new RuntimeException(e.getMessage());
        } finally {
            redisUtil.del(lockKey);
        }
    }

    private void openCollection(Account account, String programId) {
        log.info("开启账号 {} 数据采集", account.getId());

        PlanUpdDTO.UpTaskSchedule upTaskSchedule = new PlanUpdDTO.UpTaskSchedule();

        Map<String, Object> taskData = new HashMap<>();
        String accountId = account.getId().toString();
        taskData.put("accountId", accountId);
        upTaskSchedule.setProgramId(programId);
        upTaskSchedule.setAppId(account.getAppId().toString());
        upTaskSchedule.put("title", "数据采集任务：" + account.getAppAccount());
        upTaskSchedule.put("executionTime", getNextTuesday0Timestamp());
        upTaskSchedule.put("endTime", getNextTuesday0TimestampAddOneYear());
        upTaskSchedule.put("scheduleType", ScheduleType.WEEK);
        upTaskSchedule.put("durationTime", 5L);
        upTaskSchedule.put("appName", account.getAppName());
        upTaskSchedule.put("taskCategory", DATA_COLLECTION);
        upTaskSchedule.put("accountId", accountId);
        upTaskSchedule.put("taskColour", selectColors());
        upTaskSchedule.put("taskData", taskData);
        upTaskSchedule.put("executorHandler", "taskServiceJob");
        upTaskSchedule.put("deviceId", account.getDeviceId());
        scheduleRepository.updateScheduleAccounts(ScheduleUpdDTO.builder().accountId(accountId)
                .taskSchedule(upTaskSchedule).accIds(Collections.singletonList(accountId)).build(), List.of(account));
        // 修改账号的采集开关
        account.setCollectionSwitch(Boolean.TRUE);
        accountRepository.getService().updateById(account);
//        List<SystemTaskSchedule> schedules = scheduleRepository.getService().list(
//                new LambdaQueryWrapper<SystemTaskSchedule>()
//                        .eq(SystemTaskSchedule::getAccountId, account.getId())
//                        .eq(SystemTaskSchedule::getTaskCategory, DATA_COLLECTION)
//                        .orderByDesc(SystemTaskSchedule::getCreateTime));

//        if (CollUtil.isNotEmpty(schedules)) {
//            SystemTaskSchedule schedule = schedules.get(0);

//            JobInfo jobInfo = JobInfo.builder()
//                    .jobGroup(jobGroup)
//                    .jobDesc("数据采集任务 - " + account.getAppAccount())
//                    .author("管理员")
//                    .scheduleType("CRON")
//                    .scheduleConf("0 0 0 * * TUE")
//                    .executorHandler("taskServiceJob")
//                    .executorParam(String.valueOf(account.getId()))
//                    .triggerStatus(1)
//                    .build();
//
//            ReturnT<String> result = callfansJobService.add(jobInfo);
//            if (result != null && result.getContent() != null) {
//                Integer xxlJobId = Integer.parseInt(result.getContent());
//                schedule.setJobId(xxlJobId);
//                scheduleRepository.getService().updateById(schedule);
//            }
//        }


        log.info("账号 {} 数据采集已开启", account.getId());
    }

    private void closeCollection(Account account) {
        log.info("关闭账号 {} 数据采集", account.getId());
        SystemTaskSchedule schedule = scheduleRepository.getService().getOne(
                new LambdaQueryWrapper<SystemTaskSchedule>()
                        .eq(SystemTaskSchedule::getAccountId, account.getId())
                        .eq(SystemTaskSchedule::getTaskCategory, DATA_COLLECTION)
                        .orderByDesc(SystemTaskSchedule::getCreateTime));
        if (!Objects.isNull(schedule) && null != (schedule.getJobId())) {
            try {
                callfansJobService.stop(schedule.getJobId());
                callfansJobService.remove(schedule.getJobId());
                scheduleRepository.delById(schedule.getId());
                log.info("已停止账号 {} 的调度任务，jobId：{}", account.getId(), schedule.getJobId());
            } catch (NumberFormatException e) {
                log.warn("账号 {} 的 jobId 格式不正确：{}", account.getId(), schedule.getJobId());
            } catch (Exception e) {
                log.error("停止账号 {} 调度任务异常: {}", account.getId(), e.getMessage());
            }
        }

        account.setCollectionSwitch(false);
        accountRepository.updateById(account);

        log.info("账号 {} 数据采集已关闭", account.getId());
    }

    private String selectColors() {
        List<String> colors = new ArrayList<>(Arrays.asList(
                "#02AD82", "#2FDFB3", "#0676D2", "#219AFE", "#DDBB99",
                "#F47B8E", "#FFCC4A", "#FEAD1F", "#FD8C31", "#E36101",
                "#7F53F4", "#A988FF", "#4A4B9C", "#2C2D70", "#206864",
                "#648576", "#9BBBAC"
        ));
        Random random = new Random();
        return colors.get(random.nextInt(colors.size()));
    }

    private static long getNextTuesday0Timestamp() {
        Calendar cal = Calendar.getInstance();

        int currentDayOfWeek = cal.get(Calendar.DAY_OF_WEEK);
        int daysToAdd = Calendar.TUESDAY - currentDayOfWeek;
        if (daysToAdd <= 0) {
            daysToAdd += 7;
        }

        cal.add(Calendar.DAY_OF_MONTH, daysToAdd);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);

        return cal.getTime().getTime();
    }

    private static long getNextTuesday0TimestampAddOneYear() {
        Calendar cal = Calendar.getInstance();

        int currentDayOfWeek = cal.get(Calendar.DAY_OF_WEEK);
        int daysToAdd = Calendar.TUESDAY - currentDayOfWeek;
        if (daysToAdd <= 0) {
            daysToAdd += 7;
        }

        cal.add(Calendar.DAY_OF_MONTH, daysToAdd);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);

        cal.add(Calendar.YEAR, 1);

        return cal.getTime().getTime();
    }
}