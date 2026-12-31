package cn.callfans.social.api.config.server.job;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.enums.ScheduleType;
import cn.callfans.commons.utils.CronUtils;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.framework.job.req.JobInfo;
import cn.callfans.social.api.config.api.dto.task.TaskDTO;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.PlanAccountState;
import cn.callfans.social.api.config.api.enums.PlanState;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.SystemPlanRelRepository;
import cn.callfans.social.api.config.api.repository.SystemPlanRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskScheduleRepository;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.api.service.ISystemTaskService;
import cn.callfans.social.api.config.api.utils.ScheduleDetachUtils;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.biz.model.ReturnT;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.callfans.social.api.config.api.enums.ExecuteType.SINGLE;
import static cn.callfans.social.api.config.api.utils.RedisKeyUtils.PLAN_SCHEDULE_TASK_TEMPLATE;
import static com.fhs.common.constant.Constant.SUCCESS_CODE;
import cn.callfans.social.api.config.server.event.task.LoopTaskStatusEvent;
import cn.callfans.social.api.config.server.event.task.SyncTaskStatusListen;
import cn.callfans.social.api.config.server.event.task.TaskParentStatusResolver;
import cn.callfans.social.api.config.server.event.task.TaskStatusEventSource;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.forest.vo.rpa.GetTasksVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import org.springframework.beans.factory.ObjectProvider;
import cn.hutool.core.date.LocalDateTimeUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.alibaba.fastjson.JSON;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.gy.android.cmd.*;
import com.gy.android.cmdexec.local.ExecLocal;
import com.xxl.job.core.handler.annotation.XxlJob;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import com.xxl.job.core.context.XxlJobHelper;
import com.xxl.job.core.biz.model.ReturnT;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.callfans.social.api.config.api.enums.ExecuteType.SINGLE;
import static cn.callfans.social.api.config.api.utils.RedisKeyUtils.PLAN_SCHEDULE_TASK_TEMPLATE;
import static com.fhs.common.constant.Constant.SUCCESS_CODE;


/**
 * @描述：定时任务执行
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月14日 11:34
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Component
@Slf4j
public class TaskServiceJob {
    private static final Logger logger = LoggerFactory.getLogger(TaskServiceJob.class);
    /** 父任务 executionTimeRange 的格式（与前端/回调一致） */
    private static final java.time.format.DateTimeFormatter EXEC_TIME_FMT = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Resource
    private SystemPlanRelRepository systemPlanRelRepository;
    @Resource
    private SystemTaskScheduleRepository scheduleRepository;
    @Resource
    private SystemPlanRepository planRepository;
    @Resource
    private AccountRepository accountRepository;
    @Resource
    private RpaClient rpaClient;
    @Resource
    private ISystemTaskService taskService;

    @Resource
    private ObjectProvider<SyncTaskStatusListen> syncTaskStatusListenProvider;
    @Resource
    private ISystemTaskLogService systemTaskLogService;
    @Resource
    private CallfansJobService callfansJobService;
    @Resource
    private RedisUtil redisUtil;
    @Value("${callfans.job.groupId}")
    private Integer jobGroup;
    @XxlJob("taskServiceJob")
    public String execute() {
        String scheduleId = XxlJobHelper.getJobParam();
        logger.info("开始执行任务, scheduleId:{}", scheduleId);
        if (StrUtil.isBlank(scheduleId)) {
            logger.warn("日程触发器缺少 scheduleId 参数, 跳过");
            return "schedule id empty";
        }
        SystemTaskSchedule taskBean = scheduleRepository.getById(scheduleId);
        if (ObjectUtil.isEmpty(taskBean)) {
            logger.warn("日程不存在, scheduleId={}", scheduleId);
            return "schedule not found";
        }
        if (ObjectUtil.isNotEmpty(taskBean.getAccountId())) {
            Account account = accountRepository.getById(taskBean.getAccountId());
            if (ObjectUtil.isNotEmpty(account) && Boolean.TRUE.equals(account.getIsLock())) {
                logger.warn("账号被锁定, 跳过日程执行, scheduleId={}, accountId={}", scheduleId, taskBean.getAccountId());
                return "account locked";
            }
        }

        return runSchedule(taskBean);
    }

    /**
     * 真正的日程执行主体。由 {@link #execute()}（XXL-Job cron 触发）和
     * <p>
     * 注意：方法体内复用 {@code taskBean} 字段，调用方必须保证：
     * <ul>
     *     <li>传入的 {@code taskBean} 是最新从 DB 读到的（避免 isActive=1 时仍执行）</li>
     *     <li>传入前已经过 {@link ObjectUtil#isNotEmpty(Object)} 校验（避免 NPE）</li>
     * </ul>
     */
    public String runSchedule(SystemTaskSchedule taskBean) {
        Long planId = taskBean.getPlanId();
        // 本期实际触发时间：首次执行时 nextTime 为空，回退到首期执行时间。
        // 必须在下方 switch 推进 nextTime 之前捕获，用于判断本期是否已被脱离。
        LocalDateTime triggerTime = taskBean.getNextTime() != null ? taskBean.getNextTime() : taskBean.getExecutionTime();
        
        // 需要计算下次执行时间以及是否满足下次执行时间

        // delayTimeRange > 0 → 命中延后配置：从 [1, delayTimeRange] 随机选一个分钟数，
        // 把任务丢进 Redis ZSet 延迟队列（持久化），由 TaskServiceJobDelayQueue 扫描器到点后
        // 重新调 runSchedule(taskBean) 真正执行。
        Integer delayRange = taskBean.getDelayTimeRange();
        int delayMinutes = 0;
        if (delayRange != null && delayRange > 0) {
            delayMinutes = ThreadLocalRandom.current().nextInt(1, delayRange + 1);
        }

        String scheduleType = StrUtil.blankToDefault(taskBean.getScheduleType(), "");
        switch (scheduleType) {
            case "MINUTE" -> {
                taskBean.setNextTime(CronUtils.getNextExecTime(taskBean.getExecutionTime(), CronUtils.TimeCycle.MINUTE, taskBean.getRepeatInterval() + taskBean.getDurationTime() + delayMinutes));
                // 针对分钟计算下一次独立执行时间
                updateJobCron(taskBean);
            }
            case "DAY" -> {
                taskBean.setNextTime(CronUtils.getNextExecTime(taskBean.getExecutionTime(), CronUtils.TimeCycle.DAY, delayMinutes));
                updateJobCron(taskBean);
            }
            case "WEEK" -> {
                taskBean.setNextTime(CronUtils.getNextExecTime(taskBean.getExecutionTime(), CronUtils.TimeCycle.WEEK, delayMinutes));
                updateJobCron(taskBean);
            }
            case "MONTH" -> {
                taskBean.setNextTime(CronUtils.getNextExecTime(taskBean.getExecutionTime(), CronUtils.TimeCycle.MONTH, delayMinutes));
                updateJobCron(taskBean);
            }
            case "SINGLE" -> logger.info("---->单次执行日程不需要计算下次执行时间");
            default -> logger.info("其他日程类型暂未实现");
        }
        logger.info("日程：{} 下次执行时间:{}", taskBean.getId(),
                taskBean.getNextTime() == null ? "无" : LocalDateTimeUtil.format(taskBean.getNextTime(), "yyyy-MM-dd HH:mm:ss"));
        boolean singleSchedule = SINGLE.name().equals(scheduleType);
        boolean beyondEndTime = taskBean.getNextTime() != null && taskBean.getEndTime() != null
                && taskBean.getNextTime().isAfter(taskBean.getEndTime());
        if (singleSchedule || beyondEndTime) {
            taskBean.setIsActive(1);
            if (taskBean.getJobId() != null) {
                callfansJobService.stop(taskBean.getJobId());
            }
        }
        // 先判断本期是否脱离/已过期，避免把未执行的期次写成已触发
        boolean detachedPeriod = false;
        ScheduleType detachType = ScheduleType.convert(taskBean.getScheduleType());
        if (ScheduleDetachUtils.isDetachable(detachType)) {
            LocalDateTime occurrence = ScheduleDetachUtils.resolveOccurrence(detachType, taskBean.getExecutionTime(), triggerTime);
            String occurrenceKey = ScheduleDetachUtils.occurrenceKey(detachType, occurrence);
            if (occurrenceKey != null) {
                List<SystemTaskSchedule> detachedSchedules = scheduleRepository.getService().list(
                        Wrappers.lambdaQuery(SystemTaskSchedule.class)
                                .eq(SystemTaskSchedule::getSourceScheduleId, taskBean.getId()));
                detachedPeriod = detachedSchedules.stream().anyMatch(item -> item.getExecutionTime() != null
                        && occurrenceKey.equals(ScheduleDetachUtils.occurrenceKey(detachType, item.getExecutionTime())));
            }
        }
        boolean expired = taskBean.getEndTime() != null
                && LocalDateTimeUtil.now().isAfter(taskBean.getEndTime());
        if (!detachedPeriod && !expired) {
            taskBean.setLastTriggerTime(triggerTime);
        }
        scheduleRepository.updateById(taskBean);
        if (detachedPeriod) {
            logger.info("日程{}的期次已脱离，由独立任务执行，源循环日程跳过本期", taskBean.getId());
            return "Success";
        }
        if (expired) {
            return "Success";
        }
        if (null != planId && 0L != planId) {
            boolean existsAbleSchedule = scheduleRepository.getService().exists(Wrappers.lambdaQuery(SystemTaskSchedule.class)
                    .eq(SystemTaskSchedule::getPlanId, planId).eq(SystemTaskSchedule::getIsActive, 0));
            if (!existsAbleSchedule) {
                logger.info("{}：计划下所有日程及任务已执行完毕", planId);
                planRepository.updateById(SystemPlan.builder().id(planId).planState(PlanState.EXPIRE).build());
            }
        } else if ((Objects.isNull(planId) || planId == 0L) && taskBean.getIsActive() == 1) {
            // 处理独立日程状态
            systemPlanRelRepository.getService().update(Wrappers.lambdaUpdate(SystemPlanRel.class).set(SystemPlanRel::getState, PlanAccountState.DISABLED)
                    .eq(SystemPlanRel::getScheduleId, taskBean.getId()).eq(SystemPlanRel::getPlanId, 0L)
                    .eq(SystemPlanRel::getTargetId, taskBean.getAccountId()));
        }
        // 获取计划下关联账号信息
        List<Account> run_phones = getPlanNextAccountInfos(taskBean);
        if (null == run_phones || run_phones.isEmpty()) {
            logger.warn("任务需执行设备为空, 跳过本次日程执行, scheduleId={}, accountId={}", taskBean.getId(), taskBean.getAccountId());
            return "skip: device/account not ready";
        }
        // 获取任务信息
        String taskCacheKey = PLAN_SCHEDULE_TASK_TEMPLATE.concat(String.valueOf(taskBean.getTaskId()));
        Long taskId;
        TaskDTO dto = new TaskDTO();
        if (redisUtil.hasKey(taskCacheKey)) {
            dto = PropertyUtils.toBean(redisUtil.get(taskCacheKey), TaskDTO.class);
        } else {
            dto = PropertyUtils.toBean(taskBean, TaskDTO.class);
            if (ObjectUtil.isNotEmpty(taskBean.getTaskData())) {
                dto.putAll(taskBean.getTaskData());
            }
            dto.remove("createTime");
            dto.remove("updateTime");
            dto.remove("taskType");
        }
        // 日程的 title 透传到下游任务表(saveSystemTask 已读 taskDTO.getTitle())
        // 优先取 taskBean.title,无则回退 scheduleName(老数据兼容)
        dto.put("title", taskBean.getTitle() != null ? taskBean.getTitle() : taskBean.getScheduleName());

        // 发帖任务（FT）的素材推送已统一放到执行阶段：设备开机并校准出新 IP 后再推
        // 见 TaskExecutorService#execute -> ISystemTaskService#pushMaterialToDevice。
        // 这里不再提前推送：派单时设备往往还没开机（AIBOX 容器离线），用旧 IP 推必然失败，
        // 且旧实现里"磁盘失效→重启设备"是死循环，会卡住 xxl-job 线程导致任务根本派不出去。
        if (!MobileTaskCategory.FT.toString().equals(taskBean.getTaskType())) {
            try {
                ExecLocal.execCommand(new ConnectCmd(run_phones.get(0).getDeviceIp()));
            } catch (Exception e) {
                logger.error("执行ADB命令时发生错误，设备: {}", run_phones.get(0).getDeviceIp(), e);
            }
        }

        dto.put("scheduleId", dto.getId());
        dto.put("id", null);
        dto.put("deviceIds", run_phones.stream().map(Account::getDeviceId).toList());
        taskId = taskService.saveTaskAndExecute(dto).getId();
        return StrUtil.format("执行任务结束：{}", taskId);
    }

    private void updateJobCron(SystemTaskSchedule taskBean) {
        if (taskBean.getJobId() == null) {
            logger.warn("日程 {} 未绑定 jobId, 跳过更新下次触发 cron", taskBean.getId());
            return;
        }
        // 针对MONTH计算下一次独立执行时间
        ReturnT<String> update = callfansJobService.update(JobInfo.builder().id(taskBean.getJobId()).scheduleConf(CronUtils.toCronExpression(taskBean.getNextTime()))
                .jobDesc(taskBean.getScheduleName())
                .executorParam(taskBean.getId().toString())
                .scheduleType("CRON").glueType("BEAN").executorHandler("taskServiceJob").executorRouteStrategy("FIRST")
                .jobGroup(jobGroup)
                .misfireStrategy("DO_NOTHING").executorBlockStrategy("SERIAL_EXECUTION").author("管理员")
                .glueRemark("GLUE代码初始化")
                .build());
        if (SUCCESS_CODE != update.getCode()) {
            logger.error("变更job平台失败， {}", JSONUtil.toJsonStr(update));
        }
    }

    private String downloadFileFromUrl(String fileUrl) {
        try {
            URL url = new URL(fileUrl);
            HttpURLConnection httpConn = (HttpURLConnection) url.openConnection();
            int responseCode = httpConn.getResponseCode();

            // always check HTTP response code first
            if (responseCode == HttpURLConnection.HTTP_OK) {
                // opens input stream from the HTTP connection
                InputStream inputStream = httpConn.getInputStream();
                String saveFilePath = System.getProperty("java.io.tmpdir") + "/" + UUID.randomUUID().toString();
                // 添加文件扩展名
                String fileExtension = getFileExtension(fileUrl);
                if (fileExtension != null) {
                    saveFilePath += "." + fileExtension;
                }
                FileOutputStream outputStream = new FileOutputStream(saveFilePath);

                int bytesRead = -1;
                byte[] buffer = new byte[4096];
                while ((bytesRead = inputStream.read(buffer)) != -1) {
                    outputStream.write(buffer, 0, bytesRead);
                }

                outputStream.close();
                inputStream.close();

                logger.info("文件下载完成: {}", saveFilePath);
                return saveFilePath;
            } else {
                logger.error("无法下载文件，HTTP响应码: {}", responseCode);
            }
            httpConn.disconnect();
        } catch (IOException e) {
            logger.error("文件下载异常: {}", e.getMessage(), e);
        }
        return null;
    }

    private String getFileExtension(String fileUrl) {
        String extension = null;
        try {
            URL url = new URL(fileUrl);
            String path = url.getPath();
            String[] pathParts = path.split("\\.");
            if (pathParts.length > 1) {
                extension = pathParts[pathParts.length - 1];
            }
        } catch (Exception e) {
            logger.error("获取文件扩展名异常: {}", e.getMessage(), e);
        }
        return extension;
    }


    private void deleteFile(String filePath) {
        File file = new File(filePath);
        if (file.exists()) {
            if (file.delete()) {
                logger.info("文件删除成功: {}", filePath);
            } else {
                logger.error("文件删除失败: {}", filePath);
            }
        }
    }


    /**
     * 扫描链路写 FAIL 后立即发布终态事件，保证 N3 不依赖兜底任务。
     */
    private void publishTaskFailed(SystemTaskLog taskLog) {
        publishTaskTerminal(taskLog, RunProcessVo.State.FAILED);
    }

    private void publishTaskTerminal(SystemTaskLog taskLog, String state) {
        try {
            SystemTask systemTask = taskService.getById(taskLog.getSystemTaskId());
            if (systemTask == null) return;
            LocalDateTime time = taskLog.getEndTime() != null
                    ? taskLog.getEndTime() : LocalDateTime.now();
            Long userId = StrUtil.isBlank(taskLog.getCreatorId())
                    ? null : Long.valueOf(taskLog.getCreatorId());
            Long endTime = time.atZone(ZoneId.systemDefault()).toEpochSecond();
            syncTaskStatusListenProvider.getObject().listenSyncPostTaskStatusEvent(
                    new LoopTaskStatusEvent(new TaskStatusEventSource(
                            systemTask, taskLog, userId, endTime, state)));
        } catch (Exception e) {
            logger.error("扫描任务终态发事件异常, logId={}, state={}", taskLog.getId(), state, e);
        }
    }

    @XxlJob("taskScanServiceJob")
    public String scan() {
        logger.info("开始3s同步任务执行状态");
        // 获取执行中的任务信息集合
        List<SystemTask> inExecutionTasks = taskService.list(Wrappers.lambdaQuery(SystemTask.class)
                .eq(SystemTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION));
        // 执行结束的rpa任务集合
        List<SystemTask> finishSchedules = new ArrayList<>();
        for (SystemTask inExecutionRpaJob : inExecutionTasks) {
            SystemTask task = new SystemTask();
            task.setId(inExecutionRpaJob.getId());
            if (StrUtil.isBlank(inExecutionRpaJob.getRpaJobId())) {
                task.setTaskStatus(TaskStatusEnum.FAIL);
                finishSchedules.add(task);
            } else {
                String rpaJobId = inExecutionRpaJob.getRpaJobId();
                try {
                    GetTasksVo jobResult = rpaClient.getTasks(rpaJobId);
                    logger.info("查询RPA任务【{}】平台返回：【{}】", jobResult.getJob_id(), JSON.toJSONString(jobResult));
                    List<GetTasksVo.RpaTask> rpaTasks = jobResult.getResults();
                    if (null != rpaTasks && !rpaTasks.isEmpty()) {
                        List<SystemTaskLog> list = systemTaskLogService.list(Wrappers.lambdaQuery(SystemTaskLog.class)
                                .eq(SystemTaskLog::getTaskStatus, TaskStatusEnum.IN_EXECUTION)
                                .eq(SystemTaskLog::getSystemTaskId, task.getId()));
                        Map<String, GetTasksVo.RpaTask> collect = rpaTasks.stream().collect(Collectors.toMap(GetTasksVo.RpaTask::getPhoneIp, Function.identity(), (o1, o2) -> o1));
                        //task.setTaskStatus(TaskStatusEnum.SUCCESS);
                        list.forEach(log -> {
                            if (collect.get(log.getDeviceIp()) != null) {
                                GetTasksVo.RpaTask rpaTask = collect.get(log.getDeviceIp());
                                if (Objects.nonNull(rpaTask.getFinishTime()) && rpaTask.getFinishTime() > 0) {
                                    if (Objects.nonNull(rpaTask.getStartTime()) && rpaTask.getStartTime() > 0) {
                                        log.setStartTime(LocalDateTime.ofInstant(Instant.ofEpochSecond(rpaTask.getStartTime()), ZoneId.systemDefault()));
                                    }
                                }
                                logger.info("rpa结束时间：{}", rpaTask.getFinishTime());
                                if (Objects.nonNull(rpaTask.getFinishTime()) && rpaTask.getFinishTime() > 0) {
                                    log.setEndTime(LocalDateTime.ofInstant(Instant.ofEpochSecond(rpaTask.getFinishTime()), ZoneId.systemDefault()));
                                }
                                log.setRpaTaskId(rpaTask.getId());
                                // 父任务的执行时间段：标准链路靠 RPA 回调写，Lite 本地执行器下扫描任务常常先于回调把日志置终态，
                                // 回调被跳过，executionTimeRange 一直是空串，任务管理默认「最近 7 天 + 日常任务」就看不到这条任务。
                                if (log.getStartTime() != null && log.getEndTime() != null) {
                                    task.setExecutionTimeRange(EXEC_TIME_FMT.format(log.getStartTime())
                                            + "-" + EXEC_TIME_FMT.format(log.getEndTime()));
                                }
                                if (RunProcessVo.State.SUCCESSFUL.equals(rpaTask.getState())) {
                                    logger.info(rpaTask.getPhoneIp() + " 任务执行成功");
                                    log.setTaskStatus(TaskStatusEnum.SUCCESS);
                                } else if (RunProcessVo.State.FAILED.equals(rpaTask.getState())) {
                                    logger.error(rpaTask.getPhoneIp() + " 任务执行失败");
                                    log.setTaskStatus(TaskStatusEnum.FAIL);
                                    if (StrUtil.isNotBlank(rpaTask.getRemark())) {
                                        log.setFailReason(rpaTask.getRemark().trim());
                                    }
                                } else if (RunProcessVo.State.CANCELED.equals(rpaTask.getState())) {
                                    logger.info(rpaTask.getPhoneIp() + " 任务被取消");
                                    log.setTaskStatus(TaskStatusEnum.CANCEL);
                                }
                            }
                            finishSchedules.add(task);
                        });
                        systemTaskLogService.updateBatchById(list);
                        // 按该任务全部子任务状态聚合父任务状态：仍有子任务在跑时不能提前置 FAIL
                        List<SystemTaskLog> allLogs = systemTaskLogService.list(Wrappers.lambdaQuery(SystemTaskLog.class)
                                .eq(SystemTaskLog::getSystemTaskId, task.getId()));
                        TaskStatusEnum aggregated = TaskParentStatusResolver.resolve(
                                allLogs.stream().map(SystemTaskLog::getTaskStatus).toList());
                        if (aggregated != null) task.setTaskStatus(aggregated);
                        // 扫描到终态时立即发事件（成功/失败都要推进父任务终态；集群任务没有本机回调时靠这里收口）
                        list.stream()
                                .filter(log -> TaskStatusEnum.SUCCESS.equals(log.getTaskStatus()))
                                .forEach(log -> publishTaskTerminal(log, RunProcessVo.State.SUCCESSFUL));
                        list.stream()
                                .filter(log -> TaskStatusEnum.FAIL.equals(log.getTaskStatus()))
                                .forEach(this::publishTaskFailed);
                    } else {
                        // 未查询到rpa任务信息
                    }
                } catch (Exception e) {
                    logger.error(e.getMessage());
                }
            }
        }
        if (!finishSchedules.isEmpty()) taskService.updateBatchById(finishSchedules);
        return StrUtil.format("执行任务结束");
    }


    private List<Account> getPlanNextAccountInfos(SystemTaskSchedule taskBean) {
        logger.info("获取设备信息accountId: {}", taskBean.getAccountId());
//        List<SystemPlanRel> list = new ArrayList<>();
//        if (null != planId && 0 != planId) {
//            list.addAll(planRelRepository.list(Wrappers.lambdaQuery(SystemPlanRel.class)
//                    .eq(SystemPlanRel::getPlanId, planId)
//                    .eq(SystemPlanRel::getState, PlanAccountState.ENABLE)));
//            logger.info("获取设备信息planId: {}, 设备关联信息: {}", planId, JSON.toJSONString(list));
//        }
//        if (!list.isEmpty() && StrUtil.isNotBlank(scheduleId)) {
//            list.removeIf(scheduleRel -> !scheduleRel.getScheduleId().equals(Long.valueOf(scheduleId)));
//            logger.info("过滤后 scheduleId: {}, 设备关联信息: {}", planId, JSON.toJSONString(list));
//        }
//        if (list.isEmpty() && StrUtil.isNotBlank(scheduleId)) {
//            list.addAll(planRelRepository.list(Wrappers.lambdaQuery(SystemPlanRel.class)
//                    .eq(SystemPlanRel::getState, PlanAccountState.ENABLE)
//                    .eq(SystemPlanRel::getScheduleId, scheduleId)));
//            logger.info("获取设备信息 scheduleId: {}, 设备关联信息: {}", planId, JSON.toJSONString(list));
//        }
//        List<Long> accountIds = list.stream().filter(account -> StrUtil.isNotBlank(account.getTargetValue())
//                /*&& !account.getTargetValue().contains("-")*/).map(SystemPlanRel::getTargetId).toList();
        if (null == taskBean.getAccountId() || 0 == taskBean.getAccountId()) {
            logger.warn("日程账号ID不存在, scheduleId={}", taskBean.getId());
            return Collections.emptyList();
        }
        return accountRepository.list(Wrappers.lambdaQuery(Account.class).in(Account::getId, taskBean.getAccountId()));
    }
}
