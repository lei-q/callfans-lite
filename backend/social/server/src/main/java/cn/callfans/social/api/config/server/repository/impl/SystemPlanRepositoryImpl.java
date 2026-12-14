package cn.callfans.social.api.config.server.repository.impl;


import cn.callfans.framework.job.CallfansJobService;


import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.framework.cache.RedisUtil;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.social.api.config.api.enums.*;
import cn.callfans.social.api.config.api.dto.account.AccountBatchJoinPlanDTO;
import cn.callfans.social.api.config.api.dto.account.AccountJoinPlanDTO;
import cn.callfans.social.api.config.api.dto.account.AccountJoinPlanPageDTO;
import cn.callfans.social.api.config.api.dto.plan.*;
import cn.callfans.social.api.config.api.dto.task.TaskDTO;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.vo.plan.PlanAccountsVo;
import cn.callfans.social.api.config.api.vo.plan.PlanDetailVo;
import cn.callfans.social.api.config.api.vo.plan.PlanPageVo;
import cn.callfans.social.api.config.api.vo.plan.PlanPageVo.PlanRlt;
import cn.callfans.social.api.config.api.vo.plan.PlanScheduleVo;
import cn.callfans.framework.aspectj.DataScopeAspect;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.server.mapper.AccountMapper;
import cn.callfans.social.api.config.server.mapper.SystemPlanMapper;
import cn.callfans.social.api.config.server.mapper.SystemPlanRelMapper;
import cn.callfans.social.api.config.api.service.ISystemTaskService;
import cn.callfans.commons.local.ISysUserService;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.ReflectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.callfans.social.api.config.api.enums.ExecuteType.SINGLE;
import static cn.callfans.social.api.config.api.enums.PlanAccountState.ENABLE;
import static cn.callfans.social.api.config.api.enums.PlanState.*;
import static cn.callfans.social.api.config.api.utils.RedisKeyUtils.PLAN_SCHEDULE_TASK_TEMPLATE;

/**
 * @描述：系统计划相关服务
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月08日 16:44
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Service
@DS(DB.CS)

public class SystemPlanRepositoryImpl extends BaseRepositoryImpl<SystemPlan> implements SystemPlanRepository {

    private static final Logger logger = LoggerFactory.getLogger(SystemPlanRepositoryImpl.class);

//    @Value("${callfans.job.groupId}")
//    private Integer jobGroup;

    @Resource
    private SystemPlanMapper systemPlanMapper;
    @Resource
    private SystemPlanRelRepository planRelRepository;

    @Resource
    private SystemPlanRelMapper systemPlanRelMapper;

    @Resource
    private AccountMapper accountMapper;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private SystemTaskScheduleRepository taskScheduleRepository;
    @Resource
    private ISystemTaskService taskService;

    @Resource
    private CallfansJobService callfansJobService;

    @Resource
    private RedisUtil redisUtil;
    @Resource
    private ApplicationRepository applicationRepository;
    /**
     * 计划日程模板服务类
     */
    @Resource
    private SystemScheduleTemplateRepository planScheduleTemplateRepository;

    @Resource
    private UserAccountRepository userAccountRepository;
    @Resource
    private ISysUserService ssoClient;

    @Resource
    private MessageSource messageSource;

    @Resource
    private DynamicFormRepository dynamicFormRepository;

    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public String addOrUpdateSystemPlan(PlanUpdDTO systemPlan) {
        SystemPlan entity;
        // v1.5.1 日程独立服务于账号
        if (StrUtil.isBlank(systemPlan.getPlanId())) {
            if (StrUtil.isBlank(systemPlan.getPlanName())) {
                String message = messageSource.getMessage("plan.name.required",
                        null, "计划名称字符不可为空", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            // 新增计划信息
            entity = systemPlan.toEntity();
            entity.setPlanName(createPlanName(new StringBuilder(entity.getPlanName())));
            if (Objects.isNull(systemPlan.getPlanScope())) entity.setPlanScope(PlanScope.PUBLIC);
            systemPlanMapper.insert(entity);
            Long dbPlanId = entity.getId();
            // 计划发布更新并启用计划下日程相关信息
            planScheduleTemplateRepository.updateTemplate(entity, systemPlan.getTaskSchedules());
            // 私有计划优先账户绑定
            if (StrUtil.isNotBlank(systemPlan.getAccountId()) && systemPlan.getPlanScope().equals(PlanScope.PRIVATE)) {
                Account account = accountMapper.selectById(systemPlan.getAccountId());
                List<PlanUpdDTO.UpTaskSchedule> taskSchedules = systemPlan.getTaskSchedules();
                taskSchedules.forEach(taskSchedule -> taskSchedule.put("accountId", systemPlan.getAccountId()));
                if (StrUtil.isEmpty(account.getDeviceIp())) {
                    // 先处理未绑定设备的账号
                    account.setDeviceIp("-");
                }
                systemPlanRelMapper.insert(SystemPlanRel.builder().planId(dbPlanId).targetId(Long.valueOf(systemPlan.getAccountId()))
                        .targetValue(account.getAppAccount().concat("/").concat(account.getDeviceIp())).state(PlanAccountState.DISABLED)
                        .build());
                taskScheduleRepository.addOrEditTaskSchedule(entity, systemPlan.getTaskSchedules());
            }
        } else {
            // 更新计划信息
            SystemPlan originPlan = this.getById(systemPlan.getPlanId());
            if (StrUtil.isNotBlank(systemPlan.getPlanName()) && !originPlan.getPlanName().equals(systemPlan.getPlanName())) {
                systemPlan.setPlanName(createPlanName(new StringBuilder(systemPlan.getPlanName())));
            }
            entity = PropertyUtils.copy(systemPlan, SystemPlan.class);
            entity.setId(originPlan.getId());
            switch (systemPlan.getPlanState()) {
                case PUBLISH -> {
                    // 获取当前有效的模板信息
                    List<SystemScheduleTemplate> scheduleTemplates = planScheduleTemplateRepository.getService().list(Wrappers.lambdaQuery(SystemScheduleTemplate.class)
                            .eq(SystemScheduleTemplate::getPlanId, originPlan.getId())
                            .and(i -> i.eq(SystemScheduleTemplate::getScheduleType, SINGLE).ge(SystemScheduleTemplate::getExecutionTime, new Date())
                                    .or().ge(SystemScheduleTemplate::getEndTime, new Date())));
                    if (null == systemPlan.getTaskSchedules()) systemPlan.setTaskSchedules(new ArrayList<>());
                    long count = systemPlan.getTaskSchedules().stream().filter(taskSchedule ->
                            LocalDateTime.now().isBefore(taskSchedule.getExecutionTime()) ||
                                    (taskSchedule.getEndTime() != null && LocalDateTime.now().isBefore(taskSchedule.getEndTime()))).count();
                    // CALLFANS-193 【计划管理】计划下没有日程时，进行发布，应该不能发布
                    if ((Objects.isNull(scheduleTemplates) || scheduleTemplates.isEmpty()) && count == 0) {
                        // 计划过期更新并计划下日程相关信息
                        String message = messageSource.getMessage("plan.no.valid.tasks",
                                null, "请补充计划下有效任务后提交", LocaleContextHolder.getLocale());
                        throw new BusinessException(message);
                    }
                    List<String> addScheduleIds = systemPlan.getTaskSchedules().stream().map(TaskDTO::getScheduleId).filter(Objects::nonNull).toList();
                    scheduleTemplates.forEach(schedule -> {
                        if (!addScheduleIds.contains(schedule.getId().toString())) {
                            PlanUpdDTO.UpTaskSchedule upTaskSchedule = PropertyUtils.copy(schedule, PlanUpdDTO.UpTaskSchedule.class);
                            upTaskSchedule.setScheduleId(schedule.getId().toString());
                            systemPlan.getTaskSchedules().add(upTaskSchedule);
                        }
                    });
                    systemPlanMapper.updateById(entity);
                    // 计划发布更新并启用计划下日程相关信息
//                    taskScheduleRepository.addOrEditTaskSchedule(entity, systemPlan.getTaskSchedules());
                    if (count != 0) {
                        planScheduleTemplateRepository.updateTemplate(entity, systemPlan.getTaskSchedules());
                        taskScheduleRepository.updateTaskSchedule(entity, systemPlan.getTaskSchedules());
                    }
                }
                case OBSOLETE -> {
                    // 处理废弃计划时判断账号与计划下日程关联是否启用
                    boolean enablePlan = planRelRepository.getService().exists(Wrappers.lambdaQuery(SystemPlanRel.class)
                            .eq(SystemPlanRel::getPlanId, originPlan.getId())
                            .eq(SystemPlanRel::getState, ENABLE));
                    if (enablePlan) {
                        String message = messageSource.getMessage("plan.has.active.accounts",
                                null, "选中的计划中存在启用状态，不可废弃", LocaleContextHolder.getLocale());
                        throw new BusinessException(message);
                    }

                    boolean delFlag = taskService.exists(Wrappers.lambdaQuery(SystemTask.class)
                            .eq(SystemTask::getPlanId, systemPlan.getPlanId())
                            .and(i -> i.eq(SystemTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION)
                                    .or().eq(SystemTask::getTaskStatus, TaskStatusEnum.IN_QUEUE)));
                    if (delFlag) {
                        String message = messageSource.getMessage("plan.has.running.tasks",
                                null, "选中的计划中存在执行中或队列中任务，不可删除", LocaleContextHolder.getLocale());
                        throw new BusinessException(message);
                    }
                    else {
                        systemPlanMapper.updateById(entity);
                        // 若废弃计划，则停止callfans-job任务
                        taskScheduleRepository.stopPlanJob(originPlan.getId());
                    }
                }
                case EXPIRE -> {
                    long count = systemPlan.getTaskSchedules().stream().filter(taskSchedule -> LocalDateTime.now().
                            isBefore(taskSchedule.getExecutionTime())
                            || (taskSchedule.getEndTime() != null && LocalDateTime.now().isBefore(taskSchedule.getEndTime()))).count();
                    if (count > 0) {
                        entity.setPlanState(PlanState.PUBLISH);
                        // 计划过期更新并计划下日程相关信息
                        systemPlanMapper.updateById(entity);
                    }
                    planScheduleTemplateRepository.updateTemplate(entity, systemPlan.getTaskSchedules());
                    taskScheduleRepository.updateTaskSchedule(entity, systemPlan.getTaskSchedules());
//                    taskScheduleRepository.addOrEditTaskSchedule(entity, systemPlan.getTaskSchedules());
                }
                default -> {
                    // 缺省保存
                    systemPlanMapper.updateById(entity);
                    planScheduleTemplateRepository.updateTemplate(entity, systemPlan.getTaskSchedules());
                    taskScheduleRepository.updateTaskSchedule(entity, systemPlan.getTaskSchedules());
//                    taskScheduleRepository.addOrEditTaskSchedule(entity, systemPlan.getTaskSchedules());
                }
            }
        }
        // 处理日程删除相关逻辑
        planScheduleTemplateRepository.deleteBatchTaskSchedule(systemPlan.getDelScheduleIds());
//        taskScheduleRepository.deleteBatchTaskSchedule(systemPlan.getDelScheduleIds());
        return String.valueOf(entity.getId());
    }

    @Override
    public Page<PlanAccountsVo> pageAccountSystemPlan(PlanAccountPageDTO pageDto) {
//        Map<String, String> params = (Map<String, String>) ReflectUtil.getFieldValue(pageDto, DataScopeAspect.PARAMS);
//        if(CollUtil.isEmpty(params)){
//            params = new HashMap<>();
//        }

        Page<PlanAccountsVo> page = new Page<>();

        // 获取当前登录用户信息
        Long userId = SecurityUtils.getUserId();
        boolean isAdmin = SecurityUtils.isAdmin(userId);

        // 查询已关联计划的账号信息
        List<SystemPlanRel> systemPlanRels = systemPlanRelMapper.selectList(Wrappers.lambdaQuery(SystemPlanRel.class).eq(SystemPlanRel::getPlanId, pageDto.getPlanId()));
        // 整合账号信息ID集合，用于notin判断
        List<Long> existAccountIds = systemPlanRels.stream().map(SystemPlanRel::getTargetId).toList();
        // 查询已禁用的应用集合
        List<ApplicationManagement> disabledManagements = applicationRepository.list(Wrappers.lambdaQuery(ApplicationManagement.class).eq(ApplicationManagement::getApplicationStatus, 1));
        List<Long> disabledManagementIds = disabledManagements.stream().map(ApplicationManagement::getId).toList();

        // 构建查询条件
        LambdaQueryWrapper<Account> queryWrapper = Wrappers.lambdaQuery(pageDto.toEntity())
                .and(StrUtil.isNotBlank(pageDto.getSearchValue()), i -> i.like(Account::getAppAccount, pageDto.getSearchValue())
                        .or().like(Account::getDeviceIp, pageDto.getSearchValue()).or().like(Account::getDeviceAliases, pageDto.getSearchValue()))
                .notIn(!existAccountIds.isEmpty(), Account::getId, existAccountIds)
                .notIn(!disabledManagementIds.isEmpty(), Account::getAppId, disabledManagementIds)
//                .apply(CollUtil.isNotEmpty(params), params.get(DataScopeAspect.DATA_SCOPE))
                .orderByDesc(Account::getCreateTime).orderByDesc(Account::getId);

        // 添加用户权限过滤逻辑
        if (!isAdmin) {
            // 获取用户绑定的账号 ID 列表
            List<Long> userAccountIds = userAccountRepository.getService().list(
                            new LambdaQueryWrapper<UserAccount>()
                                    .eq(UserAccount::getUserId, userId))
                    .stream()
                    .map(UserAccount::getAccountId)
                    .toList();

            // 拼接权限条件：创建者是自己 或者 账号属于用户绑定的账号列表
            queryWrapper.and(wrapper -> wrapper
                    .eq(Account::getCreatorId, userId.toString())
                    .or()
                    .in(!userAccountIds.isEmpty(), Account::getId, userAccountIds));
        }

        // 分页查询并转换结果
        IPage<Account> voiPage = accountRepository.pageList(pageDto, queryWrapper, records -> JSONUtil.toBean(JSONUtil.parseObj(records), Account.class));

        if (voiPage != null && !voiPage.getRecords().isEmpty()) {
            page = new Page<>(voiPage.getCurrent(), voiPage.getSize(), voiPage.getTotal());
            page.setRecords(PropertyUtils.copy(voiPage.getRecords(), PlanAccountsVo.class));
        }
        return page;
    }

    @Override
    public IPage<PlanAccountsVo> pageAccountJoinSystemPlan(PlanAccountJoinPageDTO pageDto) {
        Long userId = SecurityUtils.getUserId();
        pageDto.setUserId(userId.toString());
        pageDto.setIsAdmin(SecurityUtils.isAdmin(userId));
        return accountMapper.pageList(new Page<>(pageDto.getCurrent(), pageDto.getSize()), PropertyUtils.copy(pageDto, AccountJoinPlanPageDTO.class));
    }

    @Override
    public IPage<PlanPageVo> pageSystemPlan(PlanPageDTO dto) {

        Map<String, String> params = (Map<String, String>) ReflectUtil.getFieldValue(dto, DataScopeAspect.PARAMS);
        if (CollUtil.isEmpty(params)) {
            params = new HashMap<>();
        }

        // 获取当前登录用户信息
        Long userId = SecurityUtils.getUserId();
        boolean isAdmin = SecurityUtils.isAdmin(userId);

        // 获取用户有权访问的账号ID列表（自己创建的账号 + 分配给自己的账号）
        List<Long> accessibleAccountIds = new ArrayList<>();
        if (!isAdmin) {
            // 查询用户创建的账号
            List<Account> userCreatedAccounts = accountMapper.selectList(Wrappers.lambdaQuery(Account.class)
                    .eq(Account::getCreatorId, userId.toString()));
            List<Long> userCreatedAccountIds = userCreatedAccounts.stream()
                    .map(Account::getId)
                    .toList();

            // 查询分配给用户的账号
            List<UserAccount> userAccounts = userAccountRepository.getService().list(
                    Wrappers.lambdaQuery(UserAccount.class).eq(UserAccount::getUserId, userId));
            List<Long> assignedAccountIds = userAccounts.stream()
                    .map(UserAccount::getAccountId)
                    .toList();

            // 合并两种账号
            accessibleAccountIds.addAll(userCreatedAccountIds);
            accessibleAccountIds.addAll(assignedAccountIds);
        }

        List<SystemPlan> publicPlans = this.systemPlanMapper.selectList(Wrappers.lambdaQuery(SystemPlan.class)
//                .eq(SystemPlan::getPlanState, PlanState.PUBLISH)
                .eq(SystemPlan::getPlanScope, PlanScope.PUBLIC));
        List<Long> planIds = new ArrayList<>(publicPlans.stream().map(SystemPlan::getId).toList());
        Map<Long, SystemPlanRel> planAccStateMap = new HashMap<>();
        // 若查询计划下关联的账号或设备IP信息
        List<SystemPlanRel> relPlanIdsByTargetValue = systemPlanRelMapper.getRelPlanIdsByTargetValue(dto.getSearchValue(), dto.getAccountId());

        if (StrUtil.isNotBlank(dto.getSearchValue()) || StrUtil.isNotBlank(dto.getAccountId())) {
            if (StrUtil.isNotBlank(dto.getSearchValue())) {
                // 若传递查询条件，则查询符合查询参数的planid
                planIds.clear();
                planIds.add(0L);
                planIds.addAll(relPlanIdsByTargetValue.stream().map(SystemPlanRel::getPlanId).toList());
            }
            if (StrUtil.isNotBlank(dto.getAccountId())) {
                // 传参账号id，仅查询账号下关联计划
                planIds.removeIf(relPlanIdsByTargetValue.stream().map(SystemPlanRel::getPlanId).toList()::contains);
            }

            planAccStateMap.putAll(relPlanIdsByTargetValue.stream().collect(Collectors.toMap(SystemPlanRel::getPlanId, each -> each, (o1, o2) -> o1)));
        }
        String planName = dto.getPlanName();
        dto.setPlanName(null);
        IPage<PlanPageVo> planPageVoIPage = this.pageList(dto, Wrappers.lambdaQuery(dto.toEntity())
                        .eq(dto.getId() != null, SystemPlan::getId, dto.getId())
                        .like(StrUtil.isNotBlank(planName), SystemPlan::getPlanName, planName)
                        .and(!planIds.isEmpty() || StrUtil.isEmpty(dto.getSearchValue()),
                                i -> i.in(!planIds.isEmpty(), SystemPlan::getId, planIds).or()
                                        .eq(StrUtil.isEmpty(dto.getSearchValue()), SystemPlan::getPlanScope, PlanScope.PRIVATE))
                        .apply(CollUtil.isNotEmpty(params), params.get(DataScopeAspect.DATA_SCOPE))
                        .orderByDesc(SystemPlan::getUpdateTime),
                records -> JSONUtil.toBean(JSONUtil.parseObj(records), PlanPageVo.class));
        planPageVoIPage.getRecords().forEach(record -> {
            List<SystemPlanRel> systemPlanRels = systemPlanRelMapper.selectList(Wrappers.<SystemPlanRel>lambdaQuery()
                    .eq(SystemPlanRel::getPlanId, record.getId()));

            // 过滤掉用户无权限访问的账号关联关系
            if (!isAdmin && !accessibleAccountIds.isEmpty()) {
                systemPlanRels = systemPlanRels.stream()
                        .filter(rel -> accessibleAccountIds.contains(rel.getTargetId()))
                        .collect(Collectors.toList());
            } else if (!isAdmin && accessibleAccountIds.isEmpty()) {
                // 如果非管理员且没有可访问的账号，则清空关联关系
                systemPlanRels.clear();
            }

            record.setRelationships(PropertyUtils.toBean(systemPlanRels, PlanRlt.class));
            if (StrUtil.isNotBlank(dto.getAccountId())) {
                // 同步更新账号与计划关联状态
                SystemPlanRel systemPlanRel = planAccStateMap.get(Long.valueOf(record.getId()));
                record.setRltState(PlanAccountState.DISABLED.name());
                if (null != systemPlanRel) {
                    record.setRltState(systemPlanRel.getState().name());
                }
            }
//            if ((Objects.isNull(dto.getPlanState()) || EXPIRE.equals(dto.getPlanState())) && !record.getPlanState().equals(OBSOLETE.name()) && !record.getPlanState().equals(DRAFT.name())) {
//                List<SystemScheduleTemplate> planTemplates = planScheduleTemplateRepository.list(Wrappers.lambdaQuery(SystemScheduleTemplate.class)
//                        .eq(SystemScheduleTemplate::getPlanId, record.getId()));
//                long count = planTemplates.stream().filter(template -> (SINGLE.name().equals(template.getScheduleType()) && template.getExecutionTime().isAfter(LocalDateTime.now()))
//                        || (Objects.nonNull(template.getEndTime()) && template.getEndTime().isAfter(LocalDateTime.now()))).count();
//                if (count == 0) {
//                    record.setPlanState(EXPIRE.name());
//                }
//            }
            cn.callfans.commons.core.domain.entity.SysUser ssoResult = ssoClient.selectUserById(Long.valueOf(record.getCreatorId()));
            if (ObjectUtil.isNotEmpty(ssoResult)) {
                if (ObjectUtil.isNotEmpty(ssoResult.getNickName())) {
                    record.setCreateUserName(ssoResult.getNickName());
                } else {
                    record.setCreateUserName("管理员");
                }
            } else {
                record.setCreateUserName("管理员");
            }
        });
        return planPageVoIPage;
    }


    @Override
    public IPage<PlanPageVo> accountPlanPage(PlanPageDTO dto) {
        IPage<PlanPageVo> planPageVoIPage = new Page<>();
        List<SystemPlanRel> relPlanIdsByTargetValue = systemPlanRelMapper.getRelPlanIdsByTargetValue(dto.getSearchValue(), dto.getAccountId());
        if (null == relPlanIdsByTargetValue || relPlanIdsByTargetValue.isEmpty()) {
            return planPageVoIPage;
        }
        Map<Long, SystemPlanRel> planAccStateMap = new HashMap<>
                (relPlanIdsByTargetValue.stream().collect(Collectors.toMap(SystemPlanRel::getPlanId, each -> each, (o1, o2) -> o1)));
//        planAccStateMap.putAll();

        List<Long> rlts = relPlanIdsByTargetValue.stream().map(SystemPlanRel::getPlanId).toList();

        planPageVoIPage = this.pageList(dto, Wrappers.lambdaQuery(SystemPlan.class)
                        .eq(StrUtil.isNotBlank(dto.getPlanScope()), SystemPlan::getPlanScope, dto.getPlanScope())
                        .like(StrUtil.isNotBlank(dto.getPlanName()), SystemPlan::getPlanName, dto.getPlanName())
                        .in(SystemPlan::getId, rlts).orderByDesc(SystemPlan::getUpdateTime)
                        .orderByDesc(SystemPlan::getPlanState),
                records -> JSONUtil.toBean(JSONUtil.parseObj(records), PlanPageVo.class));

        planPageVoIPage.getRecords().forEach(record -> {

            if (StrUtil.isNotBlank(dto.getAccountId())) {
                // 同步更新账号与计划关联状态
                SystemPlanRel systemPlanRel = planAccStateMap.get(Long.valueOf(record.getId()));
                record.setRelationships(List.of(
                        PlanRlt.builder().id(systemPlanRel.getId().toString()).planId(record.getId()).state(systemPlanRel.getState()).targetId(dto.getAccountId())
                                .targetValue(systemPlanRel.getTargetValue()).build()
                ));
                record.setRltState(PlanAccountState.DISABLED.name());
                record.setRltState(systemPlanRel.getState().name());
            }
        });
        //CALLFANS-326 【任务管理】从计划管理那边过来的任务1.任务记录时间未显示2.点击失败跳转到日志页面，页面报错
        planPageVoIPage.setRecords(planPageVoIPage.getRecords().stream().sorted(Comparator.comparing(PlanPageVo::getRltState).reversed()).toList());
        return planPageVoIPage;
    }

    @Override
    public PlanDetailVo getPlanDetailByPlanIdAndTime(PlanDetailDTO dto) {
        SystemPlan plan = getById(dto.getPlanId());
        PlanDetailVo detailVo = PropertyUtils.copy(plan, PlanDetailVo.class);
        List<SystemScheduleTemplate> planScheduleVos1 = planScheduleTemplateRepository.getMapper().selectList(Wrappers.lambdaQuery(SystemScheduleTemplate.class)
                .eq(SystemScheduleTemplate::getPlanId, dto.getPlanId()));
        Collection<SystemScheduleTemplate> planScheduleVos = planScheduleVos1
                .stream()
                .collect(Collectors.toMap(SystemScheduleTemplate::getId, Function.identity(), (planScheduleVo, planScheduleVo2) -> {
                    if (planScheduleVo.getExecutionTime().isBefore(planScheduleVo2.getExecutionTime())) {
                        return planScheduleVo2;
                    }
                    return planScheduleVo;
                }))
                .values();
        List<PlanScheduleVo> planSchedules = new ArrayList<>();
        if (CollUtil.isNotEmpty(planScheduleVos)) {
            planScheduleVos.forEach(scheduleVo -> {
                PlanScheduleVo bean = PropertyUtils.toBean(scheduleVo, PlanScheduleVo.class);
                bean.put("scheduleName", scheduleVo.getScheduleName());
                bean.put("scheduleId", bean.getId());
                bean.setProgramId(scheduleVo.getProgramId().toString());
                bean.setAppId(scheduleVo.getAppId().toString());
                if (ObjectUtil.isNotEmpty(scheduleVo.getTaskData())){
                    bean.putAll(scheduleVo.getTaskData());
                }
                planSchedules.add(bean);
            });
        }

        detailVo.setPlanSchedules(planSchedules);
        return detailVo;
    }


    @Override
    public PlanAccountListDTO getPlanAccounts(String planId) {
        List<SystemPlanRel> systemPlanRels = systemPlanRelMapper.selectList(Wrappers.lambdaQuery(SystemPlanRel.class).eq(SystemPlanRel::getPlanId, planId));
        if (null != systemPlanRels && !systemPlanRels.isEmpty()) {
            return PlanAccountListDTO.builder().accountIds(systemPlanRels.stream().map(rel -> rel.getTargetId().toString()).toList())
                    .planId(planId).build();
        }
        return null;
    }

    @Override
    public void addOrUpdatePlanRel(AccountJoinPlanDTO joinPlanDTO) {
        List<SystemPlanRel> systemPlanRels = systemPlanRelMapper.selectList(Wrappers.<SystemPlanRel>lambdaQuery()
                .eq(SystemPlanRel::getTargetId, joinPlanDTO.getAccountId()).eq(SystemPlanRel::getDeleted, Boolean.FALSE));
        List<String> planIds = joinPlanDTO.getPlanIds();
        if (null != systemPlanRels && !systemPlanRels.isEmpty()) {
            // 去除已加入的计划
            List<Long> existPlanIds = systemPlanRels.stream().map(SystemPlanRel::getPlanId).toList();
            planIds.removeIf(planId -> existPlanIds.contains(Long.valueOf(planId)));
            if (planIds.isEmpty()) return;
        }
        Account account = accountMapper.selectById(joinPlanDTO.getAccountId());
        if (StrUtil.isEmpty(account.getDeviceIp())) {
            // 先处理未绑定设备的账号
            account.setDeviceIp("-");
        }
        // 处理账号与计划的关联关系
        List<SystemPlanRel> joins = new ArrayList<>();
        // 获取计划下全部日程模板
        List<SystemScheduleTemplate> scheduleTemplates = planScheduleTemplateRepository.getService().list(Wrappers.<SystemScheduleTemplate>
                lambdaQuery().in(SystemScheduleTemplate::getPlanId, joinPlanDTO.getPlanIds()));
        // 日程入参集合
        List<PlanUpdDTO.UpTaskSchedule> accountSchedules = PropertyUtils.copy(scheduleTemplates, PlanUpdDTO.UpTaskSchedule.class);
        accountSchedules.forEach(schedule -> schedule.put("accountId", account.getId()));
        accountSchedules.forEach(schedule -> schedule.put("taskTag", schedule.getTagId()));
        // 将集合分组 planId -> List<PlanUpdDTO.UpTaskSchedule>
        Map<Long, List<PlanUpdDTO.UpTaskSchedule>> planMap = accountSchedules.stream().collect(Collectors.groupingBy(PlanUpdDTO.UpTaskSchedule::getPlanId));
        planMap.keySet().forEach(planId -> {
            // 分批处理账号在计划下的日程生成任务
            SystemPlan plan = this.getMapper().selectById(planId);
            if (Objects.nonNull(plan)) {
                Integer i = taskScheduleRepository.addOrEditTaskSchedule(plan, planMap.get(planId));
                // 处理计划下日程与账号的关联关系
                if (i > 0) {
                    joins.add(SystemPlanRel.builder().state(PlanAccountState.DISABLED)
                            .targetId(account.getId()).targetValue(account.getAppAccount().concat("/").concat(account.getDeviceIp()))
                            .planId(planId)
                            .build());
                }
            }
        });
        // 计划-账号关系落表
        systemPlanRelMapper.insertOrUpdateBatch(joins);
    }

    @Override
    public void batchAddPlanRel(AccountBatchJoinPlanDTO joinPlanDTO) {
        List<String> accountIds = joinPlanDTO.getAccountIds();
        List<SystemPlanRel> systemPlanRels = systemPlanRelMapper.selectList(Wrappers.<SystemPlanRel>lambdaQuery()
                .in(SystemPlanRel::getPlanId, joinPlanDTO.getPlanId()).eq(SystemPlanRel::getDeleted, Boolean.FALSE));
        systemPlanRels.stream().map(targetId -> targetId.getTargetId().toString()).forEach(accountIds::remove);
        if (accountIds.isEmpty()) return;

        SystemPlan plan = this.getMapper().selectById(joinPlanDTO.getPlanId());
        // 获取计划下全部日程模板
        List<SystemScheduleTemplate> list = planScheduleTemplateRepository.getService().list(Wrappers.<SystemScheduleTemplate>
                lambdaQuery().eq(SystemScheduleTemplate::getPlanId, joinPlanDTO.getPlanId()));
        // 初始化日程入参集合
        List<PlanUpdDTO.UpTaskSchedule> dbAccountSchedules = new ArrayList<>();

        List<SystemPlanRel> joins = new ArrayList<>();
        accountIds.forEach(accountId -> {
            Account account = accountMapper.selectById(accountId);
            joins.add(SystemPlanRel.builder().state(PlanAccountState.DISABLED)
                    .targetId(account.getId()).targetValue(account.getAppAccount().concat("/").concat(account.getDeviceIp()))
                    .planId(Long.valueOf(joinPlanDTO.getPlanId()))
                    .build());
            List<PlanUpdDTO.UpTaskSchedule> accountSchedules = PropertyUtils.copy(list, PlanUpdDTO.UpTaskSchedule.class);
            accountSchedules.forEach(schedule -> {
                schedule.put("accountId", account.getId());
            });
            dbAccountSchedules.addAll(accountSchedules);
        });
        taskScheduleRepository.addOrEditTaskSchedule(plan, dbAccountSchedules);
        systemPlanRelMapper.insertOrUpdateBatch(joins);
    }

    @Override
    public void quitPlan(List<String> rltIds) {
        List<SystemPlanRel> systemPlanRels = systemPlanRelMapper.selectBatchIds(rltIds);
        List<Long> planIds = systemPlanRels.stream().map(SystemPlanRel::getPlanId).toList();
        boolean canDoExists = taskService.exists(Wrappers.lambdaQuery(SystemTask.class)
                .in(SystemTask::getPlanId, planIds)
                .and(i -> i.eq(SystemTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION)
                        .or().eq(SystemTask::getTaskStatus, TaskStatusEnum.IN_QUEUE)));
        if (canDoExists) {
            String message = messageSource.getMessage("plan.has.executing.schedules",
                    null, "计划下存在正在执行日程，不可删除", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        List<Long> delPlanIds = new ArrayList<>();
        systemPlanRels.forEach(rel -> {
            SystemPlan quitPlan = getById(rel.getPlanId());
            if (ENABLE.equals(rel.getState())) {
                String message = messageSource.getMessage("account.plan.enabled",
                        null, "该账号计划为启用状态，请停用后重试", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            // 若是私有计划，还需将私有计划删除
            if (PlanScope.PRIVATE.equals(quitPlan.getPlanScope())) delPlanIds.add(rel.getPlanId());
            // 删除job任务
            LambdaQueryWrapper<SystemTaskSchedule> eq = Wrappers.lambdaQuery(SystemTaskSchedule.class).eq(SystemTaskSchedule::getPlanId, rel.getPlanId())
                    .eq(SystemTaskSchedule::getAccountId, rel.getTargetId());
            List<SystemTaskSchedule> delSchedules = taskScheduleRepository.list(eq);
            delSchedules.forEach(sch -> callfansJobService.remove(sch.getJobId()));
            // 删除日程
            taskScheduleRepository.delBatch(eq);
        });
        systemPlanRelMapper.deleteBatchIds(rltIds);
        delBatchByIds(delPlanIds);


    }

    @Override
    public void startOrStopJobTask(PlanDisOrEnableDTO dto) {
        List<PlanDisOrEnableDTO.PlanAccountRlt> rlts = dto.getRlts();
        List<SystemPlanRel> systemPlanRels = new ArrayList<>(List.of());
        for (PlanDisOrEnableDTO.PlanAccountRlt planAccountRlt : rlts) {
            SystemPlanRel enableOne = systemPlanRelMapper.selectOne(Wrappers.lambdaQuery(SystemPlanRel.class)
                    .eq(SystemPlanRel::getState, ENABLE.name())
                    .eq(SystemPlanRel::getTargetId, planAccountRlt.getAccountId())
                    .ne(SystemPlanRel::getPlanId, 0));

            if (Objects.isNull(enableOne)) {
                enableOne = systemPlanRelMapper.selectOne(Wrappers.lambdaQuery(SystemPlanRel.class).eq(SystemPlanRel::getPlanId, planAccountRlt.getPlanId()).eq(SystemPlanRel::getTargetId, planAccountRlt.getAccountId()));
            }
            if (Objects.isNull(enableOne)) {
                enableOne = systemPlanRelMapper.selectById(planAccountRlt.getRltId());
            }
            if (ENABLE.equals(enableOne.getState()) && StrUtil.isNotBlank(planAccountRlt.getRltId())
                    && !planAccountRlt.getRltId().equals(String.valueOf(enableOne.getId()))
                    && dto.getPlanAccountState().name().equals(ENABLE.name())) {
                logger.info("操作计划状态失败");
//                continue;
                String message = messageSource.getMessage("other.plan.enabled",
                        new Object[]{enableOne.getTargetValue()},
                        enableOne.getTargetValue().concat("已启用了其他计划，请停用后再试"), LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            } else if (ENABLE.equals(enableOne.getState())
                    && !StrUtil.equals(planAccountRlt.getPlanId(), String.valueOf(enableOne.getPlanId()))
                    && dto.getPlanAccountState().name().equals(ENABLE.name())) {
                logger.info("操作计划状态失败");
                continue;
//                throw new BusinessException(enableOne.getTargetValue().concat("已启用了其他计划，请停用后再试"));
            }
            // 查看计划下是否有未过期日程
            enableOne.setState(dto.getPlanAccountState());
            systemPlanRels.add(enableOne);
            // 操作启停job任务
            List<SystemTaskSchedule> schedules = taskScheduleRepository.list(Wrappers.lambdaUpdate(SystemTaskSchedule.class).eq(SystemTaskSchedule::getPlanId, enableOne.getPlanId())
                    .eq(SystemTaskSchedule::getAccountId, enableOne.getTargetId()));
            schedules.forEach(schedule -> {
                switch (dto.getPlanAccountState()) {
                    case DISABLED -> {
                        // 停 -> 停止job后台
                       callfansJobService.stop(schedule.getJobId());
                    }
                    case ENABLE -> {
                        //启 -> 启动job后台
                        callfansJobService.start(schedule.getJobId());
                    }
                }
            });
        }
        systemPlanRelMapper.insertOrUpdateBatch(systemPlanRels);
    }

    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Long copyPlanByPlanId(String planId) {
        logger.info("复制计划：{}", planId);
        SystemPlan copyPlanCon = this.getById(planId);
        SystemPlan build = SystemPlan.builder().planScope(PlanScope.PUBLIC)
                .planState(DRAFT).planName(createCopyPlanName(new StringBuilder(copyPlanCon.getPlanName())))
                .build();
        systemPlanMapper.insert(build);
        // 复制计划下日程
        List<SystemScheduleTemplate> list = planScheduleTemplateRepository.list(Wrappers.lambdaQuery(SystemScheduleTemplate.class)
                .eq(SystemScheduleTemplate::getPlanId, planId)
                .eq(SystemScheduleTemplate::getDeleted, Boolean.FALSE));

        List<SystemScheduleTemplate> taskScheduleDbs = new ArrayList<>();
        if (Objects.nonNull(list) && !list.isEmpty()) {
            // 查询日程下所有的任务信息
            list.forEach(schedule -> {
                schedule.setPlanId(build.getId());
                schedule.setId(IdUtil.getSnowflakeNextId());
                SystemScheduleTemplate dto = PropertyUtils.toBean(schedule, SystemScheduleTemplate.class);
                taskScheduleDbs.add(dto);
            });
            planScheduleTemplateRepository.saveBatch(taskScheduleDbs);
        }
        logger.info("复制计划完成：newPlanId->{}", planId);
        return build.getId();
    }

    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void delBatchPlan(List<String> planIds) {
        boolean enablePlan = planRelRepository.getService().exists(Wrappers.lambdaQuery(SystemPlanRel.class)
                .in(!planIds.isEmpty(), SystemPlanRel::getPlanId, planIds).eq(SystemPlanRel::getState, ENABLE));

        if (enablePlan) {
            String message = messageSource.getMessage("plan.has.active.accounts",
                    null, "选中的计划中存在启用状态，不可删除", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        boolean delFlag = taskService.exists(Wrappers.lambdaQuery(SystemTask.class)
                .in(SystemTask::getPlanId, planIds).and(i -> i.eq(SystemTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION)
                        .or().eq(SystemTask::getTaskStatus, TaskStatusEnum.IN_QUEUE)));
        if (delFlag) {
            String message = messageSource.getMessage("plan.has.running.tasks",
                    null, "选中的计划中存在执行中或队列中任务，不可删除", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 删除计划信息
        if (getService().removeBatchByIds(planIds)) {
            List<SystemTaskSchedule> schedules = taskScheduleRepository.list(Wrappers.lambdaQuery(SystemTaskSchedule.class)
                    .in(!planIds.isEmpty(), SystemTaskSchedule::getPlanId, planIds)
                    .eq(SystemTaskSchedule::getDeleted, Boolean.FALSE));
            if (schedules != null && !schedules.isEmpty()) {
                // 删除计划下日程
                taskScheduleRepository.deleteBatchTaskSchedule(schedules.stream().map(schedule -> schedule.getId().toString()).toList());
            }
            // 删除计划与账号下关联关系
            planRelRepository.getService().remove(Wrappers.lambdaQuery(SystemPlanRel.class).in(!planIds.isEmpty(), SystemPlanRel::getPlanId, planIds));
        }
    }

    /**
     * 复制计划时生成计划名称是否需要补充“【复制】”
     *
     * @param planName 计划名称
     * @return 计划名称
     */
    private String createCopyPlanName(StringBuilder planName) {
        planName.insert(0, "【复制】");
        if (systemPlanMapper.exists(Wrappers.<SystemPlan>lambdaQuery().eq(SystemPlan::getPlanName, planName.toString())
                .eq(SystemPlan::getDeleted, Boolean.FALSE))) {
            if (planName.length() > 30) {
                String message = messageSource.getMessage("copy.plan.name.length.limit",
                        null, "复制可用计划名称不可大于30位", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            createCopyPlanName(planName);
        }
        return planName.toString();
    }

    /**
     * 校验计划状态
     *
     * @param planId
     * @param planState
     */
    private void chainOfResponsibility(String planId, PlanState planState) {
        if (this.getMapper().exists(Wrappers.lambdaQuery(SystemPlan.class).eq(SystemPlan::getId, planId)
                .eq(SystemPlan::getPlanState, planState))) {
            switch (planState) {
                case PUBLISH -> {
                    String message = messageSource.getMessage("plan.published",
                            null, "计划已发布，不能重复发布", LocaleContextHolder.getLocale());
                    throw new BusinessException(message);
                }
                case OBSOLETE -> {
                    String message = messageSource.getMessage("plan.obsolete",
                            null, "计划废弃，不能重复废弃", LocaleContextHolder.getLocale());
                    throw new BusinessException(message);
                }
            }
        }
    }

    /**
     * 新建计划时生成计划名称是否需要补充“（一）”
     *
     * @param planName 计划名称
     * @return 计划名称
     */
    private String createPlanName(StringBuilder planName) {
        if (systemPlanMapper.exists(Wrappers.<SystemPlan>lambdaQuery().eq(SystemPlan::getPlanName, planName.toString()))) {
//            planName = (planName).append("（一）");
            String message = messageSource.getMessage("plan.name.duplicate",
                    null, "计划名称重复", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
//            createPlanName(planName);
        }
        if (planName.length() > 30) {
            String message = messageSource.getMessage("plan.name.length.limit",
                    null, "可用计划名称不可大于30位", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        return planName.toString();
    }

    @Override
    public BaseMapper<SystemPlan> getMapper() {
        return this.systemPlanMapper;
    }

    @Override
    public IService<SystemPlan> getService() {
        return buildService(SystemPlan.class);
    }

    /**
     * 账号加入计划
     *
     * @param dto 账号编号
     */
    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void joinPlan(AccountJoinPlansDTO dto) {
        Account account = accountRepository.getById(dto.getAccountId());
        if (ObjectUtil.isEmpty(account)) {
            String message = messageSource.getMessage("account.not.exists",
                    null, "账号不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        if ("-".equals(account.getDeviceId()) || ObjectUtil.isEmpty(account.getDeviceId())) {
            String message = messageSource.getMessage("account.device.not.exists",
                    null, "该账号未绑定设备", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        SystemPlanRel enabledPlanRel = systemPlanRelMapper.selectOne(Wrappers.lambdaQuery(SystemPlanRel.class)
                .eq(SystemPlanRel::getTargetId, account.getId())
                .eq(SystemPlanRel::getState, ENABLE)
                .ne(SystemPlanRel::getPlanId, 0)
                .last("LIMIT 1"));

        if (ObjectUtil.isNotEmpty(enabledPlanRel)) {
            SystemPlan enabledPlan = this.getMapper().selectById(enabledPlanRel.getPlanId());
            String planName = ObjectUtil.isNotEmpty(enabledPlan) ? enabledPlan.getPlanName() : "";
            String message = messageSource.getMessage("account.has.enabled.plan",
                    new Object[]{planName},
                    "该账号已启用[" + planName + "]计划，请关闭其他计划后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        List<SystemPlan> allPlans = this.getMapper().selectList(Wrappers.lambdaQuery(SystemPlan.class)
                .eq(SystemPlan::getPlanState, PUBLISH));

        if (ObjectUtil.isEmpty(allPlans)) {
            String message = messageSource.getMessage("plan.not.exists",
                    null, "没有匹配到相应的计划,请添加计划后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        List<SystemPlanRel> joins = new ArrayList<>();
        List<PlanUpdDTO.UpTaskSchedule> allSchedules = new ArrayList<>();

        for (SystemPlan plan : allPlans) {
            List<SystemScheduleTemplate> planSchedules = planScheduleTemplateRepository.list(
                    new LambdaQueryWrapper<SystemScheduleTemplate>()
                            .eq(SystemScheduleTemplate::getPlanId, plan.getId()));

            if (ObjectUtil.isEmpty(planSchedules)) {
                continue;
            }

            List<SystemScheduleTemplate> accountSchedules = planSchedules.stream()
                    .filter(schedule -> schedule.getAppId().equals(account.getAppId()))
                    .toList();

            if (ObjectUtil.isEmpty(accountSchedules)) {
                continue;
            }

            List<Long> programIds = accountSchedules.stream()
                    .map(SystemScheduleTemplate::getProgramId)
                    .distinct()
                    .toList();

            List<DynamicForm> collectPrograms = dynamicFormRepository.list(new LambdaQueryWrapper<DynamicForm>()
                    .in(DynamicForm::getId, programIds)
                    .eq(DynamicForm::getProgramCategory, MobileTaskCategory.COLLECT));

            if (ObjectUtil.isEmpty(collectPrograms)) {
                continue;
            }

            List<Long> collectProgramIds = collectPrograms.stream().map(DynamicForm::getId).toList();

            List<SystemScheduleTemplate> collectSchedules = accountSchedules.stream()
                    .filter(schedule -> collectProgramIds.contains(schedule.getProgramId()))
                    .toList();

            if (ObjectUtil.isEmpty(collectSchedules)) {
                continue;
            }

            List<PlanUpdDTO.UpTaskSchedule> accountScheduleList = PropertyUtils.copy(collectSchedules, PlanUpdDTO.UpTaskSchedule.class);
            accountScheduleList.forEach(schedule -> {
                schedule.put("accountId", account.getId());
                schedule.put("taskTag", schedule.getTagId());
            });
            allSchedules.addAll(accountScheduleList);

            if (StrUtil.isEmpty(account.getDeviceIp())) {
                account.setDeviceIp("-");
            }

            joins.add(SystemPlanRel.builder()
                    .state(PlanAccountState.DISABLED)
                    .targetId(account.getId())
                    .targetValue(account.getAppAccount().concat("/").concat(account.getDeviceIp()))
                    .planId(plan.getId())
                    .build());
        }

        if (ObjectUtil.isEmpty(allSchedules) || joins.isEmpty()) {
            String message = messageSource.getMessage("plan.not.exists",
                    null, "没有匹配到相应的计划,请添加计划后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        SystemPlan firstPlan = this.getMapper().selectById(joins.get(0).getPlanId());
        if (ObjectUtil.isEmpty(firstPlan)) {
            String message = messageSource.getMessage("plan.not.exists",
                    null, "没有匹配到相应的计划,请添加计划后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        if (!PUBLISH.equals(firstPlan.getPlanState())) {
            String message = messageSource.getMessage("plan.not.publish",
                    new Object[]{firstPlan.getPlanName()},
                    "计划[" + firstPlan.getPlanName() + "]未发布,请发布后重试", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        taskScheduleRepository.addOrEditTaskSchedule(firstPlan, allSchedules);


        if (!joins.isEmpty()) {
            systemPlanRelMapper.insertOrUpdateBatch(joins);

            SystemPlanRel firstJoin = joins.get(0);
            List<PlanDisOrEnableDTO.PlanAccountRlt> rlts = List.of(
                    PlanDisOrEnableDTO.PlanAccountRlt.builder()
                            .rltId(String.valueOf(firstJoin.getId()))
                            .accountId(String.valueOf(firstJoin.getTargetId()))
                            .planId(String.valueOf(firstJoin.getPlanId()))
                            .build()
            );

            PlanDisOrEnableDTO planDisOrEnableDTO = new PlanDisOrEnableDTO();
            planDisOrEnableDTO.setPlanAccountState(PlanAccountState.ENABLE);
            planDisOrEnableDTO.setRlts(rlts);
            this.startOrStopJobTask(planDisOrEnableDTO);

            account.setCollectionSwitch(Boolean.TRUE);
            accountRepository.updateById(account);
        }
    }

    /**
     * 账号退出计划
     *
     * @param accountId 账号编号
     */
    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void quitAccountPlan(String accountId) {
        Account account = accountRepository.getById(accountId);
        if (ObjectUtil.isEmpty(account)) {
            String message = messageSource.getMessage("account.not.exists",
                    null, "账号不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 修改账号的采集开关
        account.setCollectionSwitch(Boolean.FALSE);
        accountRepository.updateById(account);

        List<SystemPlanRel> allPlanRels = systemPlanRelMapper.selectList(
                new LambdaQueryWrapper<SystemPlanRel>()
                        .eq(SystemPlanRel::getTargetId, account.getId())
                        .ne(SystemPlanRel::getPlanId, 0));

        if (ObjectUtil.isEmpty(allPlanRels)) {
            return;
        }

        List<Long> allPlanIds = allPlanRels.stream().map(SystemPlanRel::getPlanId).distinct().toList();

        List<SystemScheduleTemplate> allTemplates = planScheduleTemplateRepository.list(
                new LambdaQueryWrapper<SystemScheduleTemplate>()
                        .in(SystemScheduleTemplate::getPlanId, allPlanIds)
                        .eq(SystemScheduleTemplate::getAppId, account.getAppId()));

        if (ObjectUtil.isEmpty(allTemplates)) {
            return;
        }

        List<Long> programIds = allTemplates.stream().map(SystemScheduleTemplate::getProgramId).distinct().toList();
        List<DynamicForm> collectPrograms = dynamicFormRepository.list(new LambdaQueryWrapper<DynamicForm>()
                .in(DynamicForm::getId, programIds)
                .eq(DynamicForm::getProgramCategory, MobileTaskCategory.COLLECT));

        if (ObjectUtil.isEmpty(collectPrograms)) {
            return;
        }

        List<Long> collectProgramIds = collectPrograms.stream().map(DynamicForm::getId).toList();
        List<Long> collectPlanIds = allTemplates.stream()
                .filter(template -> collectProgramIds.contains(template.getProgramId()))
                .map(SystemScheduleTemplate::getPlanId)
                .distinct()
                .toList();

        List<SystemPlanRel> collectPlanRels = allPlanRels.stream()
                .filter(rel -> collectPlanIds.contains(rel.getPlanId()))
                .toList();

        if (ObjectUtil.isEmpty(collectPlanRels)) {
            return;
        }

        List<Long> relIds = collectPlanRels.stream().map(SystemPlanRel::getId).toList();

        for (Long planId : collectPlanIds) {
            List<SystemTaskSchedule> schedules = taskScheduleRepository.list(
                    new LambdaQueryWrapper<SystemTaskSchedule>()
                            .eq(SystemTaskSchedule::getPlanId, planId)
                            .eq(SystemTaskSchedule::getAccountId, account.getId()));

            if (ObjectUtil.isNotEmpty(schedules)) {
                List<String> scheduleIds = schedules.stream()
                        .map(schedule -> String.valueOf(schedule.getId()))
                        .toList();

                try {
                    schedules.forEach(schedule -> {
                        if (null != schedule.getJobId()) {
                            callfansJobService.stop(schedule.getJobId());
                            callfansJobService.remove(schedule.getJobId());
                        }
                    });
                } catch (RuntimeException e) {
                    logger.error("同步删除job平台失败：{}", e.getMessage());
                }

                taskScheduleRepository.getService().removeBatchByIds(scheduleIds);
                redisUtil.delBatch(scheduleIds.stream()
                        .map(scheduleId -> PLAN_SCHEDULE_TASK_TEMPLATE.concat(scheduleId))
                        .toList());
                taskService.remove(new LambdaQueryWrapper<SystemTask>()
                        .in(SystemTask::getScheduleId, scheduleIds));
            }
        }

        systemPlanRelMapper.deleteBatchIds(relIds);

    }

}
