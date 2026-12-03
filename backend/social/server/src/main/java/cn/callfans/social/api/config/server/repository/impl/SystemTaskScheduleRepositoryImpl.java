package cn.callfans.social.api.config.server.repository.impl;


import cn.callfans.commons.config.DB;
import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.enums.ScheduleType;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.CronUtils;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.framework.job.req.JobInfo;
import cn.callfans.social.api.config.api.dto.account.ScheduleAccountListDTO;
import cn.callfans.social.api.config.api.dto.plan.PlanUpdDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleCDelCacheDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleCacheQueryDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleConflictCacheDTO;
import cn.callfans.social.api.config.api.dto.sechedule.ScheduleUpdDTO;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.PlanScope;
import cn.callfans.social.api.config.api.enums.PlanState;
import cn.callfans.social.api.config.api.enums.TaskCategory;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.SystemPlanRelRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskScheduleRepository;
import cn.callfans.social.api.config.api.service.IApplicationManagementService;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.callfans.social.api.config.api.service.ISystemPlanService;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.api.service.ISystemTaskService;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleAccDbVo;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleAccountVo;
import cn.callfans.social.api.config.api.vo.schedule.ScheduleExecTimeVo;
import cn.callfans.social.api.config.server.event.ScheduleDelayCancelEvent;
import cn.callfans.social.api.config.server.mapper.SystemTaskScheduleMapper;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.alibaba.fastjson.JSON;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.IService;
import com.xxl.job.core.biz.model.ReturnT;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static cn.callfans.commons.enums.ScheduleType.SINGLE;
import static cn.callfans.social.api.config.api.enums.PlanAccountState.ENABLE;
import static cn.callfans.social.api.config.api.enums.PlanScope.PUBLIC;
import static cn.callfans.social.api.config.api.utils.RedisKeyUtils.*;
import static com.xxl.job.core.biz.model.ReturnT.SUCCESS_CODE;

/**
 * @描述：任务日程相关服务实现
 * @創建人： Harman/Kardon
 * @創建時間：2024年12月02日 10:13
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Service
@DS(DB.CS)

public class SystemTaskScheduleRepositoryImpl extends BaseRepositoryImpl<SystemTaskSchedule> implements SystemTaskScheduleRepository {

    private static final Logger logger = LoggerFactory.getLogger(SystemTaskScheduleRepositoryImpl.class);

    @Value("${callfans.job.groupId}")
    private Integer jobGroup;

    @Resource
    private SystemTaskScheduleMapper scheduleMapper;
    @Resource
    private CallfansJobService callfansJobService;
    @Resource
    private AccountRepository accountRepository;
    @Resource
    private SystemPlanRelRepository planRelRepository;
    @Resource
    private RedisUtil redisUtil;
    @Resource
    private ISystemTaskService taskService;
    @Resource
    private ISystemTaskLogService systemTaskLogService;
    @Resource
    private IDynamicFormService dynamicFormService;
    @Resource
    private IApplicationManagementService applicationManagementService;
    @Resource
    private ISystemPlanService planRepository;

    @Resource
    private MessageSource messageSource;

    /**
     * 事件发布器 —— 日程被删除/暂存时发布 {@link ScheduleDelayCancelEvent}，
     * 由 {@code TaskServiceJobDelayQueue} 监听并撤销 Redis ZSet 中尚未触发的延迟任务。
     * 事件驱动以避免与延迟队列组件形成 Bean 循环依赖。
     */
    @Resource
    private ApplicationEventPublisher eventPublisher;

    private final Pattern numPattern = Pattern.compile("^\\d+");

    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Integer addOrEditTaskSchedule(SystemPlan plan, List<PlanUpdDTO.UpTaskSchedule> schedules) {
        var ref = new Object() {
            Integer finishCount = 0;
        };
        if (null == schedules || schedules.isEmpty()) return ref.finishCount;
        List<SystemTaskSchedule> dbs = new ArrayList<>();
        LoginUser loginUser = SecurityUtils.getLoginUser();
        if (null == loginUser) {
            loginUser = new LoginUser();
            SysUser defaultUser = new SysUser();
            defaultUser.setUserName("admin");
            defaultUser.setNickName("管理员");
            defaultUser.setUserId(1L);
            loginUser.setUser(defaultUser);
        }
        SysUser user = loginUser.getUser();
        // 校验日程执行时间与日程结束时间
        long count = schedules.stream().filter(schedule -> schedule.getExecutionTime() != null && schedule.getEndTime() != null
                && schedule.getExecutionTime().isAfter(schedule.getEndTime())).count();
        if (count >= 1) {
            String message = messageSource.getMessage("schedule.execution.time.after.end.time",
                    null, "日程执行时间不能大于结束时间", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 开始处理日程信息
        schedules.forEach(schedule -> {
            Integer delayRange = schedule.getDelayTimeRange();
            int delayMinutes = 0;
            if (delayRange != null && delayRange > 0) {
                delayMinutes = ThreadLocalRandom.current().nextInt(1, delayRange + 1);
//            taskServiceJobDelayQueue.enqueue(taskBean.getId(), delayMinutes);
//            return StrUtil.format("延后 {} 分钟后执行 scheduleId={}", delayMinutes, taskBean.getId());
            }
            // 关联计划下任务
            JobInfo jobInfo = JobInfo.builder().author(user.getNickName()).jobGroup(jobGroup).jobDesc(schedule.getTitle())
                    .scheduleType("CRON").glueType("BEAN").executorHandler("taskServiceJob").executorRouteStrategy("FIRST")
                    .misfireStrategy("DO_NOTHING").executorBlockStrategy("SERIAL_EXECUTION")
                    .glueRemark("GLUE代码初始化").build();

            int job_id;
            String scheduleId = schedule.getScheduleId();
            schedule.setPlanId(plan.getId().toString());
            if (Objects.isNull(scheduleId)) {
                // 校验日程信息是否冲突
                String accountId = String.valueOf(schedule.get("accountId"));
                try {
                    this.conflict(accountId, ScheduleUpdDTO.builder()
                            .taskSchedule(PropertyUtils.copy(schedule, PlanUpdDTO.UpTaskSchedule.class)).accountId(accountId).build());
                } catch (BusinessException e) {
                    logger.error(e.getMessage());
                    return;
                }
                // 新建日程
                SystemTaskSchedule bean = PropertyUtils.copy(schedule, SystemTaskSchedule.class);
                bean.setId(IdUtil.getSnowflakeNextId());
//                bean.setPlanId(plan.getId());
                bean.setAccountId((Long.valueOf(accountId)));
                bean.setScheduleName(schedule.getTitle());
                if (PlanScope.PRIVATE.equals(plan.getPlanScope())) {
                    bean.setTemplateId((Long) schedule.get("templateId"));
                } else if (StrUtil.isNotBlank(schedule.getId())) {
                    bean.setTemplateId(Long.valueOf(schedule.getId()));
                }
                bean.setCronExpr(CronUtils.toCronExpression(bean.getExecutionTime(), schedule.getScheduleType(), bean.getRepeatInterval(), bean.getDurationTime(), delayMinutes));
                handleTemplateTaskDate(bean, schedule);
                // 生成CRON表达式
                if (!plan.getPlanState().equals(PlanState.EXPIRE)) {
                    jobInfo.setScheduleConf(bean.getCronExpr());
                    jobInfo.setExecutorParam(bean.getId().toString());
                    jobInfo.setJobDesc(schedule.getTitle()); // 任务描述
                    ReturnT<String> add = callfansJobService.add(jobInfo);
                    logger.info("新建callfansJob 任务完成：{}", JSONUtil.toJsonStr(add));
                    if (SUCCESS_CODE == add.getCode()) {
                        bean.setJobId(Integer.valueOf(add.getContent()));
                    }
                }
                dbs.add(bean);
            } else {
                // 更新日程
                SystemTaskSchedule systemTaskScheduleOrg = scheduleMapper.selectById(scheduleId);
                SystemTaskSchedule systemTaskSchedule = PropertyUtils.copy(schedule, SystemTaskSchedule.class);
                systemTaskSchedule.setId(systemTaskScheduleOrg.getId());
                systemTaskSchedule.setScheduleType(schedule.getScheduleType().name());
                // 更新日程时间需要重新计算下次执行时间
                if (schedule.getScheduleType().equals(SINGLE)) systemTaskSchedule.setEndTime(null);
                systemTaskSchedule.setNextTime(null);
                systemTaskSchedule.setIsActive(0);
                if (StrUtil.isNotBlank(schedule.getId())) {
                    systemTaskSchedule.setTemplateId(Long.valueOf(schedule.getId()));
                }
                // 变更CRON表达式
                systemTaskSchedule.setCronExpr(CronUtils.toCronExpression(systemTaskSchedule.getExecutionTime(), schedule.getScheduleType(), systemTaskSchedule.getRepeatInterval(), systemTaskSchedule.getDurationTime(), delayMinutes));
                handleTemplateTaskDate(systemTaskSchedule, schedule);
                if (!plan.getPlanState().equals(PlanState.EXPIRE)) {
                    // 将原来属性信息赋值
                    systemTaskSchedule.setJobId(systemTaskScheduleOrg.getJobId());
                    if (null != systemTaskSchedule.getJobId() && (systemTaskSchedule.getJobId()) > 0) {
                        job_id = systemTaskSchedule.getJobId();
                        jobInfo.setId(job_id);
                        callfansJobService.stop(jobInfo.getId());
                        // 更新Callfans-job

                        jobInfo.setExecutorParam(systemTaskSchedule.getId().toString());
                        jobInfo.setScheduleConf(systemTaskSchedule.getCronExpr());
                        callfansJobService.update(jobInfo);
                    } else {
                        // 处理复制下新建任务
                        jobInfo.setScheduleConf(systemTaskSchedule.getCronExpr());
                        jobInfo.setExecutorParam(systemTaskSchedule.getId().toString());
                        ReturnT<String> add = callfansJobService.add(jobInfo);
                        logger.info("新建callfansJob 任务完成：{}", JSONUtil.toJsonStr(add));
                        if (SUCCESS_CODE == add.getCode()) {
                            systemTaskSchedule.setJobId(Integer.valueOf(add.getContent()));
                        }
                    }
                }
                dbs.add(systemTaskSchedule);
            }
            ref.finishCount += 1;
            // PUBLISH 启动定时任务
//            if (plan.getPlanState().equals(PlanState.PUBLISH)) callfansJobService.start((job_id));
        });
        this.getService().saveOrUpdateBatch(dbs);
        return ref.finishCount;
    }

    @Override
    public void deleteBatchTaskSchedule(List<String> scheduleIds) {
        if (null == scheduleIds || scheduleIds.isEmpty()) return;
        // 删除日程
        boolean schedulesFlag = taskService.exists(Wrappers.lambdaQuery(SystemTask.class).in(SystemTask::getScheduleId, scheduleIds)
                .and(i -> i.eq(SystemTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION).or().eq(SystemTask::getTaskStatus, TaskStatusEnum.IN_QUEUE)));
        if (schedulesFlag) {
            String message = messageSource.getMessage("in.execution.schedule.cannot.delete",
                    null, "执行中的日程不能被删除/修改", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        List<SystemTaskSchedule> schedules = getService().listByIds(scheduleIds);
        try {
            schedules.forEach(taskSchedule -> {
                // 撤销尚未触发的延迟任务（Redis ZSet 中的项），避免删除后扫描器仍按 score 触发
                eventPublisher.publishEvent(new ScheduleDelayCancelEvent(taskSchedule.getId(), "DELETE"));
                if (null != taskSchedule.getJobId()) {
                    callfansJobService.stop(taskSchedule.getJobId());
                    callfansJobService.remove(taskSchedule.getJobId());
                }
            });
        } catch (RuntimeException e) {
            logger.error("同步删除job平台失败：{}", e.getMessage());
        }
        if (getService().removeBatchByIds(scheduleIds)) {
            redisUtil.delBatch(scheduleIds.stream().map(scheduleId -> PLAN_SCHEDULE_TASK_TEMPLATE.concat(scheduleId)).toList());
        }
        // CALLFANS-345 【计划管理】删除日程后，对应的任务未删除
        taskService.remove(Wrappers.lambdaQuery(SystemTask.class).in(SystemTask::getScheduleId, scheduleIds));
        // 若删除的是独立日程则需要删除与独立日程的关联关系
        if (planRelRepository.getService().exists(Wrappers.<SystemPlanRel>lambdaQuery().in(SystemPlanRel::getScheduleId, scheduleIds))) {
            planRelRepository.getService().remove(Wrappers.lambdaQuery(SystemPlanRel.class).in(SystemPlanRel::getScheduleId, scheduleIds));
        }
    }

    @Override
    public void stopPlanJob(Long planId) {
        this.list(Wrappers.lambdaQuery(SystemTaskSchedule.class).eq(SystemTaskSchedule::getPlanId, planId)).forEach(
                schedule -> callfansJobService.stop((schedule.getJobId())));
    }

    @Override
    public List<ScheduleAccountVo> getScheduleAccounts(ScheduleAccountListDTO dto) {
        List<SystemPlanRel> rels = planRelRepository.getService().list(Wrappers.lambdaQuery(SystemPlanRel.class)
                .in(SystemPlanRel::getTargetId, dto.getAccountIds())
                .ne(SystemPlanRel::getPlanId, 0L));
        List<Long> planIds = new ArrayList<>();
        if (null != rels && !rels.isEmpty()) {
            planIds.addAll(rels.stream().map(SystemPlanRel::getPlanId).toList());
        }
        List<ScheduleAccDbVo> vos = scheduleMapper.listSchedule(dto.getAccountIds(), planIds, dto.getStartTime(), dto.getEndTime());
        List<ScheduleAccountVo> returnVos = PropertyUtils.copy(vos, ScheduleAccountVo.class);
        // 2. 新增：查询设备重启任务并加入结果
        // 根据账号ID找到绑定的设备ID
        List<Account> accounts = accountRepository.listAccounts(dto.getAccountIds());
        List<String> deviceIds = accounts.stream()
                .map(Account::getDeviceId)
                .filter(StrUtil::isNotBlank)
                .filter(id -> !"-".equals(id))
                .collect(java.util.stream.Collectors.toList());

        if (CollUtil.isNotEmpty(deviceIds)) {
            // 查询设备重启任务和数据采集任务
            List<ScheduleAccDbVo> devices = scheduleMapper.selectDeviceJobByIds(deviceIds, dto.getStartTime(), dto.getEndTime());
            returnVos.addAll(PropertyUtils.copy(devices, ScheduleAccountVo.class));
        }
        // 批量查询每个日程最新一次执行任务（父任务），避免逐行查询
        List<String> scheduleIds = returnVos.stream()
                .map(ScheduleAccountVo::getScheduleId)
                .filter(StrUtil::isNotBlank)
                .distinct()
                .collect(Collectors.toList());
        Map<String, SystemTask> latestTaskMap = new HashMap<>(scheduleIds.size());
        if (CollUtil.isNotEmpty(scheduleIds)) {
            taskService.list(Wrappers.lambdaQuery(SystemTask.class)
                            .in(SystemTask::getScheduleId, scheduleIds)
                            .orderByDesc(SystemTask::getUpdateTime))
                    .forEach(task -> latestTaskMap.putIfAbsent(String.valueOf(task.getScheduleId()), task));
        }
        // 批量查询父任务下的子任务日志（设备/账号维度），用于回填子任务ID
        Map<String, List<SystemTaskLog>> taskLogMap = new HashMap<>();
        List<String> taskIds = latestTaskMap.values().stream()
                .map(SystemTask::getId)
                .filter(StrUtil::isNotBlank)
                .distinct()
                .collect(Collectors.toList());
        if (CollUtil.isNotEmpty(taskIds)) {
            systemTaskLogService.list(Wrappers.lambdaQuery(SystemTaskLog.class).in(SystemTaskLog::getSystemTaskId, taskIds))
                    .forEach(taskLog -> taskLogMap.computeIfAbsent(taskLog.getSystemTaskId(), k -> new ArrayList<>()).add(taskLog));
        }
        // 1. 原有逻辑：填充账号信息、任务信息
        returnVos.forEach(vo -> {
            Account appAccount = accountRepository.getById(vo.getAccountId());
            if (null != appAccount) {
                vo.put("appAccount", appAccount.getAppAccount());
                if (StrUtil.isEmpty(appAccount.getNickName())) {
                    appAccount.setNickName(appAccount.getAppAccount());
                }
                vo.put("nickName", appAccount.getNickName());
                vo.put("deviceIp", appAccount.getDeviceIp());
            }
            SystemTaskSchedule systemTaskSchedule = scheduleMapper.selectById(vo.getScheduleId());
            if (null != systemTaskSchedule) {
                vo.setAppId(String.valueOf(systemTaskSchedule.getAppId()));
                vo.setProgramId(String.valueOf(systemTaskSchedule.getProgramId()));
                vo.setDeviceId(systemTaskSchedule.getDeviceId());
                vo.setTaskCategory(String.valueOf(systemTaskSchedule.getTaskCategory()));
                Map<String, Object> taskData1 = systemTaskSchedule.getTaskData();
                if (null != taskData1) {
                    vo.putAll(taskData1);
                }
                // 脱离生成的单次日程：打上标记并回传源日程ID，前端据此区分渲染
                if (systemTaskSchedule.getSourceScheduleId() != null) {
                    vo.put("sourceScheduleId", String.valueOf(systemTaskSchedule.getSourceScheduleId()));
                    vo.put("detached", true);
                }
            }
            // 从预加载 Map 拿父任务（替代逐行查询）
            SystemTask parentTask = latestTaskMap.get(vo.getScheduleId());
            if (parentTask != null) {
                vo.put("parentId", parentTask.getId());
                vo.put("taskStatus", parentTask.getTaskStatus());
                // 从预加载的子任务日志里匹配当前账号/设备对应的那条
                List<SystemTaskLog> logs = taskLogMap.get(parentTask.getId());
                if (CollUtil.isNotEmpty(logs)) {
                    // 安全取 deviceIp（vo 继承 HashMap，字段可能来自 Map put）
                    Object rawDeviceIp = vo.get("deviceIp");
                    String voDeviceIp = rawDeviceIp != null ? rawDeviceIp.toString() : null;
                    Object rawDeviceId = vo.get("deviceId");

                    SystemTaskLog matchedLog = logs.stream()
                            .filter(log -> {
                                // 策略 1：deviceId 精确匹配（DEVICE_RESTART 等设备级任务）
                                if (rawDeviceId != null && StrUtil.isNotBlank(log.getDeviceId())) {
                                    return log.getDeviceId().equals(rawDeviceId.toString());
                                }
                                // 策略 2：accId 精确匹配（在线设备 NORMAL 任务，账号级键）
                                if (StrUtil.isNotBlank(vo.getAccountId()) && log.getAccId() != null) {
                                    return String.valueOf(log.getAccId()).equals(vo.getAccountId());
                                }
                                // 策略 3：deviceIp 兜底（两端永远有值）
                                if (StrUtil.isNotBlank(voDeviceIp) && StrUtil.isNotBlank(log.getDeviceIp())) {
                                    return voDeviceIp.equals(log.getDeviceIp());
                                }
                                return false;
                            })
                            .findFirst().orElse(null);

                    // 三条策略都没匹配到时的最终兜底：一个 parentTask 通常只有一条 SystemTaskLog
                    if (matchedLog == null) {
                        matchedLog = logs.get(0);
                    }
                    if (matchedLog != null) {
                        vo.put("taskId", matchedLog.getId());
                    }
                }
            }
        });
        // 回填源循环日程被脱离的期次（毫秒时间戳），供前端在展开循环期次时剔除
        fillDetachedOccurrences(returnVos);
        return returnVos;
    }

    /**
     * 批量回填源循环日程被脱离的期次列表：{@code detachedOccurrences} = 期次计划执行时间的毫秒时间戳集合。
     */
    private void fillDetachedOccurrences(List<ScheduleAccountVo> vos) {
        List<Long> sourceIds = vos.stream()
                .filter(vo -> !Boolean.TRUE.equals(vo.get("detached")))
                .map(ScheduleAccountVo::getScheduleId)
                .filter(StrUtil::isNotBlank)
                .filter(id -> id.matches("\\d+"))
                .map(Long::valueOf)
                .distinct()
                .collect(Collectors.toList());
        if (sourceIds.isEmpty()) {
            return;
        }
        List<SystemTaskSchedule> records = getService().list(
                Wrappers.lambdaQuery(SystemTaskSchedule.class)
                        .in(SystemTaskSchedule::getSourceScheduleId, sourceIds));
        if (CollUtil.isEmpty(records)) {
            return;
        }
        Map<Long, List<Long>> detachMap = new HashMap<>();
        records.forEach(record -> {
            if (record.getExecutionTime() == null || record.getSourceScheduleId() == null) {
                return;
            }
            detachMap.computeIfAbsent(record.getSourceScheduleId(), k -> new ArrayList<>())
                    .add(record.getExecutionTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        });
        vos.forEach(vo -> {
            String id = vo.getScheduleId();
            if (StrUtil.isBlank(id) || !id.matches("\\d+")) {
                return;
            }
            List<Long> occurrences = detachMap.get(Long.valueOf(id));
            if (CollUtil.isNotEmpty(occurrences)) {
                vo.put("detachedOccurrences", occurrences);
            }
        });
    }

    @Override
    public void updateScheduleAccounts(ScheduleUpdDTO dto, List<Account> accounts) {
        // 更新计划下日程信息
        List<SystemTaskSchedule> dbs = new ArrayList<>();
        List<SystemPlanRel> rels = new ArrayList<>();

        // 校验日程执行时间与日程结束时间
        if (dto.getTaskSchedule().getExecutionTime() != null && dto.getTaskSchedule().getEndTime() != null
                && dto.getTaskSchedule().getExecutionTime().isAfter(dto.getTaskSchedule().getEndTime())) {
            String message = messageSource.getMessage("schedule.execution.time.after.end.time",
                    null, "日程执行时间不能大于结束时间", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        LoginUser loginUser = SecurityUtils.getLoginUser();
        if (null == loginUser) {
            loginUser = new LoginUser();
            SysUser defaultUser = new SysUser();
            defaultUser.setUserName("admin");
            defaultUser.setNickName("管理员");
            defaultUser.setUserId(1L);
            loginUser.setUser(defaultUser);
        }
        SysUser user = loginUser.getUser();
        String scheduleId = dto.getTaskSchedule().getScheduleId();
        Integer delayRange = dto.getTaskSchedule().getDelayTimeRange();
        int delayMinutes;
        if (delayRange != null && delayRange > 0) {
            delayMinutes = ThreadLocalRandom.current().nextInt(1, delayRange + 1);
//            taskServiceJobDelayQueue.enqueue(taskBean.getId(), delayMinutes);
//            return StrUtil.format("延后 {} 分钟后执行 scheduleId={}", delayMinutes, taskBean.getId());
        } else {
            delayMinutes = 0;
        }
        if (Objects.isNull(scheduleId)) {
            if (accounts.isEmpty()) {
                String message = messageSource.getMessage("independent.schedule.account.info.required",
                        null, "新建独立日程，账号信息不可为空", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }

            accounts.forEach(account -> {
                long snowflakeNextId = IdUtil.getSnowflakeNextId();
                try {
                    conflict(account.getId().toString(), dto);
                } catch (Exception e) {
                    logger.error("日程冲突：{}", e.getMessage());
                    return;
                }

                // 关联计划下任务
                JobInfo jobInfo = JobInfo.builder().author(user.getNickName()).jobGroup(jobGroup).jobDesc(
                                account.getAppAccount().concat("-".concat(dto.getTaskSchedule().getTitle())) // 账号-任务名称
                        )
                        .scheduleType("CRON").glueType("BEAN").executorRouteStrategy("FIRST")
                        .misfireStrategy("DO_NOTHING").executorBlockStrategy("SERIAL_EXECUTION")
                        .glueRemark("GLUE代码初始化").build();
                SystemTaskSchedule bean = PropertyUtils.copy(dto.getTaskSchedule(), SystemTaskSchedule.class);
                // 新建日程
                bean.setScheduleName(dto.getTaskSchedule().getTitle());
                // 同步落库 social_system_task_schedule.title(供任务执行时透传到任务表)
                bean.setTitle(dto.getTaskSchedule().getTitle());
                // 生成CRON表达式
                bean.setCronExpr(CronUtils.toCronExpression(bean.getExecutionTime(), ScheduleType.convert(bean.getScheduleType()),
                        bean.getRepeatInterval(), bean.getDurationTime(), delayMinutes));
                // 任务数据整合task_data落表字段
                handleTemplateTaskDate(bean, dto.getTaskSchedule());
                jobInfo.setScheduleConf(bean.getCronExpr());
                jobInfo.setJobDesc(dto.getTaskSchedule().getTitle()); // 任务描述
                bean.setId(snowflakeNextId);
                String jobHandler = "taskServiceJob";
                String executorParam = bean.getId().toString();
                bean.setAccountId(account.getId());
                if (dto.getTaskSchedule().containsKey("executorHandler")) {
                    jobHandler = dto.getTaskSchedule().get("executorHandler").toString();
                    if (TaskCategory.DEVICE_RESTART.equals(bean.getTaskCategory())) {
                        // 仅仅重启任务与账号无关其余任务都要账号绑定
                        executorParam = dto.getTaskSchedule().get("deviceId").toString();
                        bean.setAccountId(0L);
                    }
                    Map<String, Object> taskData = dto.getTaskSchedule().getTaskData();
                    taskData.put("deviceIp", executorParam);
                    bean.setTaskData(taskData);
                }
                jobInfo.setExecutorHandler(jobHandler);
                jobInfo.setExecutorParam(executorParam);
//              更新callfans—job
                ReturnT<String> add = callfansJobService.add(jobInfo);
                logger.info("新建callfansJob 任务完成：{}", JSONUtil.toJsonStr(add));
                bean.setJobId(Integer.valueOf(add.getContent()));

                bean.setTaskId(bean.getId());
                if (ObjectUtil.isNotEmpty(dto.getTaskSchedule().getTagId())) {
                    bean.setTagId(dto.getTaskSchedule().getTagId());
                }
                if (bean.getExecutionTime().isAfter(LocalDateTime.now()) || (!SINGLE.name().equals(bean.getScheduleType())
                        && bean.getEndTime().isAfter(LocalDateTime.now()))) {
//                  启动定时任务
                    callfansJobService.start(bean.getJobId());
                } else {
                    bean.setIsActive(1);
                }
                if (null == dto.getTaskSchedule().getPlanId() || 0 == dto.getTaskSchedule().getPlanId()) {
                    rels.add(SystemPlanRel.builder().scheduleId(bean.getId()).targetId(account.getId())
                            .targetValue(account.getAppAccount().concat("/").concat(account.getDeviceIp())).state(ENABLE)
                            .build());
                }
                dbs.add(bean);
            });
        } else {
            // 编辑日程
            boolean schedulesFlag = taskService.exists(Wrappers.lambdaQuery(SystemTask.class).eq(SystemTask::getScheduleId, scheduleId)
                    .and(i -> i.eq(SystemTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION).or().eq(SystemTask::getTaskStatus, TaskStatusEnum.IN_QUEUE)));
            if (schedulesFlag) {
                String message = messageSource.getMessage("in.execution.schedule.cannot.delete",
                        null, "执行中的日程不能被删除/修改", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            // 检测日程是否冲突
            Long planId = null;
            if (null != dto.getTaskSchedule().getPlanId() && dto.getTaskSchedule().getPlanId() > 0) {
                planId = dto.getTaskSchedule().getPlanId();
                dto.getTaskSchedule().setPlanId(null);
            }
            conflict(dto.getAccountId(), dto);
            if (planId != null && planId > 0) {
                dto.getTaskSchedule().setPlanId(String.valueOf(planId));
            }
            // 更新日程计划下日程
            SystemTaskSchedule systemTaskScheduleOrg = this.scheduleMapper.selectById(scheduleId);
            // 关联计划下任务
            JobInfo jobInfo = JobInfo.builder().author(user.getNickName()).jobGroup(jobGroup).jobDesc(dto.getTaskSchedule().getTitle())
                    .scheduleType("CRON").glueType("BEAN").executorRouteStrategy("FIRST")
                    .misfireStrategy("DO_NOTHING").executorBlockStrategy("SERIAL_EXECUTION")
                    .glueRemark("GLUE代码初始化").build();

            jobInfo.setExecutorHandler("taskServiceJob");
            String executorParam = scheduleId;
            if (TaskCategory.DEVICE_RESTART.equals(systemTaskScheduleOrg.getTaskCategory())){
                dto.getTaskSchedule().setScheduleType(ScheduleType.WEEK);
                jobInfo.setExecutorHandler("deviceRestartJob");
                executorParam = String.valueOf(dto.getTaskSchedule().get("deviceId"));
            }
            jobInfo.setExecutorParam(executorParam);
            SystemTaskSchedule systemTaskSchedule = PropertyUtils.copy(dto.getTaskSchedule(), SystemTaskSchedule.class);
            systemTaskSchedule.setId(systemTaskScheduleOrg.getId());
            systemTaskSchedule.setScheduleType(dto.getTaskSchedule().getScheduleType().name());
            // 更新日程时间需要重新计算下次执行时间
            if (dto.getTaskSchedule().getScheduleType().equals(SINGLE)){
                systemTaskSchedule.setEndTime(null);
                systemTaskSchedule.setNextTime(null);
            }
            systemTaskSchedule.setIsActive(0);
            // 变更CRON表达式
            systemTaskSchedule.setCronExpr(CronUtils.toCronExpression(systemTaskSchedule.getExecutionTime(), dto.getTaskSchedule().getScheduleType(),
                    systemTaskSchedule.getRepeatInterval(), systemTaskSchedule.getDurationTime(), delayMinutes));
            // ★ 撤销尚未触发的旧延迟任务（Redis ZSet delay queue），避免改时间后旧延迟项仍按旧时间误触发
            //   （删除/暂存路径已有此事件，编辑路径此前遗漏，REQ-2609-113 顺带修复）
            eventPublisher.publishEvent(new ScheduleDelayCancelEvent(systemTaskScheduleOrg.getId(), "UPDATE"));
            // 将原来属性信息赋值
            systemTaskSchedule.setJobId(systemTaskScheduleOrg.getJobId());
            handleTemplateTaskDate(systemTaskSchedule, dto.getTaskSchedule());
            if (null != systemTaskSchedule.getJobId() && (systemTaskSchedule.getJobId()) > 0) {
                jobInfo.setId(systemTaskSchedule.getJobId());
                callfansJobService.stop(jobInfo.getId());
                // 更新Callfans-job
                jobInfo.setScheduleConf(systemTaskSchedule.getCronExpr());
                callfansJobService.update(jobInfo);
                if (systemTaskSchedule.getExecutionTime().isAfter(LocalDateTime.now()) || (!SINGLE.name().equals(systemTaskSchedule.getScheduleType())
                        && systemTaskSchedule.getEndTime().isAfter(LocalDateTime.now()))) {
//                  启动定时任务
                    callfansJobService.start(systemTaskSchedule.getJobId());
                } else {
                    systemTaskSchedule.setIsActive(1);
                }
            }
            if (StrUtil.isNotBlank(dto.getAccountId()) && null != planId && planId > 0) {
                SystemPlan plan = planRepository.getById(planId);
                // 私用计划不需要解绑
                if (null != plan && PUBLIC.equals(plan.getPlanScope())) {
                    // 将与计划相关的日程与计划解绑
                    systemTaskSchedule.setPlanId(0L);
                    Account account = accountRepository.getById(dto.getAccountId());
                    rels.add(SystemPlanRel.builder().scheduleId(systemTaskSchedule.getId()).targetId(account.getId())
                            .targetValue(account.getAppAccount().concat("/").concat(account.getDeviceIp())).state(ENABLE)
                            .build());
                }
            } else if (StrUtil.isNotBlank(dto.getAccountId()) && (null == planId || planId == 0L)) {
                planRelRepository.getService().update(Wrappers.lambdaUpdate(SystemPlanRel.class)
                        .set(SystemPlanRel::getState, ENABLE)
                        .eq(SystemPlanRel::getPlanId, 0L)
                        .eq(SystemPlanRel::getTargetId, dto.getAccountId())
                        .eq(SystemPlanRel::getScheduleId, systemTaskSchedule.getId()));
            }
            dbs.add(systemTaskSchedule);
        }
        this.getService().saveOrUpdateBatch(dbs);
        // 查看还有无剩余日程与计划关联
        if (Objects.nonNull(dto.getTaskSchedule().getPlanId()) && !this.getService().exists(Wrappers.lambdaQuery(SystemTaskSchedule.class)
                .eq(SystemTaskSchedule::getPlanId, dto.getTaskSchedule().getPlanId()).eq(SystemTaskSchedule::getAccountId, dto.getAccountId()))) {
            // 若没有则与计划解绑
            planRelRepository.delBatch(Wrappers.lambdaQuery(SystemPlanRel.class).eq(SystemPlanRel::getPlanId, dto.getTaskSchedule().getPlanId()).eq(SystemPlanRel::getTargetId, dto.getAccountId()));
        }
        if (!rels.isEmpty()) planRelRepository.saveBatch(rels);
    }

    /**
     * 查询存在执行中/排队中任务的日程 ID 集合（REQ-2609-113 批量改时间前置校验）。
     */
    @Override
    public Set<Long> findExecutingScheduleIds(List<String> scheduleIds) {
        if (CollUtil.isEmpty(scheduleIds)) {
            return Collections.emptySet();
        }
        List<SystemTask> executingTasks = taskService.list(Wrappers.lambdaQuery(SystemTask.class)
                .in(SystemTask::getScheduleId, scheduleIds)
                .and(i -> i.eq(SystemTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION)
                        .or().eq(SystemTask::getTaskStatus, TaskStatusEnum.IN_QUEUE)));
        return executingTasks.stream()
                .map(SystemTask::getScheduleId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }

    /**
     * 单条日程执行时间更新原子操作（REQ-2609-113），仅供批量接口循环调用。
     * <p>
     * 仅更新时间相关字段，任务内容（taskData）不变：
     * 冲突检测 → 撤销旧延迟任务 → 重新随机延迟 → 重算 cron → XXL-Job 重建 → 落库。
     * 冲突等业务失败抛 {@link BusinessException}，由调用方逐条捕获实现部分成功。
     */
    @Override
    public void updateSingleScheduleTime(SystemTaskSchedule org, LocalDateTime newExecutionTime, LocalDateTime newEndTime) {
        // 设备重启任务沿用 WEEK 类型生成 cron（与单条编辑路径行为一致）
        ScheduleType scheduleType = TaskCategory.DEVICE_RESTART.equals(org.getTaskCategory())
                ? ScheduleType.WEEK : ScheduleType.convert(org.getScheduleType());
        boolean single = ScheduleType.SINGLE.equals(scheduleType);

        // 1. 冲突检测（复用既有 conflict：同账号时间窗重叠校验，命中抛 BusinessException 并写冲突缓存）
        ScheduleUpdDTO conflictDTO = buildBatchConflictDTO(org, newExecutionTime, newEndTime, scheduleType, single);
        conflict(org.getAccountId() == null ? null : String.valueOf(org.getAccountId()), conflictDTO);

        // 2. 撤销尚未触发的旧延迟任务（Redis ZSet delay queue），避免旧时间点误触发
        eventPublisher.publishEvent(new ScheduleDelayCancelEvent(org.getId(), "BATCH_UPDATE_TIME"));

        // 3. 重新随机延迟分钟数（与单条编辑行为一致：每次更新重新随机）
        int delayMinutes = 0;
        if (org.getDelayTimeRange() != null && org.getDelayTimeRange() > 0) {
            delayMinutes = ThreadLocalRandom.current().nextInt(1, org.getDelayTimeRange() + 1);
        }

        // 4. 重算 cron 表达式
        String cronExpr = CronUtils.toCronExpression(newExecutionTime, scheduleType,
                org.getRepeatInterval(), org.getDurationTime(), delayMinutes);

        // 5. 停止旧调度（stop 失败仅告警，继续走 update 幂等修复）
        Integer jobId = org.getJobId();
        if (jobId != null && jobId > 0) {
            try {
                callfansJobService.stop(jobId);
            } catch (Exception e) {
                logger.warn("批量改时间停止旧job异常, scheduleId={}, jobId={}", org.getId(), jobId, e);
            }
        }

        // 6. 落库：只更新时间相关字段，taskData/title 等任务内容不动
        boolean shouldStart = newExecutionTime.isAfter(LocalDateTime.now())
                || (!single && newEndTime != null && newEndTime.isAfter(LocalDateTime.now()));
        com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<SystemTaskSchedule> update =
                Wrappers.lambdaUpdate(SystemTaskSchedule.class)
                        .eq(SystemTaskSchedule::getId, org.getId())
                        .set(SystemTaskSchedule::getExecutionTime, newExecutionTime)
                        .set(SystemTaskSchedule::getCronExpr, cronExpr)
                        .set(SystemTaskSchedule::getIsActive, shouldStart ? 0 : 1)
                        .set(SystemTaskSchedule::getNextTime, null)
                        .set(SystemTaskSchedule::getEndTime, single ? null : newEndTime);
        if (TaskCategory.DEVICE_RESTART.equals(org.getTaskCategory())) {
            update.set(SystemTaskSchedule::getScheduleType, ScheduleType.WEEK.name());
        }
        this.getService().update(update);

        // 7. 更新 XXL-Job 配置并按新时间重启
        if (jobId != null && jobId > 0) {
            callfansJobService.update(buildBatchUpdateJobInfo(org, jobId, cronExpr));
            if (shouldStart) {
                callfansJobService.start(jobId);
            }
            logger.info("批量改时间调度器重建完成, scheduleId={}, jobId={}, newExecutionTime={}, started={}",
                    org.getId(), jobId, newExecutionTime, shouldStart);
        }
    }

    /**
     * 仅更新日程的任务参数（task_data / title / schedule_name）与执行延后时间（delayTimeRange），
     * 不修改执行时间（execution_time）与重复设置。
     * <p>
     * 任务参数按日程自身的应用功能表单重建，口径与单条编辑 {@code handleTemplateTaskDate} 一致；
     * title / delayTimeRange 未传则保留原值。执行时间未被修改，因此不做冲突检测。
     * <p>
     * <b>延后时间变更必须同步 job 平台</b>：本期触发点是按旧范围算好并下发到 XXL-Job 的，
     * 只改库不重排的话要等本次触发后才会用上新范围。因此延后时间确实变化时，
     * 以 execution_time 为网格锚点重算下一次触发时间，改写 cron_expr / next_time，
     * 并按新 cron 停止-更新-重启 XXL-Job（已结束的日程只改不启）。
     */
    @Override
    public void updateScheduleParams(SystemTaskSchedule org, PlanUpdDTO.UpTaskSchedule payload) {
        SystemTaskSchedule update = new SystemTaskSchedule();
        update.setId(org.getId());
        boolean changed = false;

        // 1. 任务参数：按应用功能表单把前端入参重建为 task_data
        SystemTaskSchedule template = new SystemTaskSchedule();
        template.setTaskData(payload.getTaskData());
        handleTemplateTaskDate(template, payload);
        Map<String, Object> taskData = template.getTaskData();
        if (taskData != null && !taskData.isEmpty()) {
            update.setTaskData(taskData);
            changed = true;
        }

        // 2. 日程名称：列表页展示的是 schedule_name，任务执行/任务表用的是 title，两列必须一起改
        //    （前端编辑弹窗通常两个字段都传；只传其一时以传了的为准）
        String name = StrUtil.isNotBlank(payload.getTitle()) ? payload.getTitle() : null;
        if (name == null) {
            Object scheduleNameObj = payload.get("scheduleName");
            name = scheduleNameObj == null ? null : scheduleNameObj.toString();
        }
        if (StrUtil.isNotBlank(name)) {
            update.setScheduleName(name);
            update.setTitle(name);
            changed = true;
        }

        // 3. 执行延后时间范围（分钟）：入参带了该字段才修改，否则保持库里原值。
        //    注意实体字段默认值就是 0，updateById 会把 null 之外的值写回库里，
        //    所以未传时必须显式回填原值，避免被默认 0 覆盖。
        Object delayObj = payload.get("delayTimeRange");
        Integer newDelayRange = null;
        if (delayObj != null) {
            int delayRange;
            try {
                delayRange = Integer.parseInt(delayObj.toString().trim());
            } catch (NumberFormatException e) {
                delayRange = -1;
            }
            if (delayRange < 0) {
                throw new BusinessException(messageSource.getMessage("schedule.batch.update.delay.range.invalid",
                        null, "执行延后时间必须是不小于0的整数", LocaleContextHolder.getLocale()));
            }
            newDelayRange = delayRange;
            update.setDelayTimeRange(delayRange);
            changed = true;
        } else {
            update.setDelayTimeRange(org.getDelayTimeRange() == null ? 0 : org.getDelayTimeRange());
        }

        if (!changed) {
            return;
        }

        // endTime 字段策略是 ALWAYS，updateById 会带上 null 把原值清空，这里显式回填
        update.setEndTime(org.getEndTime());

        // 4. 延后时间确实变了：重算下一次触发时间并同步 job 平台（cron/next_time/启停）。
        //    延后时间没变（未传或值相同）时 next_time 保持原值，重排没有意义还会打乱已挂起的触发点。
        int oldDelayRange = org.getDelayTimeRange() == null ? 0 : org.getDelayTimeRange();
        boolean delayChanged = newDelayRange != null && newDelayRange != oldDelayRange;
        String cronExpr = null;
        LocalDateTime nextTime = null;
        boolean shouldStart = false;
        if (delayChanged) {
            ScheduleType scheduleType = TaskCategory.DEVICE_RESTART.equals(org.getTaskCategory())
                    ? ScheduleType.WEEK : ScheduleType.convert(org.getScheduleType());
            int delayMinutes = newDelayRange > 0
                    ? ThreadLocalRandom.current().nextInt(1, newDelayRange + 1) : 0;
            nextTime = calcNextTimeAfterDelay(org, scheduleType, delayMinutes);
        }
        if (nextTime != null) {
            cronExpr = CronUtils.toCronExpression(nextTime);
            boolean ended = org.getEndTime() != null && org.getEndTime().isBefore(LocalDateTime.now());
            // 已经执行完/结束的日程只改配置不重新启动，避免把完结的日程又拉起来
            shouldStart = !ended && nextTime.isAfter(LocalDateTime.now())
                    && !Integer.valueOf(1).equals(org.getIsActive());
            update.setCronExpr(cronExpr);
            update.setNextTime(nextTime);
            update.setIsActive(shouldStart ? 0 : 1);
        } else {
            // nextTime 字段策略是 ALWAYS，未重排时显式回填原值
            update.setNextTime(org.getNextTime());
        }

        this.updateById(update);
        logger.info("批量修改日程参数完成, scheduleId={}, title={}, delayRange={}", org.getId(),
                update.getTitle(), update.getDelayTimeRange());

        if (cronExpr != null) {
            syncJobForDelay(org, cronExpr, nextTime, shouldStart,
                    StrUtil.isNotBlank(update.getTitle()) ? update.getTitle() : org.getTitle());
        }
    }

    /**
     * 按新的延后范围重算下一次触发时间。
     * <p>
     * 先给 {@code execution_time} 叠加一次随机延后分钟数，再按周期推进到当前之后：
     * DAY/WEEK/MONTH 按各自周期（与创建时的 cron 口径一致），MINUTE 按 重复间隔+持续时间+延后
     * （与 {@code TaskServiceJob} 运行时口径一致），SINGLE 只有 execution_time 一个点。
     * <p>
     * 延后只叠加一次、不参与每一期的推进，避免历史期次把延后累计成漂移；
     * 先叠加再推进也保证"今天这一期还没到点"时不会被推迟到下一期。
     * <p>
     * 注意：{@code execution_time} 为空时无法推算，返回 null，调用方不做调度器重排。
     */
    private LocalDateTime calcNextTimeAfterDelay(SystemTaskSchedule org, ScheduleType scheduleType, int delayMinutes) {
        LocalDateTime executionTime = org.getExecutionTime();
        if (executionTime == null) {
            return null;
        }
        LocalDateTime delayed = executionTime.plusMinutes(delayMinutes);
        return switch (scheduleType) {
            case MINUTE -> CronUtils.getNextExecTime(executionTime, CronUtils.TimeCycle.MINUTE,
                    (org.getRepeatInterval() == null ? 5 : org.getRepeatInterval())
                            + (org.getDurationTime() == null ? 10 : org.getDurationTime()) + delayMinutes);
            case DAY -> CronUtils.getNextExecTime(delayed, CronUtils.TimeCycle.DAY, 0);
            case WEEK -> CronUtils.getNextExecTime(delayed, CronUtils.TimeCycle.WEEK, 0);
            case MONTH -> CronUtils.getNextExecTime(delayed, CronUtils.TimeCycle.MONTH, 0);
            default -> delayed; // SINGLE：单次日程只有 execution_time 一个触发点
        };
    }

    /**
     * 把新的触发时间下发到 job 平台：先停旧的（防止旧 cron 在更新间隙触发），再更新 cron，最后按需启动。
     */
    private void syncJobForDelay(SystemTaskSchedule org, String cronExpr, LocalDateTime nextTime,
                                 boolean shouldStart, String title) {
        Integer jobId = org.getJobId();
        if (jobId == null || jobId <= 0) {
            logger.info("批量修改延后时间跳过job同步（日程无job）, scheduleId={}, nextTime={}", org.getId(), nextTime);
            return;
        }
        try {
            callfansJobService.stop(jobId);
        } catch (Exception e) {
            logger.warn("批量修改延后时间停止旧job异常, scheduleId={}, jobId={}", org.getId(), jobId, e);
        }
        JobInfo jobInfo = buildBatchUpdateJobInfo(org, jobId, cronExpr);
        jobInfo.setJobDesc(StrUtil.isNotBlank(title) ? title : org.getTitle());
        callfansJobService.update(jobInfo);
        if (shouldStart) {
            callfansJobService.start(jobId);
        }
        logger.info("批量修改延后时间同步job完成, scheduleId={}, jobId={}, nextTime={}, cron={}, started={}",
                org.getId(), jobId, nextTime, cronExpr, shouldStart);
    }

    /**
     * 构造批量改时间的冲突检测 DTO。
     * <p>
     * 注意 {@link PlanUpdDTO.UpTaskSchedule#getExecutionTime()} 从内部 Map 取值后按
     * "时间戳毫秒 / yyyy-MM-dd HH:mm:ss" 两种格式解析，直接 put LocalDateTime（toString 带 T）会解析失败，
     * 因此时间字段统一转为毫秒时间戳字符串。
     */
    private ScheduleUpdDTO buildBatchConflictDTO(SystemTaskSchedule org, LocalDateTime newExecutionTime,
                                                 LocalDateTime newEndTime, ScheduleType scheduleType, boolean single) {
        PlanUpdDTO.UpTaskSchedule ts = new PlanUpdDTO.UpTaskSchedule();
        ts.setScheduleId(String.valueOf(org.getId()));
        ts.put("executionTime", newExecutionTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        ts.put("scheduleType", scheduleType.name());
        ts.put("repeatInterval", org.getRepeatInterval() == null ? 5 : org.getRepeatInterval());
        ts.put("durationTime", org.getDurationTime() == null ? 10 : org.getDurationTime());
        ts.put("delayTimeRange", org.getDelayTimeRange() == null ? 0 : org.getDelayTimeRange());
        if (!single && newEndTime != null) {
            ts.put("endTime", newEndTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        }
        if (org.getPlanId() != null) {
            ts.setPlanId(org.getPlanId().toString());
        }
        ScheduleUpdDTO dto = new ScheduleUpdDTO();
        dto.setTaskSchedule(ts);
        dto.setAccountId(org.getAccountId() == null ? null : String.valueOf(org.getAccountId()));
        return dto;
    }

    /**
     * 构造批量改时间的 XXL-Job 更新对象（字段集合与单条编辑路径保持一致）。
     */
    private JobInfo buildBatchUpdateJobInfo(SystemTaskSchedule org, Integer jobId, String cronExpr) {
        LoginUser loginUser = SecurityUtils.getLoginUser();
        String author = (loginUser != null && loginUser.getUser() != null)
                ? loginUser.getUser().getNickName() : "管理员";
        JobInfo jobInfo = JobInfo.builder()
                .author(author)
                .jobGroup(jobGroup)
                .jobDesc(org.getTitle())
                .scheduleType("CRON")
                .scheduleConf(cronExpr)
                .glueType("BEAN")
                .executorRouteStrategy("FIRST")
                .misfireStrategy("DO_NOTHING")
                .executorBlockStrategy("SERIAL_EXECUTION")
                .glueRemark("GLUE代码初始化")
                .build();
        jobInfo.setId(jobId);
        if (TaskCategory.DEVICE_RESTART.equals(org.getTaskCategory())) {
            jobInfo.setExecutorHandler("deviceRestartJob");
            jobInfo.setExecutorParam(org.getDeviceId() == null ? null : String.valueOf(org.getDeviceId()));
        } else {
            jobInfo.setExecutorHandler("taskServiceJob");
            jobInfo.setExecutorParam(String.valueOf(org.getId()));
        }
        return jobInfo;
    }


    @Override
    public void updateTaskSchedule(SystemPlan plan, List<PlanUpdDTO.UpTaskSchedule> updateSchedules) {
//        List<SystemTaskSchedule> dbs = new ArrayList<>();
        LoginUser loginUser = SecurityUtils.getLoginUser();
        if (null == loginUser) {
            loginUser = new LoginUser();
            SysUser defaultUser = new SysUser();
            defaultUser.setUserName("admin");
            defaultUser.setNickName("管理员");
            defaultUser.setUserId(1L);
            loginUser.setUser(defaultUser);
        }
        SysUser user = loginUser.getUser();
        updateSchedules.forEach(updateSchedule -> {
            List<SystemTaskSchedule> schedules = scheduleMapper.selectList(Wrappers.lambdaQuery(SystemTaskSchedule.class)
                    .eq(SystemTaskSchedule::getPlanId, plan.getId())
                    .eq(SystemTaskSchedule::getTemplateId, updateSchedule.getScheduleId()));

            if (schedules.isEmpty()) {

                List<SystemPlanRel> accounts = planRelRepository.list(Wrappers.lambdaQuery(SystemPlanRel.class).eq(SystemPlanRel::getPlanId, plan.getId()));
                accounts.forEach(account -> {
                    try {
                        conflict(account.getTargetId().toString(), ScheduleUpdDTO.builder()
                                .taskSchedule(PropertyUtils.copy(updateSchedule, PlanUpdDTO.UpTaskSchedule.class))
                                .accountId(account.getTargetId().toString()).build());
                    } catch (BusinessException e) {
                        logger.error("日程冲突 :{}", e.getMessage());
                        return;
                    }
                    // 关联计划下任务
                    JobInfo jobInfo = JobInfo.builder().author(user.getNickName()).jobGroup(jobGroup).jobDesc(account.getTargetValue().concat("-".concat(updateSchedule.getTitle())))
                            .scheduleType("CRON").glueType("BEAN").executorHandler("taskServiceJob").executorRouteStrategy("FIRST").misfireStrategy("DO_NOTHING").executorBlockStrategy("SERIAL_EXECUTION").glueRemark("GLUE代码初始化").build();
                    // 新建日程
                    SystemTaskSchedule bean = PropertyUtils.copy(updateSchedule, SystemTaskSchedule.class);
                    bean.setScheduleName(updateSchedule.getTitle());
                    String cronExpression = CronUtils.toCronExpression(bean.getExecutionTime(), ScheduleType.convert(bean.getScheduleType()), bean.getRepeatInterval(), bean.getDurationTime(), bean.getDelayTimeRange());
                    bean.setCronExpr(cronExpression);
                    handleTemplateTaskDate(bean, updateSchedule);
                    if (StrUtil.isNotBlank(updateSchedule.getScheduleId())) {
                        bean.setTemplateId(Long.valueOf(updateSchedule.getScheduleId()));
                    }
                    bean.setPlanId(plan.getId());
                    // 生成CRON表达式
                    jobInfo.setScheduleConf(cronExpression);
                    long snowflakeNextId = IdUtil.getSnowflakeNextId();
                    bean.setId(snowflakeNextId);
                    jobInfo.setExecutorParam(bean.getId().toString());
                    // 更新callfans—job
                    ReturnT<String> add = callfansJobService.add(jobInfo);
                    logger.info("新建callfansJob 任务完成：{}", JSONUtil.toJsonStr(add));
                    bean.setJobId(Integer.valueOf(add.getContent()));
                    bean.setAccountId(account.getTargetId());
                    bean.setTaskId(bean.getId());
                    if (bean.getExecutionTime().isAfter(LocalDateTime.now()) || (!SINGLE.name().equals(bean.getScheduleType()) && bean.getEndTime().isAfter(LocalDateTime.now()))) {
                        // 启动定时任务
                        if (ENABLE.equals(account.getState())) {
                            callfansJobService.start(bean.getJobId());
                        }
                    } else {
                        bean.setIsActive(1);
                    }
                    this.getService().save(bean);
//                    dbs.add(bean);
                });
            } else {
                for (SystemTaskSchedule schedule : schedules) {
                    SystemPlanRel enableOne = planRelRepository.getOne(Wrappers.lambdaQuery(SystemPlanRel.class).eq(SystemPlanRel::getPlanId, plan.getId()).eq(SystemPlanRel::getTargetId, schedule.getAccountId()));
                    if (enableOne == null) {
                        logger.error("账号：【{}】与计划：【{}】无关联关系", schedule.getAccountId(), schedule.getPlanId());
                        continue;
                    }
                    logger.info("计划{}下关联关系", JSON.toJSONString(enableOne));
                    // 关联计划下任务
                    JobInfo jobInfo = JobInfo.builder().author(user.getNickName()).jobGroup(jobGroup).jobDesc(enableOne.getTargetValue().concat("-".concat(schedule.getTitle()))).scheduleType("CRON").glueType("BEAN").executorHandler("taskServiceJob").executorRouteStrategy("FIRST")
                            .misfireStrategy("DO_NOTHING").executorBlockStrategy("SERIAL_EXECUTION").glueRemark("GLUE代码初始化").build();
                    try {
                        conflict(schedule.getAccountId().toString(), ScheduleUpdDTO.builder().taskSchedule(PropertyUtils.toBean(updateSchedule, PlanUpdDTO.UpTaskSchedule.class)).accountId(schedule.getAccountId().toString()).build());
                    } catch (BusinessException e) {
                        // 编辑计划下日程后与独立日程冲突
                        this.delById(schedule.getId());
                        callfansJobService.stop(schedule.getJobId());
                        callfansJobService.remove(schedule.getJobId());
                        return;
                    }
                    SystemTaskSchedule db = PropertyUtils.copy(updateSchedule, SystemTaskSchedule.class);
                    db.setId(schedule.getId());
                    db.setNextTime(null);
                    db.setIsActive(0);
                    db.setVersion(schedule.getVersion());
                    // 更新日程时间需要重新计算下次执行时间
                    if (db.getScheduleType().equals(SINGLE.name())) db.setEndTime(null);
                    // 变更CRON表达式
                    String cronExpression = CronUtils.toCronExpression(db.getExecutionTime(), ScheduleType.convert(db.getScheduleType()), db.getRepeatInterval(), db.getDurationTime(), db.getDelayTimeRange());
                    db.setCronExpr(cronExpression);
                    // 将原来属性信息赋值
                    db.setJobId(schedule.getJobId());
                    handleTemplateTaskDate(db, updateSchedule);
                    if (null != db.getJobId() && (db.getJobId()) > 0) {
                        jobInfo.setId(db.getJobId());
                        callfansJobService.stop(jobInfo.getId());
                        // 更新Callfans-job
                        jobInfo.setExecutorParam(db.getId().toString());
                        jobInfo.setScheduleConf(db.getCronExpr());
                        callfansJobService.update(jobInfo);
                        if (db.getExecutionTime().isAfter(LocalDateTime.now()) || (!SINGLE.name().equals(db.getScheduleType())
                                && db.getEndTime().isAfter(LocalDateTime.now()))) {
                            // 启动定时任务
                            if (ENABLE.equals(enableOne.getState())) {
                                callfansJobService.start(db.getJobId());
                            }
                        } else {
                            db.setIsActive(1);
                        }
                    }
                    logger.info("计划{}下模板[{}]日程更新到表数据{}", db.getPlanId(), db.getTemplateId(), JSON.toJSONString(db));
//                    dbs.add(db);
                    this.getService().updateById(db);
                }
            }
        });
//        this.getService().saveOrUpdateBatch(dbs);
    }


    @Override
    public List<ScheduleAccountVo> getConflictSchedulesByAccId(List<String> accIds) {
        List<ScheduleAccountVo> conflictCaches = new ArrayList<>();
        accIds.forEach(accId -> {
            if (redisUtil.lGetListSize(SCHEDULE_CONFLICT.concat(accId)) > 0) {
                List<Object> objects = redisUtil.lGet(SCHEDULE_CONFLICT.concat(accId), 0, -1);
                List<ScheduleAccountVo> vos = PropertyUtils.copy(objects, ScheduleAccountVo.class);
                vos.forEach(vo -> {
                    vo.setAppId(vo.getAppId());
                    vo.setId(vo.getId());
                    vo.setProgramId(vo.getProgramId());
                    Account appAccount = accountRepository.getById(vo.getAccountId());
                    if (Objects.nonNull(appAccount)) {
                        if (StrUtil.isBlank(appAccount.getNickName())) {
                            appAccount.setNickName(vo.getAppAccount());
                        }
                        vo.put("nickName", appAccount.getNickName());
                        vo.put("deviceIp", appAccount.getDeviceIp());
                    }
                });
                conflictCaches.addAll(vos);
            }
        });
        return conflictCaches;
    }

    @Override
    public void delConflictSchedulesByAccId(ScheduleAccountVo dto) {
        lDelCacheByCacheId(dto.getAccountId(), dto.get("cacheId").toString());
    }

    @Override
    public BaseMapper<SystemTaskSchedule> getMapper() {
        return scheduleMapper;
    }

    @Override
    public IService<SystemTaskSchedule> getService() {
        return buildService(SystemTaskSchedule.class);
    }


    /**
     * 处理模板中任务信息
     *
     * @param template
     * @param schedule
     */
    private void handleTemplateTaskDate(SystemTaskSchedule template, PlanUpdDTO.UpTaskSchedule schedule) {
        if (StrUtil.isBlank(schedule.getProgramId())) return;
        // 解析json字段
        DynamicForm dynamicForm = dynamicFormService.getById(schedule.getProgramId());
        if (Objects.isNull(dynamicForm)) return;
        List<Map<String, Object>> form = dynamicForm.getForm();

        // 创建一个 Map 来存储 prop 和 value
        Map<String, Object> dataMap = new LinkedHashMap<>();
        if (Objects.nonNull(schedule.get("formTemplateId"))) {
            dataMap.put("formTemplateId", schedule.get("formTemplateId"));
        }
        JSONArray jsonArray = JSONUtil.parseArray(form);
        jsonArray.forEach(item -> {
            JSONObject entries = JSONUtil.parseObj(item);
            String prop = entries.getStr("prop");
            Object value = schedule.get(prop);
            // 将 prop 和 value 封装成 Map
            dataMap.put(prop, value);

            // 获取 mode 类型，优先从 taskDTO 获取，其次从 entries 获取
            String mode = String.valueOf(schedule.getOrDefault(prop + "_mode", entries.getStr("mode")));
            if (StrUtil.isNotBlank(mode) && !"null".equals(mode) && !"fixed".equals(mode)) {
                // 保存 mode
                dataMap.put(prop + "_mode", mode);

                // 根据不同模式保存对应参数
                if ("range".equals(mode)) {
                    Object min = schedule.containsKey(prop + "_min") ? schedule.get(prop + "_min") : entries.get("min");
                    Object max = schedule.containsKey(prop + "_max") ? schedule.get(prop + "_max") : entries.get("max");
                    if (min != null) dataMap.put(prop + "_min", min);
                    if (max != null) dataMap.put(prop + "_max", max);
                } else if ("increment".equals(mode)) {
                    Object initial = schedule.containsKey(prop + "_initial") ? schedule.get(prop + "_initial") : entries.get("initialValue");
                    Object step = schedule.containsKey(prop + "_step") ? schedule.get(prop + "_step") : entries.get("step");
                    if (initial != null) dataMap.put(prop + "_initial", initial);
                    if (step != null) dataMap.put(prop + "_step", step);
                }
            }
        });
        if (!dataMap.isEmpty()) {
            template.setTaskData(dataMap);
        }
        ApplicationManagement applicationManagement = applicationManagementService.getById(schedule.getAppId());
        template.setTaskType(applicationManagement.getApplicationName().toLowerCase() + dynamicForm.getProgramName());
        template.setAppName(applicationManagement.getApplicationName());
    }

    @Override
    public void checkConflict(String accountId, ScheduleUpdDTO dto) {
        conflict(accountId, dto);
    }

    /**
     * 检测账号下日程与新日程是否冲突
     *
     * @param accountId 账号ID
     * @param dto       新日程
     * @return
     */
    private void conflict(String accountId, ScheduleUpdDTO dto) {
        if (StrUtil.isBlank(accountId)) return;
        // 拼接组装redis Key
        String scheduleConflictKey = SCHEDULE_CONFLICT.concat(accountId);
        ScheduleConflictCacheDTO conflictCache = PropertyUtils.copy(dto.getTaskSchedule(), ScheduleConflictCacheDTO.class);
        if (Objects.nonNull(dto.getTaskSchedule().getTaskData()))
            conflictCache.putAll(dto.getTaskSchedule().getTaskData());
        if (null != dto.getTaskSchedule().getPlanId()) lDelCacheByPlanId(scheduleConflictKey,
                dto.getTaskSchedule().getPlanId().toString(), String.valueOf(dto.getTaskSchedule().get("templateId")));

        Account account = accountRepository.getById(accountId);
        conflictCache.setAccountId(accountId);
        conflictCache.setAccount(account.getAppAccount());
        // 校验日程信息是否冲突,先获取该账号下全部日程
        List<SystemTaskSchedule> allSchedules = this.getService().list(Wrappers.lambdaQuery(SystemTaskSchedule.class)
                .eq(SystemTaskSchedule::getAccountId, accountId)
                .and(i -> i.ge(SystemTaskSchedule::getEndTime, dto.getTaskSchedule().getExecutionTime()).or().eq(SystemTaskSchedule::getScheduleType, SINGLE))
                .ne(StrUtil.isNotBlank(dto.getTaskSchedule().getScheduleId()), SystemTaskSchedule::getId, dto.getTaskSchedule().getScheduleId())
                .ne(StrUtil.isNotBlank(dto.getTaskSchedule().getScheduleId()), SystemTaskSchedule::getTemplateId, dto.getTaskSchedule().getScheduleId()));

        List<ScheduleExecTimeVo> featExecTimes = new ArrayList<>();
        // 该日程下全部的执行时间
        allSchedules.forEach(allSchedule -> featExecTimes.addAll(getExecutionTimes(ScheduleType.convert(allSchedule.getScheduleType()), allSchedule.getExecutionTime(),
                allSchedule.getEndTime(), allSchedule.getRepeatInterval(), allSchedule.getDurationTime())));
        PlanUpdDTO.UpTaskSchedule taskSchedule = dto.getTaskSchedule();
        getExecutionTimes(taskSchedule.getScheduleType(), taskSchedule.getExecutionTime(), taskSchedule.getEndTime(), taskSchedule.getRepeatInterval(),
                taskSchedule.getDurationTime()).forEach(executionTime -> {
            if (!featExecTimes.isEmpty() &&
                    featExecTimes.stream().anyMatch(
                            // 其他日程的执行时间是否与当下日程的执行时间相等或之后
                            f -> ((executionTime.getExecTime() != null && executionTime.getExecEndTime() != null && null != f.getExecTime() && null != f.getExecEndTime()) /*|| f.equals(executionTime.plusMinutes(taskSchedule.getDurationTime()))*/
                                    // 其他日程的执行时间是否与当下日程的结束时间相等或之前
                                    && (f.getExecTime().equals(executionTime.getExecTime())
                                    // 执行开始时间在日程执行开始时间之后 且 执行开始时间在日程结束时间之前 冲突
                                    || (executionTime.getExecTime().isAfter(f.getExecTime()) && executionTime.getExecTime().isBefore(f.getExecEndTime()))
                                    // 执行结束时间在日程执行开始时间之后 且 执行结束时间在日程结束时间之前 冲突
                                    || (executionTime.getExecEndTime().isAfter(f.getExecTime()) && executionTime.getExecEndTime().isBefore(f.getExecEndTime()))
                                    // 执行时间不等，结束时间相等，冲突
                                    || (!executionTime.getExecTime().equals(f.getExecTime()) && executionTime.getExecEndTime().equals(f.getExecEndTime())))))) {
                logger.error("日程冲突缓存命中: {}", JSON.toJSONString(dto));
                // 冲突日程放入缓存中，下次可直接拖动账号下日程
                conflictCache.setCacheId(UUID.randomUUID().toString());
                conflictCache.put("templateId", conflictCache.getScheduleId());
                conflictCache.setScheduleId(null);
                conflictCache.put("conflictTargetDate", executionTime.getExecTime());
                boolean i = true;
                if (StrUtil.isBlank(dto.getTaskSchedule().getScheduleId())) {
                    redisUtil.lSet(scheduleConflictKey, conflictCache);
                    logger.error("日程冲突 1:{}", JSON.toJSONString(conflictCache));
                    i = false;
                }
                if (i && null != dto.getTaskSchedule().getPlanId() && dto.getTaskSchedule().getPlanId() > 0) {
                    redisUtil.lSet(scheduleConflictKey, conflictCache);
                    logger.error("日程冲突 2:{}", JSON.toJSONString(conflictCache));
                }
                String message = messageSource.getMessage("schedule.conflict",
                        null, "操作异常，日程冲突", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        });
    }

    /**
     * 获取日程下未来执行时间集合
     *
     * @param scheduleType   日程类型
     * @param executionTime  执行时间
     * @param endTime        结束时间
     * @param repeatInterval 分钟下间隔时间
     * @param durationTime   持续时间
     * @return
     */
    private List<ScheduleExecTimeVo> getExecutionTimes(ScheduleType scheduleType, LocalDateTime executionTime, LocalDateTime endTime, Integer repeatInterval, Integer durationTime) {
        List<ScheduleExecTimeVo> executionTimes = new ArrayList<>(List.of());
        switch (scheduleType) {
            case SINGLE -> {
                ScheduleExecTimeVo vo = new ScheduleExecTimeVo();
                vo.setExecTime(executionTime);
                if (durationTime != null && durationTime > 0) {
                    vo.setExecEndTime(executionTime.plusMinutes(durationTime));
                }
                executionTimes.add(vo);
            }
            case MINUTE -> {
                while (executionTime.isBefore(endTime)) {
                    ScheduleExecTimeVo vo = new ScheduleExecTimeVo();
                    vo.setExecTime(executionTime);
                    if (durationTime != null && durationTime > 0) {
                        vo.setExecEndTime(executionTime.plusMinutes(durationTime));
                    }
                    executionTimes.add(vo);
                    executionTime = executionTime.plusMinutes(repeatInterval + durationTime);
                }
            }
            case DAY -> {
                while (executionTime.isBefore(endTime)) {
                    ScheduleExecTimeVo vo = new ScheduleExecTimeVo();
                    vo.setExecTime(executionTime);
                    if (durationTime != null && durationTime > 0) {
                        vo.setExecEndTime(executionTime.plusMinutes(durationTime));
                    }
                    executionTimes.add(vo);
                    executionTime = executionTime.plusDays(1);
                }
            }
            case WEEK -> {
                while (executionTime.isBefore(endTime)) {
                    ScheduleExecTimeVo vo = new ScheduleExecTimeVo();
                    vo.setExecTime(executionTime);
                    if (durationTime != null && durationTime > 0) {
                        vo.setExecEndTime(executionTime.plusMinutes(durationTime));
                    }
                    executionTimes.add(vo);
                    executionTime = executionTime.plusWeeks(1);
                }
            }
            case MONTH -> {
                while (executionTime.isBefore(endTime)) {
                    ScheduleExecTimeVo vo = new ScheduleExecTimeVo();
                    vo.setExecTime(executionTime);
                    if (durationTime != null && durationTime > 0) {
                        vo.setExecEndTime(executionTime.plusMinutes(durationTime));
                    }
                    executionTimes.add(vo);
                    executionTime = executionTime.plusMonths(1);
                }
            }
            default -> {
                String message = messageSource.getMessage("unsupported.schedule.type",
                        null, "暂不支持的日程类型", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        }
        return executionTimes;
    }


    private void lDelCacheByCacheId(String accountId, String cacheId) {
        String scheduleConflictKey = SCHEDULE_CONFLICT.concat(accountId);
        List<Object> objects = redisUtil.lGet(scheduleConflictKey, 0, -1);
        if (CollectionUtil.isNotEmpty(objects)) {
            List<ScheduleConflictCacheDTO> vos = PropertyUtils.toBean(objects, ScheduleConflictCacheDTO.class);
            for (int i = 0; i < vos.size(); i++) {
                if (cacheId.equals(vos.get(i).getCacheId())) {
                    List<Object> remaining = new ArrayList<>(objects);
                    remaining.remove(i);
                    redisUtil.del(scheduleConflictKey);
                    if (CollectionUtil.isNotEmpty(remaining)) {
                        redisUtil.lSet(scheduleConflictKey, remaining);
                    }
                    break;
                }
            }
        }
    }

    private void lDelCacheByPlanId(String scheduleConflictKey, String planId, String tempId) {
        List<Object> objects = redisUtil.lGet(scheduleConflictKey, 0, -1);
        List<ScheduleConflictCacheDTO> vos = PropertyUtils.toBean(objects, ScheduleConflictCacheDTO.class);
        for (ScheduleConflictCacheDTO vo : vos) {
            if (null != vo.get("planId") && planId.equals(vo.get("planId").toString())) {
                String templateId = String.valueOf(vo.get("templateId"));
                if (StrUtil.isNotBlank(templateId) && templateId.equals(tempId)) {
                    logger.info("planId:[{}], 账号冲突日程templateId信息：{}, 开始删除", planId, templateId);
                    logger.info("删除条数：{}", redisUtil.lRemove(scheduleConflictKey, 1L, vo));
                    break;
                }
            }
        }
    }

    /**
     * 批量进入暂存区
     *
     * @param scheduleIds 日程编号集合
     */
    @Override
    public void cacheSchedule(List<String> scheduleIds) {
        List<SystemTaskSchedule> systemTaskSchedules = scheduleMapper.selectBatchIds(scheduleIds);
        if (CollectionUtil.isNotEmpty(systemTaskSchedules)) {
            for (SystemTaskSchedule systemTaskSchedule : systemTaskSchedules) {
                String accountId = String.valueOf(systemTaskSchedule.getAccountId());
                String scheduleConflictKey = SCHEDULE_CACHE_KEY.concat(accountId);

                ScheduleConflictCacheDTO conflictCache = PropertyUtils.copy(systemTaskSchedule, ScheduleConflictCacheDTO.class);

                if (systemTaskSchedule.getTaskData() != null) {
                    conflictCache.putAll(systemTaskSchedule.getTaskData());
                }

                Account account = accountRepository.getById(accountId);
                if (account != null) {
                    conflictCache.setAccountId(accountId);
                    conflictCache.setAccount(account.getAppAccount());
                }

                conflictCache.setCacheId(UUID.randomUUID().toString());

                if (systemTaskSchedule.getProgramId() != null) {
                    conflictCache.put("programId", String.valueOf(systemTaskSchedule.getProgramId()));
                }
                if (systemTaskSchedule.getAppId() != null) {
                    conflictCache.put("appId", String.valueOf(systemTaskSchedule.getAppId()));
                }
                if (systemTaskSchedule.getId() != null) {
                    conflictCache.put("id", String.valueOf(systemTaskSchedule.getId()));
                }
                if (systemTaskSchedule.getTemplateId() != null) {
                    conflictCache.put("templateId", String.valueOf(systemTaskSchedule.getTemplateId()));
                }

                redisUtil.lSet(scheduleConflictKey, conflictCache);
                logger.info("日程加入暂存区: accountId={}, scheduleId={}, cacheId={}",
                        accountId, systemTaskSchedule.getId(), conflictCache.getCacheId());

                // 撤销尚未触发的延迟任务（Redis ZSet 中的项），避免暂存后扫描器仍按 score 触发
                eventPublisher.publishEvent(new ScheduleDelayCancelEvent(systemTaskSchedule.getId(), "CACHE"));
            }
            scheduleMapper.delete(new LambdaQueryWrapper<SystemTaskSchedule>().in(SystemTaskSchedule::getId, scheduleIds));
        }
    }

    /**
     * 批量删除暂存区日程
     *
     * @param dto 日程
     */
    @Override
    public void delCacheSchedule(ScheduleCDelCacheDTO dto) {
        String scheduleConflictKey = SCHEDULE_CACHE_KEY.concat(dto.getAccountId());
        List<Object> objects = redisUtil.lGet(scheduleConflictKey, 0, -1);
        if (CollectionUtil.isNotEmpty(objects)) {
            List<ScheduleConflictCacheDTO> cachedSchedules = PropertyUtils.toBean(objects, ScheduleConflictCacheDTO.class);
            for (int i = 0; i < cachedSchedules.size(); i++) {
                if (dto.getCacheId().equals(cachedSchedules.get(i).getCacheId())) {
                    List<Object> remaining = new ArrayList<>(objects);
                    remaining.remove(i);
                    redisUtil.del(scheduleConflictKey);
                    if (CollectionUtil.isNotEmpty(remaining)) {
                        redisUtil.lSet(scheduleConflictKey, remaining);
                    }
                    logger.info("删除暂存区日程: accountId={}, cacheId={}", dto.getAccountId(), dto.getCacheId());
                    break;
                }
            }
        }
    }

    /**
     * 获取暂存区日程信息
     *
     * @param scheduleCacheDTO 账号编号
     * @return 日程信息
     */
    @Override
    public List<ScheduleAccountVo> getCacheSchedule(ScheduleCacheQueryDTO scheduleCacheDTO) {
        List<ScheduleAccountVo> result = new ArrayList<>();
        if (ObjectUtil.isEmpty(scheduleCacheDTO.getAccountIds())) {
            return result;
        }

        for (String accountId : scheduleCacheDTO.getAccountIds()) {
            String scheduleCacheKey = SCHEDULE_CACHE_KEY.concat(accountId);
            List<Object> objects = redisUtil.lGet(scheduleCacheKey, 0, -1);
            if (ObjectUtil.isNotEmpty(objects)) {
                List<ScheduleAccountVo> vos = PropertyUtils.toBean(objects, ScheduleAccountVo.class);
                result.addAll(vos);
            }
        }
        return result;
    }

}
