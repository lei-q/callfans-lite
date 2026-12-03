package cn.callfans.social.api.config.server.handler;


import cn.callfans.commons.config.DB;
import cn.callfans.commons.enums.ScheduleType;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.social.api.config.api.dto.plan.PlanUpdDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleUpdDTO;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.SystemTaskSchedule;
import cn.callfans.social.api.config.api.enums.TaskCategory;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskScheduleRepository;
import cn.callfans.social.api.config.api.service.task.SystemTaskScheduleAdminService;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 *
 * @author zhuyakang
 */
@Service
@DS(DB.CS)
public class DeviceRestartTaskService {

    @Resource
    private SystemTaskScheduleAdminService scheduleAdminService;

    @Resource
    private SystemTaskScheduleRepository scheduleRepository;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private RedisUtil redisUtil;


    /**
     */
    public void createRestartTask(String deviceId, String accId, String deviceIp) {

        Account byId = accountRepository.getById(accId);

        PlanUpdDTO.UpTaskSchedule upTaskSchedule =  new PlanUpdDTO.UpTaskSchedule();


        Map<String, Object> taskData = new HashMap<>();
        taskData.put("action", "reboot");
        taskData.put("deviceId", deviceId);

        upTaskSchedule.put("title", "自动调度任务：" + deviceIp);
        upTaskSchedule.put("executionTime", getThisWeekMonday8Timestamp());
        upTaskSchedule.put("endTime", getThisWeekMonday8TimestampAddOneYear());
        upTaskSchedule.put("scheduleType", ScheduleType.WEEK);
        upTaskSchedule.put("durationTime", 5L);
        upTaskSchedule.put("appName", "设备自重启");
        upTaskSchedule.put("taskCategory", TaskCategory.DEVICE_RESTART);
//        upTaskSchedule.put("appId", dto.getAppId());
        upTaskSchedule.put("deviceId", deviceId);
//        upTaskSchedule.put("programId", dto.getProgramId());
        upTaskSchedule.put("taskColour", selectColors());
        upTaskSchedule.put("taskData", taskData);
        upTaskSchedule.put("executorHandler", "deviceRestartJob");
        upTaskSchedule.put("deviceIp", deviceIp);
        scheduleRepository.updateScheduleAccounts(ScheduleUpdDTO.builder().accountId(accId)
                .taskSchedule(upTaskSchedule).accIds(Collections.singletonList(accId)).build(), List.of(byId));
    }

    /**
     *
     */
    public void deleteRestartTask(String deviceId) {

        List<SystemTaskSchedule> tasks = scheduleRepository.getService().list(
                new LambdaQueryWrapper<SystemTaskSchedule>()
                        .eq(SystemTaskSchedule::getDeviceId, deviceId)
                        .eq(SystemTaskSchedule::getTaskCategory, "DEVICE_RESTART")
        );

        if (CollUtil.isEmpty(tasks)) {
            return;
        }

        List<String> taskIds = tasks.stream()
                .map(task -> String.valueOf(task.getId()))
                .collect(Collectors.toList());

        try {
            scheduleRepository.deleteBatchTaskSchedule(taskIds);
        } catch (Exception e) {
            throw e;
        }
    }

    /**
     *
     * @return
     * */
    public boolean hasRestartTask(String deviceId) {
        long count = scheduleRepository.getService().count(
                new LambdaQueryWrapper<SystemTaskSchedule>()
                        .eq(SystemTaskSchedule::getDeviceId, deviceId)
                        .eq(SystemTaskSchedule::getTaskCategory, "DEVICE_RESTART")
        );
        return count > 0;
    }

    /**
     */
    public long getDeviceBindingCount(String deviceId) {
        long count = accountRepository.getService().lambdaQuery()
                .eq(Account::getDeviceId, deviceId)
                .ne(Account::getDeviceId, "-")
                .count();
        return count;
    }


    /**
     * 日程随机选择颜色
     *
     * @return 颜色
     */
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

    /**
     * 获取本周周一 00:00:00 的 Date
     */
    public static Date getThisWeekMonday8Date() {
        Calendar cal = Calendar.getInstance();

        // 计算本周周一
        cal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY);
        // 设置时间为 08:00:00
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);

        return cal.getTime();
    }

    /**
     * 获取本周周一 08:00:00 的时间戳（毫秒）
     */
    public static long getThisWeekMonday8Timestamp() {
        return getThisWeekMonday8Date().getTime();
    }

    public static void main(String[] args) {
        System.out.println(getThisWeekMonday8Timestamp());
        System.out.println(getThisWeekMonday8TimestampAddOneYear());
    }
    /**
     * 获取【本周周一 08:00:00 + 1年后】的时间戳（毫秒）
     */
    public static long getThisWeekMonday8TimestampAddOneYear() {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);

        // 增加 1 年
        cal.add(Calendar.YEAR, 1);

        return cal.getTime().getTime();
    }
}
