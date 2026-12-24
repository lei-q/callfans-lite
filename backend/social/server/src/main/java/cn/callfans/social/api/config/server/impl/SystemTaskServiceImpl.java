package cn.callfans.social.api.config.server.impl;


import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.server.service.task.TaskFailure;
import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.entity.SysUsers;
import cn.callfans.commons.core.domain.model.LoginUser;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.AdvancedFileTimeModifier;
import cn.callfans.commons.utils.EmptyUtil;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.commons.utils.bean.PropertyUtils;
import cn.callfans.framework.aspectj.DataScopeAspect;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.enums.DeviceStateEnum;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.mobile.server.impl.device.cloud.CloudDeviceRpaAddressResolver;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneLocalAdbGuard;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneMaterialPushService;
import cn.callfans.mobile.server.impl.device.cloud.CloudPhoneShellService;
import cn.callfans.mobile.server.impl.device.cloud.vo.CloudMaterialFile;
import cn.callfans.social.api.config.api.dto.forest.body.RunJobBody;
import cn.callfans.social.api.config.api.dto.task.*;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.EncodingEnum;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.ScriptPriorityEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.repository.MobileSuiteRepository;
import cn.callfans.social.api.config.api.repository.TaskTagRepository;
import cn.callfans.social.api.config.api.service.*;
import cn.callfans.social.api.config.api.vo.task.DownloadSystemTaskLogVO;
import cn.callfans.social.api.config.api.vo.task.TaskAddVO;
import cn.callfans.social.api.config.server.impl.dispatch.SystemTaskDispatchWriter;
import cn.callfans.social.api.config.server.job.BoardQueueService;
import cn.callfans.social.api.config.server.mapper.MobileSuiteOrgMapper;
import cn.callfans.social.api.config.server.mapper.SystemTaskLogHistoryMapper;
import cn.callfans.social.api.config.server.mapper.SystemTaskMapper;
import cn.callfans.social.api.config.server.producer.SystemTaskProducer;
import cn.callfans.social.api.config.server.utils.MaterialCountUtils;
import cn.callfans.commons.local.ISysUserService;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.ReflectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.alibaba.fastjson.JSON;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.gy.android.cmd.*;
import com.gy.android.cmdexec.ExecResult;
import com.gy.android.cmdexec.local.ExecLocal;
import com.gy.oss.OssUtil;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

@Slf4j
@Service
@DS(DB.CS)

public class SystemTaskServiceImpl extends ServiceImpl<SystemTaskMapper, SystemTask> implements ISystemTaskService/*, CacheService*/ {

    @Resource
    private IDynamicFormService dynamicFormService;
    @Resource
    private MobileSuiteRepository suiteRepository;
    @Resource
    private IMobileSuiteOrgService mobileSuiteOrgService;
    @Resource
    private MobileSuiteOrgMapper suiteOrgMapper;
    @Resource
    private IMobileDeviceService mobileDeviceService;
    @Resource
    private IApplicationManagementService applicationManagementService;
    @Resource
    private SystemTaskProducer systemTaskProducer;

    
    @Resource
    private ISystemTaskLogService systemTaskLogService;
    @Resource
    private cn.callfans.social.api.config.server.job.BoardQueueService boardQueueService;
    /**
     * 设备分组反查与派单路径共用。
     */
    @Resource
    private SystemTaskDispatchWriter systemTaskWriter;
    @Resource
    private AccountRepository accountRepository;

    @Resource
    private TaskTagRepository taskTagRepository;

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    private static final String PORT = "5555";

    /** Current page task log aggregation: device count / duration / fail reason */
    private static final class TaskRuntimeAgg {
        private final Set<String> deviceKeys = new HashSet<>();
        private final Set<String> failedDeviceKeys = new HashSet<>();
        private LocalDateTime minStart;
        private LocalDateTime maxEnd;
        private String failReason;
        private LocalDateTime failReasonTime;
    }

    /**
     * 任务通知去重 key 前缀：notify:task:{logId}:{state}，与 TaskExecutorService 保持一致
     */
    private static final String NOTIFY_DEDUP_KEY_PREFIX = "notify:task:";

    @Value("${gy.oss.endpoint:http://minio-sc:9000}")
    private String minioAddress;

    String diskPath = "/sdcard/Movies";

    @Resource
    private SystemTaskMapper systemTaskMapper;

    /**
     * 执行日志历史快照：重跑覆盖前归档上一轮结果
     */
    @Resource
    private SystemTaskLogHistoryMapper systemTaskLogHistoryMapper;

    /**
     * 云机执行地址解析：云机的 RPA 地址要换成「执行 IP + ADB 隧道端口」
     */
    @Resource
    private CloudDeviceRpaAddressResolver cloudDeviceRpaAddressResolver;

    /**
     * 云机命令执行（走云平台开放平台脚本接口）
     */
    @Resource
    private CloudPhoneShellService cloudPhoneShellService;

    /**
     * 云机本地 ADB 调用守卫：只建通道模式下应用不能自己连云机的 ADB
     */
    @Resource
    private CloudPhoneLocalAdbGuard cloudPhoneLocalAdbGuard;

    @Resource
    private OssUtil ossUtil;

    /**
     * 云机素材推送：走云平台开放平台的文件推送接口
     */
    @Resource
    private CloudPhoneMaterialPushService cloudPhoneMaterialPushService;

    @Resource
    private MessageSource messageSource;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    /**
     * 用户信息
     */
    @Resource
    private ISysUserService userService;


    /**
     * Batch aggregate current page task logs: device count, duration, fail reason.
     * One IN query, so no per-row log lookup.
     */
    private Map<String, TaskRuntimeAgg> loadTaskRuntimeAgg(List<SystemTask> tasks) {
        List<String> taskIds = tasks.stream()
                .map(SystemTask::getId)
                .filter(StrUtil::isNotBlank)
                .distinct()
                .toList();
        if (taskIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<SystemTaskLog> logs = systemTaskLogService.list(Wrappers.<SystemTaskLog>lambdaQuery()
                .select(SystemTaskLog::getId,
                        SystemTaskLog::getSystemTaskId,
                        SystemTaskLog::getDeviceId,
                        SystemTaskLog::getDeviceIp,
                        SystemTaskLog::getTaskStatus,
                        SystemTaskLog::getStartTime,
                        SystemTaskLog::getEndTime,
                        SystemTaskLog::getFailReason)
                .in(SystemTaskLog::getSystemTaskId, taskIds)
                .orderByDesc(SystemTaskLog::getId));
        Map<String, TaskRuntimeAgg> result = new HashMap<>();
        for (SystemTaskLog log : logs) {
            if (StrUtil.isBlank(log.getSystemTaskId())) {
                continue;
            }
            TaskRuntimeAgg agg = result.computeIfAbsent(log.getSystemTaskId(), key -> new TaskRuntimeAgg());
            String deviceKey = StrUtil.isNotBlank(log.getDeviceId()) ? log.getDeviceId() : log.getDeviceIp();
            if (StrUtil.isBlank(deviceKey)) {
                deviceKey = "log-" + log.getId();
            }
            agg.deviceKeys.add(deviceKey);
            if (log.getStartTime() != null
                    && (agg.minStart == null || log.getStartTime().isBefore(agg.minStart))) {
                agg.minStart = log.getStartTime();
            }
            if (log.getEndTime() != null
                    && (agg.maxEnd == null || log.getEndTime().isAfter(agg.maxEnd))) {
                agg.maxEnd = log.getEndTime();
            }
            if (TaskStatusEnum.FAIL.equals(log.getTaskStatus())
                    || TaskStatusEnum.TIMEOUT.equals(log.getTaskStatus())) {
                agg.failedDeviceKeys.add(deviceKey);
                String reason = log.getFailReason();
                if (StrUtil.isNotBlank(reason)
                        && (agg.failReason == null || (log.getStartTime() != null
                        && (agg.failReasonTime == null || log.getStartTime().isAfter(agg.failReasonTime))))) {
                    agg.failReason = reason;
                    agg.failReasonTime = log.getStartTime();
                }
            }
        }
        return result;
    }

    private static boolean isRunningTaskStatus(TaskStatusEnum status) {
        return TaskStatusEnum.IN_EXECUTION.equals(status)
                || TaskStatusEnum.BE_EXECUTED.equals(status)
                || TaskStatusEnum.IN_QUEUE.equals(status);
    }

    private QueryWrapper<SystemTask> buildTaskQuery(TaskPageDTO taskPageDTO) {
        // v1.5.2 增加账号信息及查询账号分组信息字段
        List<Long> accountIds = new ArrayList<>();
        List<String> taskIds = new ArrayList<>();
        List<String> creatorIds = new ArrayList<>();
        Map<String, String> params = (Map<String, String>) ReflectUtil.getFieldValue(taskPageDTO, DataScopeAspect.PARAMS);
        if (CollUtil.isEmpty(params)) {
            params = new HashMap<>();
        }

        // 若账号信息不为空，则需要查询到账号名信息
        if (StrUtil.isNotBlank(taskPageDTO.getAccName()) || StrUtil.isNotBlank(taskPageDTO.getAccGroupId()) || StrUtil.isNotBlank(taskPageDTO.getDeviceIp()) || CollUtil.isNotEmpty(taskPageDTO.getDeviceIds())) {
            if (StrUtil.isNotBlank(taskPageDTO.getAccName())) {
                List<Account> accounts = accountRepository.list(Wrappers.lambdaQuery(Account.class)
                        .like(Account::getAppAccount, taskPageDTO.getAccName())
                        .apply(CollUtil.isNotEmpty(params), params.get(DataScopeAspect.DATA_SCOPE))
                );
                if (!accounts.isEmpty()) {
                    accountIds.addAll(accounts.stream().map(Account::getId).toList());
                } else return null;
            }

            // 单条查询:device_id 与 分组/设备IP/账号 条件落在同一条日志行上判定。
            // 早先拆成"deviceIds 查一次 + 其余条件查一次,再在 Java 里取交集",但只传
            // deviceIds 时第二条的三个条件全部失效,会退化成 WHERE deleted=0 的全表扫,
            // 且两条都 SELECT *,把 task_pics/task_documents/ai_log/ai_photos(JSON)
            // 与 post_link(TEXT) 全读出来 —— 而结果只用得到 system_task_id / acc_id。
            // 合并后配合 idx_task_log_device_cover(device_id, deleted, suite_id,
            // acc_id, system_task_id) 走覆盖索引:不回表、不读大字段。
            // 语义上这是修正而非放宽:各条件作用于同一行才符合筛选预期,
            // 旧实现会把"设备A 执行过、但该行分组不符、而任务下别的设备行分组相符"
            // 的任务误纳进来。
            boolean deviceIdsProvided = CollUtil.isNotEmpty(taskPageDTO.getDeviceIds());
            List<SystemTaskLog> logs = systemTaskLogService.list(Wrappers.lambdaQuery(SystemTaskLog.class)
                    .select(SystemTaskLog::getSystemTaskId, SystemTaskLog::getAccId)
                    .in(deviceIdsProvided, SystemTaskLog::getDeviceId, taskPageDTO.getDeviceIds())
                    .eq(StrUtil.isNotBlank(taskPageDTO.getAccGroupId()), SystemTaskLog::getSuiteId, taskPageDTO.getAccGroupId())
                    .like(StrUtil.isNotBlank(taskPageDTO.getDeviceIp()), SystemTaskLog::getDeviceIp, taskPageDTO.getDeviceIp())
                    .in(!accountIds.isEmpty(), SystemTaskLog::getAccId, accountIds));
            if (logs.isEmpty()) return null;
            // 去重:同一任务同一账号的多条日志折叠掉,避免下方 SystemTask.id IN (...) 撑大
            taskIds.addAll(logs.stream()
                    .map(SystemTaskLog::getSystemTaskId)
                    .filter(StrUtil::isNotBlank)
                    .distinct()
                    .toList());
        }

        // 失败原因筛选：失败原因按日志聚合，先反查命中的任务ID，再与其它条件 AND。
        List<LocalDateTime> executionTimeRange = taskPageDTO.getExecutionTimeRange();
        List<String> failReasonTaskIds = new ArrayList<>();
        if (StrUtil.isNotBlank(taskPageDTO.getFailReason())) {
            LambdaQueryWrapper<SystemTaskLog> reasonQuery = Wrappers.<SystemTaskLog>lambdaQuery()
                    .select(SystemTaskLog::getSystemTaskId)
                    .and(w -> w.like(SystemTaskLog::getFailReason, taskPageDTO.getFailReason())
                            .or()
                            .like(SystemTaskLog::getAiLog, taskPageDTO.getFailReason()));
            if (executionTimeRange != null && executionTimeRange.size() >= 2) {
                reasonQuery.between(SystemTaskLog::getCreateTime,
                        executionTimeRange.get(0), executionTimeRange.get(1));
            }
            List<SystemTaskLog> reasonLogs = systemTaskLogService.list(reasonQuery);
            failReasonTaskIds.addAll(reasonLogs.stream()
                    .map(SystemTaskLog::getSystemTaskId)
                    .filter(StrUtil::isNotBlank)
                    .distinct()
                    .toList());
            if (failReasonTaskIds.isEmpty()) {
                return null;
            }
        }

        // 如果指定了用户名，需要通过SSO查询用户ID列表
        if (StrUtil.isNotBlank(taskPageDTO.getUserName())) {
            LoginUser loginUser = SecurityUtils.getLoginUser();
            if (loginUser != null && loginUser.getToken() != null) {
                try {

                    SysUsers sysUsers = new SysUsers();
                    sysUsers.setKeyword(taskPageDTO.getUserName());

                    List<SysUser> sysUserList = userService.selectUser(sysUsers);
                    if (ObjectUtil.isNotEmpty(sysUserList)) {
                        // 提取匹配用户的ID
                        creatorIds.addAll(sysUserList.stream().map(SysUser::getUserId).map(String::valueOf).toList());
                    } else {
                        return null;
                    }
                } catch (Exception e) {
                    log.warn("根据用户名模糊查询用户信息失败: {}", taskPageDTO.getUserName(), e);
                    return null;
                }
            }
        }

        // 用户传入的 taskIds:直接走 id IN (...)。插入在 QueryWrapper 初始化之前会 NPE,
        // 改用同 L249-251 一致的链式追加方式 — 见 QueryWrapper.lambda() 末尾。
        // 全空串场景返空分页,与矩阵总览 chipNodeIds 修复对称。
        boolean userTaskIdsProvided = CollUtil.isNotEmpty(taskPageDTO.getTaskIds());
        List<String> validUserTaskIds = userTaskIdsProvided
                ? taskPageDTO.getTaskIds().stream()
                        .filter(StrUtil::isNotBlank)
                        .map(String::trim)
                        .distinct()
                        .toList()
                : Collections.emptyList();
        if (userTaskIdsProvided && validUserTaskIds.isEmpty()) {
            return null;
        }

        // 构建查询条件
        QueryWrapper<SystemTask> queryWrapper = new QueryWrapper<>();
        queryWrapper.lambda()
                // 状态
                .eq(EmptyUtil.isNotNullOrEmpty(taskPageDTO.getTaskStatus()), SystemTask::getTaskStatus, taskPageDTO.getTaskStatus())
                // 应用ID
                .in(CollUtil.isNotEmpty(taskPageDTO.getAppIds()), SystemTask::getAppId, taskPageDTO.getAppIds())
                // 分组
                .eq(EmptyUtil.isNotNullOrEmpty(taskPageDTO.getGroupId()), SystemTask::getGroupId, taskPageDTO.getGroupId())
                // 设备ip
//                .like(EmptyUtil.isNotNullOrEmpty(taskPageDTO.getDeviceIp()), SystemTask::getDeviceIp, taskPageDTO.getDeviceIp())
                // 任务类型
                .in(CollUtil.isNotEmpty(taskPageDTO.getTaskTypeIds()), SystemTask::getTaskTypeId, taskPageDTO.getTaskTypeIds())
                // 任务名称
                .like(EmptyUtil.isNotNullOrEmpty(taskPageDTO.getTitle()), SystemTask::getTitle, taskPageDTO.getTitle())
                // 应用功能
                .eq(EmptyUtil.isNotNullOrEmpty(taskPageDTO.getProgramId()), SystemTask::getProgramId, taskPageDTO.getProgramId())
                // v1.5.2 支持账号及分组查询
                .in(!taskIds.isEmpty(), SystemTask::getId, taskIds)
                // 失败原因命中的 taskIds；与其它 IN 条件同时成立，即交集
                .in(!failReasonTaskIds.isEmpty(), SystemTask::getId, failReasonTaskIds)
                // 用户传入的 taskIds 多选:与 device/ip/accGroup 派生的 taskIds 走 IN 交集,
                // SQL 上是两个 IN(...) 子句同时成立 = 空 list.
                // 全空串场景已在调用前返空 Page(见上方 userTaskIdsProvided 短路)。
                .in(!validUserTaskIds.isEmpty(), SystemTask::getId, validUserTaskIds)
                // 根据创建人过滤
                .in(!creatorIds.isEmpty(), SystemTask::getCreatorId, creatorIds)
                .apply(CollUtil.isNotEmpty(params), params.get(DataScopeAspect.DATA_SCOPE));


        // 所属项目（0 = 日常任务 / project_id 为空；非零 = 按 project_id 查；null = 忽略）
        Long projectAffiliation = taskPageDTO.getProjectAffiliation();
        if (projectAffiliation != null) {
            if (projectAffiliation == 0L) {
                queryWrapper.lambda().and(w -> w.isNull(SystemTask::getProjectId));
            } else {
                queryWrapper.lambda().eq(SystemTask::getProjectId, projectAffiliation);
            }
        }

        if (executionTimeRange != null && executionTimeRange.size() >= 2) {
            // executionTimeRange 是展示用字符串（"开始-结束"），不能直接与时间做 BETWEEN；
            // 与导出接口保持一致，按任务创建时间过滤。
            queryWrapper.lambda()
                    .between(SystemTask::getCreateTime, executionTimeRange.get(0), executionTimeRange.get(1));
        }

        return queryWrapper;
    }

    /** 与列表使用同一数据权限和全部业务筛选条件。每个失败/超时任务按最近一条有原因的设备日志计一次。 */
    @Override
    public Map<String, Long> failureSummary(TaskPageDTO criteria) {
        Map<String, Long> counts = new LinkedHashMap<>();
        QueryWrapper<SystemTask> query = buildTaskQuery(criteria);
        if (query != null) {
            visitFailures(query, (id, category) -> {
                if (StrUtil.isBlank(criteria.getFailureCategory()) || category.equals(criteria.getFailureCategory())) {
                    counts.merge(category, 1L, Long::sum);
                }
            });
        }
        return counts;
    }

    private String failureCategory(SystemTask task, TaskRuntimeAgg agg) {
        return TaskFailure.classify(agg == null ? null : agg.failReason, task.getTaskStatus()).name();
    }

    private void visitFailures(QueryWrapper<SystemTask> query, java.util.function.BiConsumer<String, String> consumer) {
        // 游标分页，避免一次加载全部历史日志、任务参数和附件。
        QueryWrapper<SystemTask> failures = query.clone();
        failures.lambda().select(SystemTask::getId, SystemTask::getTaskStatus)
                .in(SystemTask::getTaskStatus, TaskStatusEnum.FAIL, TaskStatusEnum.TIMEOUT)
                .orderByDesc(SystemTask::getId);
        String before = null;
        while (true) {
            QueryWrapper<SystemTask> batch = failures.clone();
            batch.lambda().lt(before != null, SystemTask::getId, before).last("LIMIT 500");
            List<SystemTask> tasks = list(batch);
            Map<String, TaskRuntimeAgg> logs = loadTaskRuntimeAgg(tasks);
            for (SystemTask task : tasks) {
                consumer.accept(task.getId(), failureCategory(task, logs.get(task.getId())));
            }
            if (tasks.size() < 500) return;
            before = tasks.get(tasks.size() - 1).getId();
        }
    }

    @Override
    public Page<JSONObject> findPage(TaskPageDTO taskPageDTO) {
        QueryWrapper<SystemTask> queryWrapper = buildTaskQuery(taskPageDTO);
        if (queryWrapper == null) return new Page<>(taskPageDTO.getCurrent(), taskPageDTO.getSize(), 0);
        if (StrUtil.isNotBlank(taskPageDTO.getFailureCategory())) {
            List<String> matches = new ArrayList<>();
            visitFailures(queryWrapper, (id, category) -> {
                if (category.equals(taskPageDTO.getFailureCategory())) matches.add(id);
            });
            if (matches.isEmpty()) return new Page<>(taskPageDTO.getCurrent(), taskPageDTO.getSize(), 0);
            queryWrapper.lambda().in(SystemTask::getId, matches);
        }
        queryWrapper.lambda().orderByDesc(SystemTask::getCreateTime).orderByDesc(SystemTask::getId);
        Page<SystemTask> taskPage = new Page<>(taskPageDTO.getCurrent(), taskPageDTO.getSize());

        Page<SystemTask> page = this.page(taskPage, queryWrapper);
        Map<String, TaskRuntimeAgg> runtimeAggByTask = loadTaskRuntimeAgg(page.getRecords());

        List<JSONObject> objectList = page.getRecords().stream().map(item -> {
            JSONObject jsonObject = new JSONObject();
            jsonObject.putAll(JSONUtil.parseObj(item));
            if (ObjectUtil.isNotEmpty(item.getTaskData())){
                jsonObject.put("taskData", item.getTaskData());
            }
            SysUser sysUser = userService.selectUserById(Long.valueOf(item.getCreatorId()));
            if (Objects.nonNull(sysUser)) {
                jsonObject.put("createUserName", sysUser.getNickName());
            } else {
                jsonObject.put("createUserName", "管理员");
            }
            // 将状态枚举值转换为中文描述
            if (EmptyUtil.isNotNullOrEmpty(item.getTaskStatus())) {
                // 使用国际化获取任务状态的本地化显示值
                String localizedTaskStatus = messageSource.getMessage(
                        item.getTaskStatus().getContent(),
                        null,
                        item.getTaskStatus().getContent(),
                        LocaleContextHolder.getLocale()
                );
                jsonObject.put("taskStatus", localizedTaskStatus);
                jsonObject.put("taskStatusEnum", item.getTaskStatus());
            }

            // 任务运行聚合：执行设备数 / 耗时 / 失败原因
            TaskRuntimeAgg runtimeAgg = runtimeAggByTask.get(item.getId());
            if (item.getTaskStatus() == TaskStatusEnum.FAIL || item.getTaskStatus() == TaskStatusEnum.TIMEOUT) {
                jsonObject.put("failureCategory", failureCategory(item, runtimeAgg));
            }
            if (runtimeAgg != null) {
                jsonObject.put("deviceCount", runtimeAgg.deviceKeys.size());
                jsonObject.put("failedDeviceCount", runtimeAgg.failedDeviceKeys.size());
                if (StrUtil.isNotBlank(runtimeAgg.failReason)) {
                    jsonObject.put("failReason", runtimeAgg.failReason);
                }
                if (runtimeAgg.minStart != null) {
                    LocalDateTime durationEnd = runtimeAgg.maxEnd;
                    // 执行中的任务按“开始 → 当前”计算，避免只算到最后一台已结束的设备
                    if (isRunningTaskStatus(item.getTaskStatus())) {
                        durationEnd = LocalDateTime.now();
                    }
                    if (durationEnd != null) {
                        jsonObject.put("durationSeconds",
                                Math.max(0L, Duration.between(runtimeAgg.minStart, durationEnd).getSeconds()));
                    }
                }
            } else {
                jsonObject.put("deviceCount", 0);
                jsonObject.put("failedDeviceCount", 0);
            }

            // 鎺掗槦淇℃伅锛氫粎 IN_QUEUE 鐘舵€佹煡璇?Redis锛岄伩鍏嶅叏閲?N+1
            if (cn.callfans.social.api.config.api.enums.TaskStatusEnum.IN_QUEUE.equals(item.getTaskStatus())) {
                fillQueueInfo(jsonObject, item.getId());
            }

            // 将 taskData 转换为 JSONObject 后再合并
            if (EmptyUtil.isNotNullOrEmpty(item.getTaskData())) {
                JSONObject taskDataJson = JSONUtil.parseObj(item.getTaskData());

                DynamicForm dynamicForm = dynamicFormService.getById(item.getProgramId());
                if (ObjectUtil.isNotEmpty(dynamicForm) && ObjectUtil.isNotEmpty(dynamicForm.getForm())) {
                    List<Map<String, Object>> formConfig = dynamicForm.getForm();
                    Map<String, JSONArray> fieldDictOptionsMap = new HashMap<>();

                    formConfig.forEach(fieldConfig -> {
                        JSONObject fieldObj = JSONUtil.parseObj(fieldConfig);
                        String prop = fieldObj.getStr("prop");
                        JSONArray dictOptions = fieldObj.getJSONArray("dictOptions");
                        if (prop != null && ObjectUtil.isNotEmpty(dictOptions)) {
                            fieldDictOptionsMap.put(prop, dictOptions);
                        }
                    });

                    taskDataJson.forEach((key, value) -> {
                        JSONArray dictOptions = fieldDictOptionsMap.get(key);
                        if (ObjectUtil.isNotEmpty(dictOptions) && value instanceof String) {
                            String enumValue = String.valueOf(value);
                            boolean converted = false;

                            for (int i = 0; i < dictOptions.size(); i++) {
                                JSONObject option = dictOptions.getJSONObject(i);
                                String name = option.getStr("name");
                                if (enumValue.equals(name)) {
                                    String content = option.getStr("content");
                                    if (StrUtil.isNotBlank(content)) {
                                        try {
                                            String localizedValue = messageSource.getMessage(
                                                    content,
                                                    null,
                                                    content,
                                                    LocaleContextHolder.getLocale()
                                            );
                                            jsonObject.put(key, localizedValue);
                                            converted = true;
                                        } catch (Exception e) {
                                            log.debug("枚举转换失败，使用content值: key={}, value={}", key, content);
                                            jsonObject.put(key, content);
                                            converted = true;
                                        }
                                    }
                                    break;
                                }
                            }

                            if (!converted) {
                                jsonObject.put(key, value);
                            }
                        } else {
                            jsonObject.put(key, value);
                        }
                    });
                } else {
                    jsonObject.putAll(taskDataJson);
                }


                // 提取 postingId 列表中的 url 字段
                if (taskDataJson.containsKey("postingId")) {
                    JSONArray postingIdArray = taskDataJson.getJSONArray("postingId");
                    if (EmptyUtil.isNotNullOrEmpty(postingIdArray)) {
                        JSONObject firstPostingId = postingIdArray.getJSONObject(0);
                        String url = firstPostingId.getStr("url");
                        jsonObject.put("postingId", url);
                    }
                }
            }

            return jsonObject;
        }).toList();

        // 创建新的 Page 对象并设置记录列表
        Page<JSONObject> resultPage = new Page<>(page.getCurrent(), page.getSize(), page.getTotal());
        resultPage.setRecords(objectList);

        return resultPage;
    }

    /**
     * 填充排队信息到返回对象。
     * <p>
     * 仅对 IN_QUEUE 状态调用。根据 systemTaskId 查最新一条 SystemTaskLog，
     * 从 Redis {@code taskQueueMeta:{logId}} 与 {@code boardQueue:{nodeIp}} 读取
     * 排队原因、位置、前方任务数、等待起始时间等。
     */
    private void fillQueueInfo(JSONObject jsonObject, String systemTaskId) {
        if (StrUtil.isBlank(systemTaskId)) return;
        try {
            SystemTaskLog log = systemTaskLogService.getOne(
                    new LambdaQueryWrapper<SystemTaskLog>()
                            .eq(SystemTaskLog::getSystemTaskId, systemTaskId)
                            .orderByDesc(SystemTaskLog::getCreateTime)
                            .last("LIMIT 1"));
            if (log == null || log.getId() == null) return;
            Long logId = Long.valueOf(log.getId());
            BoardQueueService.QueueMeta meta = boardQueueService.getMeta(logId);
            if (meta == null) {
                // Redis 丢失时给出基础占位，避免前端无任何解释
                jsonObject.set("queueStatus", "WAITING");
                jsonObject.set("queueReasonText", "任务排队中");
                return;
            }
            String reasonCode = meta.getReason();
            cn.callfans.social.api.config.api.enums.TaskQueueReasonEnum reasonEnum =
                    cn.callfans.social.api.config.api.enums.TaskQueueReasonEnum.of(reasonCode);
            String queueStatus = mapQueueStatus(reasonCode);
            String reasonText = buildQueueReasonText(reasonEnum, meta.getNodeIp(), logId);
            jsonObject.set("queueStatus", queueStatus);
            jsonObject.set("queueReason", reasonCode);
            jsonObject.set("queueReasonText", reasonText);
            jsonObject.set("queueNodeIp", meta.getNodeIp());
            if (StrUtil.isNotBlank(meta.getLastError())) {
                // 盒子最近一次拒绝的原始报文：用户/运维可据此判断是"盒子没空槽"还是"该 phone 配置被别的容器占着"
                jsonObject.set("queueLastError", meta.getLastError());
            }
            jsonObject.set("waitSince", meta.getSince());
            if (meta.getNodeIp() != null) {
                int pos = boardQueueService.positionOf(meta.getNodeIp(), logId);
                int ahead = boardQueueService.aheadCount(meta.getNodeIp(), logId);
                jsonObject.set("queuePosition", pos > 0 ? pos : null);
                jsonObject.set("aheadCount", ahead);
            }
        } catch (Exception e) {
            log.warn("填充排队信息异常, systemTaskId={}", systemTaskId, e);
        }
    }

    private static String mapQueueStatus(String reasonCode) {
        if (reasonCode == null) return "WAITING";
        switch (reasonCode) {
            case "GLOBAL_LIMIT": return "WAITING_GLOBAL_LIMIT";
            case "DEVICE_BUSY": return "WAITING_DEVICE_BUSY";
            case "BOARD_UNREACHABLE": return "WAITING_BOARD_UNREACHABLE";
            case "BOX_BUSY": return "WAITING_BOARD_BUSY";
            case "BOARD_SLOT_FULL":
            case "BOARD_SWAP_PENDING":
            case "SLOT_START_FAILED":
            default: return "WAITING_BOARD_SLOT";
        }
    }

    private static String buildQueueReasonText(
            cn.callfans.social.api.config.api.enums.TaskQueueReasonEnum reason, String nodeIp, Long logId) {
        if (reason == null) return "任务排队中";
        switch (reason) {
            case BOARD_SLOT_FULL:
                return "所在板卡" + (nodeIp != null ? "（" + nodeIp + "）" : "")
                        + "槽位已满，任务已进入队列，槽位释放后自动执行";
            case BOX_BUSY:
                return "所在板卡" + (nodeIp != null ? "（" + nodeIp + "）" : "")
                        + "正在执行其它开机操作，稍后自动重试";
            case SLOT_START_FAILED:
                return "所在板卡" + (nodeIp != null ? "（" + nodeIp + "）" : "")
                        + "有空闲槽位但本次开机未成功，正在自动重试";
            case GLOBAL_LIMIT:
                return "平台并发任务已达上限，正在等待空闲名额";
            case DEVICE_BUSY:
                return "该设备正在执行其他任务，完成后自动开始";
            case BOARD_UNREACHABLE:
                return "所在板卡连接异常，正在重试";
            case BOARD_SWAP_PENDING:
                return "正在换机，等待开机完成";
            case PRIORITY_WINDOW:
                return "同批任务按优先级排序中，稍后自动开始";
            default:
                return "任务排队中";
        }
    }

    /**
     * 保存任务
     *
     * @param taskDTO 任务
     */
    @Override
    public TaskAddVO saveTaskAndExecute(TaskDTO taskDTO, Boolean ignoredExcuNow) {

        // 查询应用功能
        DynamicForm dynamicForm = dynamicFormService.getById(taskDTO.getProgramId());
        if (EmptyUtil.isNullOrEmpty(dynamicForm)) {
            String message = messageSource.getMessage("app.function.not.exists",
                    null, "应用功能不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 查询应用
        ApplicationManagement applicationManagement = applicationManagementService.getById(taskDTO.getAppId());
        if (EmptyUtil.isNullOrEmpty(applicationManagement)) {
            String message = messageSource.getMessage("app.not.exists",
                    null, "应用不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }

        // 保存任务对象
        SystemTask systemTask = saveSystemTask(taskDTO, dynamicForm, applicationManagement);

        SystemTaskLog systemTaskLog = new SystemTaskLog();
        systemTaskLog.setTaskStatus(TaskStatusEnum.BE_EXECUTED);
        systemTaskLog.setSystemTaskId(systemTask.getId());

        // 构建任务日志列表对象
        List<SystemTaskLog> systemTaskLogs = new ArrayList<>(List.of(systemTaskLog));

        // 情况1: 直接根据设备执行任务
        if (EmptyUtil.isNotNullOrEmpty(taskDTO.getDeviceIds())) {

            // 获取设备id
            List<String> deviceIds = taskDTO.getDeviceIds();

            if (EmptyUtil.isNullOrEmpty(deviceIds)) {
                String message = messageSource.getMessage("device.cannot.be.empty",
                        null, "设备不能为空", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }

            // 查询所有设备信息，按状态分离在线/离线设备
            List<MobileDevice> allDevices = mobileDeviceService.listByIds(deviceIds);
            if (EmptyUtil.isNullOrEmpty(allDevices)) {
                String message = messageSource.getMessage("device.not.exists",
                        null, "设备不存在", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }

            List<MobileDevice> onlineDevices = allDevices.stream()
                    .filter(d -> DeviceStateEnum.ONLINE.name().equals(d.getDeviceStatus()))
                    .toList();
            List<MobileDevice> offlineDevices = allDevices.stream()
                    .filter(d -> !DeviceStateEnum.ONLINE.name().equals(d.getDeviceStatus()))
                    .toList();

            // 处理在线设备 → 立即执行
            if (CollUtil.isNotEmpty(onlineDevices)) {
                List<String> onlineDeviceIds = onlineDevices.stream()
                        .map(d -> String.valueOf(d.getId())).toList();
                List<DeviceAccountDTO> mobileDevices = filterOnlineDevice(onlineDeviceIds, taskDTO.getAppId());

                deviceIds = mobileDevices.stream().map(mobileDevice -> String.valueOf(mobileDevice.getDeviceId())).toList();

                taskDTO.put("deviceIds", deviceIds);

                // ★ 修复：调度中心发起任务时设置分组
                //   原实现拿所有 mobileSuiteOrgs 关联的所有 suite 取第一个，
                //   既不按 sortOrder 排、也可能取到不在线设备的分组（如果有 1 个 device 在 A 组 1 个在 B 组，会随机取）。
                //   改为复用 SystemTaskDispatchWriter#applyDeviceFirstGroup：按 sortOrder / id 升序第一条
                //   取"该设备的主分组"，避免在多设备 / 多分组场景下选错。
                if (CollUtil.isNotEmpty(deviceIds)) {
                    // 取 filterOnlineDevice 后仍在的"第一台在线设备"的 deviceCode
                    // deviceIds 是 String 形式的 mobile_device.id 列表，对应回 MobileDevice
                    Long firstOnlinePk = Long.valueOf(deviceIds.get(0));
                    MobileDevice firstOnlineDevice = onlineDevices.stream()
                            .filter(d -> firstOnlinePk.equals(d.getId()))
                            .findFirst().orElse(null);
                    if (firstOnlineDevice != null) {
                        // 传设备主键 PK，避免按 deviceCode 反查时命中多条同名设备抛 TooManyResultsException
                        systemTaskWriter.applyDeviceFirstGroup(systemTask, String.valueOf(firstOnlineDevice.getId()));
                    }
                }
                this.updateById(systemTask);

                // 将设备信息转换为Map，便于快速查找
                Map<String, DeviceAccountDTO> deviceMap = mobileDevices.stream()
                        .collect(Collectors.toMap(device -> String.valueOf(device.getDeviceId()), device -> device));

                // 重新收集任务日志
                systemTaskLogs.clear();
                deviceIds.forEach(deviceId -> {
                    DeviceAccountDTO mobileDevice = deviceMap.get(deviceId);
                    SystemTaskLog taskLog = new SystemTaskLog();
                    taskLog.setTaskStatus(TaskStatusEnum.BE_EXECUTED);
                    taskLog.setDeviceId(deviceId);
                    taskLog.setAccId(mobileDevice.getAccId());
                    taskLog.setSuiteId(mobileDevice.getSuiteId());
                    taskLog.setDeviceIp(mobileDevice.getDeviceIp());
                    taskLog.setDeviceNum(mobileDevice.getDeviceIdx());
                    taskLog.setDeviceAliases(mobileDevice.getDeviceAliases());
                    taskLog.setSystemTaskId(systemTask.getId());
                    systemTaskLogs.add(taskLog);
                });

                // 批量保存任务日志
                systemTaskLogService.saveOrUpdateBatch(systemTaskLogs);
                // SQLite 批量插入（MyBatis-Plus saveOrUpdateBatch）不回填自增主键到实体，
                // 必须按 systemTaskId 回查补全 log.id；否则下游消息 logId 为空会被队列拒绝，
                // 任务状态停在 IN_QUEUE（队列中）但永远不会被派发执行。
                backfillTaskLogIds(systemTask, systemTaskLogs);

                //立即执行任务
                if (!ignoredExcuNow) {
                    executeNow(taskDTO, systemTask, dynamicForm, systemTaskLogs);
                }
            }

            // 处理离线设备：直接加入二级缓存 (toDoTask/{deviceIp})，由 TaskScheduled#scanToDoTask 按规则开启
            // （与 scanToDoTask 的逻辑一致：允许离线的设备执行任务，由定时扫描抢占 AI Box 槽位并主动开机）
            if (CollUtil.isNotEmpty(offlineDevices)) {
                // ★ 修复：离线设备路径此前完全不写分组。
                //   取第一台离线设备按 sortOrder 升序的"主分组"写入 systemTask（与在线路径共用 applyDeviceFirstGroup）。
                //   只在第一台离线设备上调用一次：避免 groupId 被多台设备的"非主分组"覆盖。
                boolean offlineGroupApplied = false;
                for (MobileDevice offlineDevice : offlineDevices) {
                    try {
                        String deviceIp = offlineDevice.getDeviceIp();
                        if (StrUtil.isBlank(deviceIp)) {
                            log.warn("离线设备无 deviceIp，跳过排队, deviceId={}", offlineDevice.getId());
                            continue;
                        }

                        // ★ 复用 applyDeviceFirstGroup：第一台离线设备写入分组后即停（传主键 PK）
                        if (!offlineGroupApplied) {
                            systemTaskWriter.applyDeviceFirstGroup(systemTask, String.valueOf(offlineDevice.getId()));
                            offlineGroupApplied = true;
                        }

                        // 创建排队任务日志
                        SystemTaskLog pendingLog = new SystemTaskLog();
                        pendingLog.setTaskStatus(TaskStatusEnum.IN_QUEUE);
                        pendingLog.setDeviceId(String.valueOf(offlineDevice.getId()));
                        pendingLog.setDeviceIp(deviceIp);
                        pendingLog.setDeviceNum(offlineDevice.getDeviceIdx());
                        pendingLog.setDeviceAliases(offlineDevice.getDeviceAliases());
                        pendingLog.setSystemTaskId(systemTask.getId());
                        // ★ 补齐账号/分组绑定（此前离线路径完全不写 accId/suiteId，
                        // 导致 schedule 列表 taskId 匹配只能靠 deviceIp 兜底）
                        try {
                            DeviceAccountDTO binding = PropertyUtils.copy(
                                    suiteOrgMapper.listDeviceAcc(offlineDevice.getId().toString(), taskDTO.getAppId()),
                                    DeviceAccountDTO.class);
                            if (binding != null) {
                                pendingLog.setAccId(binding.getAccId());
                                pendingLog.setSuiteId(binding.getSuiteId());
                            }
                        } catch (Exception e) {
                            log.warn("离线设备补齐账号绑定失败, deviceId={}", offlineDevice.getId(), e);
                        }
                        systemTaskLogService.save(pendingLog);
                        // 单条 save 在 SQLite 下同样可能拿不到回填主键，统一回查补齐
                        backfillTaskLogIds(systemTask, List.of(pendingLog));

                        // 构建执行参数
                        RunJobBody runJobBody = createRunJobBody(String.valueOf(offlineDevice.getId()), dynamicForm, taskDTO, systemTask);

                        // 获取用户ID
                        Long userId;
                        try {
                            LoginUser loginUser = SecurityUtils.getLoginUser();
                            userId = loginUser != null ? loginUser.getUserId() : Long.valueOf(systemTask.getCreatorId());
                        } catch (AuthenticationCredentialsNotFoundException e) {
                            // ID为1是管理员，兼容 callfans-job 发起的入列请求
                            userId = Long.valueOf(systemTask.getCreatorId());
                        }

                        // 构建消息体并直接推入二级缓存
                        SystemTaskMessageDTO messageDTO = new SystemTaskMessageDTO();
                        messageDTO.setSystemTask(systemTask);
                        messageDTO.setSystemTaskLog(pendingLog);
                        messageDTO.setDeviceId(String.valueOf(offlineDevice.getId()));
                        messageDTO.setRunJobBody(runJobBody);
                        messageDTO.setDynamicForm(dynamicForm);
                        messageDTO.setTaskDTo(taskDTO);
                        messageDTO.setUserId(userId);
                        // ★ 初始化 AIBOX 槽位抢占失败的计时起点（t3 超时兜底修复）:
                        //   TaskExecutorService.tryAcquireAiboxSlotOrEnqueue 的超时判断依赖 slotFailSince,
                        //   若首次入队时不设置, 消息从队列反序列化后每次都会被重置为当前时间,
                        //   连续抢占失败永远不会触发超时置 FAIL, 任务无限循环重试。
                        messageDTO.setSlotFailSince(System.currentTimeMillis());

                        redisTemplate.opsForList().rightPush(
                                cn.callfans.social.api.config.server.job.TaskExecutorService.TODO_TASK_KEY_PREFIX + deviceIp,
                                messageDTO);

                        log.info("离线设备直接加入二级缓存排队, deviceId={}, deviceIp={}", offlineDevice.getId(), deviceIp);
                    } catch (Exception e) {
                        log.error("离线设备排队处理异常, deviceId={}", offlineDevice.getId(), e);
                    }
                }
                // ★ 修复：离线设备首次 applyDeviceFirstGroup 后落库（与在线路径 updateById 对称）
                if (offlineGroupApplied) {
                    this.updateById(systemTask);
                }

                // ★ 修复（t1 状态口径统一）：离线设备全部入队后，把 SystemTask 主表状态翻成 IN_QUEUE。
                //   此前主表在 saveSystemTask 时写死为 BE_EXECUTED, 离线分支只翻了 SystemTaskLog,
                //   前端查询 SystemTask.taskStatus 就永远显示"待执行"。
                //   条件 UPDATE 带终态保护（与 TaskExecutorService.enqueue 同口径）,
                //   避免覆盖已被并发置为 CANCEL/FAIL 的状态。
                try {
                    boolean stQueued = this.update(new LambdaUpdateWrapper<SystemTask>()
                            .eq(SystemTask::getId, systemTask.getId())
                            .notIn(SystemTask::getTaskStatus,
                                    TaskStatusEnum.SUCCESS, TaskStatusEnum.FAIL,
                                    TaskStatusEnum.CANCEL, TaskStatusEnum.TIMEOUT)
                            .set(SystemTask::getTaskStatus, TaskStatusEnum.IN_QUEUE));
                    if (stQueued) {
                        systemTask.setTaskStatus(TaskStatusEnum.IN_QUEUE);
                        log.info("离线设备全部入队, SystemTask 主表状态翻 IN_QUEUE, systemTaskId={}, offlineCount={}",
                                systemTask.getId(), offlineDevices.size());
                    } else {
                        log.warn("离线设备入队后 SystemTask 主表已被并发置为终态, 跳过 IN_QUEUE 翻状态, systemTaskId={}",
                                systemTask.getId());
                    }
                } catch (Exception e) {
                    log.error("离线设备入队后 SystemTask 主表翻 IN_QUEUE 异常, systemTaskId={}", systemTask.getId(), e);
                }
            }
        }

        return BeanUtil.toBean(systemTask, TaskAddVO.class);

    }

    /**
     * 保存任务
     *
     * @param taskDTO 任务
     */
    @Override
    // @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.REPEATABLE_READ, rollbackFor = Exception.class)
    public TaskAddVO saveTaskAndExecute(TaskDTO taskDTO) {

        return saveTaskAndExecute(taskDTO, false);

    }

    /**
     * 回填任务日志主键 id。
     * <p>
     * SQLite + MyBatis-Plus 的 saveOrUpdateBatch 批量插入不会把数据库自增主键回填到实体对象，
     * 导致后续 SystemTaskMessageDTO.systemTaskLog.id 为空：
     * BoardQueueService.enqueue 以 logId 识别任务，logId 为空会直接跳过入队，任务就会永久停在
     * “队列中”。这里按 systemTaskId 从库里回查并按 deviceId 对应回填。
     */
    private void backfillTaskLogIds(SystemTask systemTask, List<SystemTaskLog> logs) {
        if (systemTask == null || StrUtil.isBlank(systemTask.getId()) || CollUtil.isEmpty(logs)) {
            return;
        }
        boolean missing = logs.stream().anyMatch(l -> l != null && StrUtil.isBlank(l.getId()));
        if (!missing) {
            return;
        }
        try {
            List<SystemTaskLog> persisted = systemTaskLogService.list(new LambdaQueryWrapper<SystemTaskLog>()
                    .eq(SystemTaskLog::getSystemTaskId, systemTask.getId()));
            if (CollUtil.isEmpty(persisted)) {
                log.warn("回填任务日志ID失败: 未查到已保存日志, systemTaskId={}", systemTask.getId());
                return;
            }
            Set<String> usedIds = new HashSet<>();
            for (SystemTaskLog l : logs) {
                if (l != null && StrUtil.isNotBlank(l.getId())) {
                    usedIds.add(l.getId());
                }
            }
            for (SystemTaskLog target : logs) {
                if (target == null || StrUtil.isNotBlank(target.getId())) {
                    continue;
                }
                SystemTaskLog match = persisted.stream()
                        .filter(p -> p != null && StrUtil.isNotBlank(p.getId()) && !usedIds.contains(p.getId()))
                        .filter(p -> Objects.equals(p.getDeviceId(), target.getDeviceId()))
                        .findFirst()
                        .orElseGet(() -> persisted.stream()
                                .filter(p -> p != null && StrUtil.isNotBlank(p.getId()) && !usedIds.contains(p.getId()))
                                .findFirst().orElse(null));
                if (match != null) {
                    target.setId(match.getId());
                    usedIds.add(match.getId());
                }
            }
        } catch (Exception e) {
            log.warn("回填任务日志ID异常, systemTaskId={}, err={}", systemTask.getId(), e.getMessage());
        }
    }

    public SystemTask saveSystemTask(TaskDTO taskDTO, DynamicForm dynamicForm, ApplicationManagement applicationManagement) {

        SystemTask systemTask = new SystemTask();
        systemTask.setPlanId(taskDTO.getPlanId());
        if (StrUtil.isNotBlank(taskDTO.getScheduleId())) {
            systemTask.setScheduleId(Long.valueOf(taskDTO.getScheduleId()));
        }
        systemTask.setGroupId(taskDTO.getGroupId());
        systemTask.setProgramId(taskDTO.getProgramId());
        systemTask.setTitle(taskDTO.getTitle());
        systemTask.setAppId(taskDTO.getAppId());
        systemTask.setCreatorId(taskDTO.getCreatorId());
        systemTask.setUpdatorId(taskDTO.getCreatorId());

        // 解析json字段
        List<Map<String, Object>> form = dynamicForm.getForm();

        // 创建一个 Map 来存储 prop 和 value
        Map<String, Object> dataMap = new LinkedHashMap<>();
        JSONArray jsonArray = JSONUtil.parseArray(form);
        jsonArray.forEach(item -> {
            JSONObject entries = JSONUtil.parseObj(item);
            String prop = entries.getStr("prop");
            Object value = taskDTO.get(prop);
            // 将 prop 和 value 封装成 Map
            dataMap.put(prop, value);

            // 获取 mode 类型，优先从 taskDTO 获取，其次从 entries 获取
            String mode = String.valueOf(taskDTO.getOrDefault(prop + "_mode", entries.getStr("mode")));
            if (StrUtil.isNotBlank(mode) && !"null".equals(mode) && !"fixed".equals(mode)) {
                // 保存 mode
                dataMap.put(prop + "_mode", mode);

                // 根据不同模式保存对应参数
                if ("range".equals(mode)) {
                    Object min = taskDTO.containsKey(prop + "_min") ? taskDTO.get(prop + "_min") : entries.get("min");
                    Object max = taskDTO.containsKey(prop + "_max") ? taskDTO.get(prop + "_max") : entries.get("max");
                    if (min != null) dataMap.put(prop + "_min", min);
                    if (max != null) dataMap.put(prop + "_max", max);
                } else if ("increment".equals(mode)) {
                    Object initial = taskDTO.containsKey(prop + "_initial") ? taskDTO.get(prop + "_initial") : entries.get("initialValue");
                    Object step = taskDTO.containsKey(prop + "_step") ? taskDTO.get(prop + "_step") : entries.get("step");
                    if (initial != null) dataMap.put(prop + "_initial", initial);
                    if (step != null) dataMap.put(prop + "_step", step);
                }
            }
        });
        systemTask.setTaskData(dataMap);

        systemTask.setTaskType(dynamicForm.getProgramName());
        systemTask.setTaskTypeId(dynamicForm.getId());
        systemTask.setAppName(applicationManagement.getApplicationName());
        systemTask.setProgramCategory(dynamicForm.getProgramCategory());
        // 执行优先级：跟随脚本配置，未配置时默认中级
        systemTask.setPriority(ScriptPriorityEnum.normalizeOrDefault(dynamicForm.getPriority()));
        systemTask.setTaskTag(buildTagPath(taskDTO));
        // ★ Fix-A：显式把 taskStatus 设为 BE_EXECUTED，避免依赖 DB 默认值。
        //   入库后状态由下游消费者更新（executeIn/dispatch→IN_EXECUTION, enqueue→IN_QUEUE）。
        //   显式赋值便于排查"卡在 BE_EXECUTED"是字段未设置还是下游未更新。
        systemTask.setTaskStatus(TaskStatusEnum.BE_EXECUTED);
        // 保存任务
        this.saveOrUpdate(systemTask);
        return systemTask;
    }

    /**
     * 构建标签路径
     * @param taskDTO 任务
     * @return 标签路径
     */
    private String buildTagPath(TaskDTO taskDTO) {
        String tagId = taskDTO.getTagId();
        if (StrUtil.isBlank(tagId)) {
            return "";
        }

        // 递归构建路径：从当前标签向上遍历，直到根节点（parentId 为 null 或不存在)
        List<String> pathParts = new ArrayList<>();
        String currentId = tagId;

        while (StrUtil.isNotBlank(currentId)) {
            TaskTag tag = taskTagRepository.getById(currentId);
            if (EmptyUtil.isNullOrEmpty(tag)) {
                log.warn("标签ID {} 不存在，路径构建中断", currentId);
                break; // 避免无限循环，允许部分路径
            }
            pathParts.add(tag.getTagName());
            currentId = String.valueOf(tag.getParentId()); // 继续向上找父级
        }

        // 反转路径（因为是从叶子到根收集的）
        Collections.reverse(pathParts);
        return StrUtil.join("/", pathParts);
    }




    /**
     * 任务添加队列
     *
     * @param systemTask  任务
     * @param runJobBody  脚本参数
     * @param deviceId    设备
     * @param dynamicForm 应用功能
     */
    private void addQueue(TaskDTO taskDTO, SystemTask systemTask, RunJobBody runJobBody, String deviceId, DynamicForm dynamicForm, SystemTaskLog systemTaskLog) {
        // 发送消息到队列
        Long userId;
        try {
            LoginUser loginUser = SecurityUtils.getLoginUser();
            userId = loginUser != null ? loginUser.getUserId() : Long.valueOf(systemTask.getCreatorId());
        } catch (AuthenticationCredentialsNotFoundException e) {
            // ID为1是管理员，兼容 callfans-job 发起的入列请求
            userId = Long.valueOf(systemTask.getCreatorId());
        }
        systemTaskProducer.sendTaskMessage(taskDTO, systemTask, runJobBody, deviceId, dynamicForm, userId, systemTaskLog, null);
    }

    /**
     * 立即执行任务
     *
     * @param taskDTO        任务参数
     * @param systemTask
     * @param systemTaskLogs
     */
    @Override
    public void executeNow(TaskDTO taskDTO, SystemTask systemTask, DynamicForm dynamicForm, List<SystemTaskLog> systemTaskLogs) {
        // ★ Fix-B：入队前先把 SystemTask.taskStatus 推到 IN_EXECUTION，并同步 SystemTaskLog。
        //   这样无论下游 consumer 走 execute → IN_EXECUTION，还是走 enqueue → IN_QUEUE，
        //   中间都不会出现"卡在 BE_EXECUTED"的真空期。
        //   同时如果后续异步链路（worker / consumer）抛异常被吞掉，
        //   DB 中 status 至少会停留在 IN_EXECUTION，而不是 BE_EXECUTED，
        //   让"已派发但失败"和"压根没派发"在排查时一眼可分。
        promoteToInExecution(systemTask, systemTaskLogs);
        // 任务入队列
        taskDTO.getDeviceIds().forEach(deviceId -> {
            // 创建执行任务参数
            RunJobBody runJobBody = createRunJobBody(deviceId, dynamicForm, taskDTO, systemTask);
            // 添加队列
            addQueue(taskDTO, systemTask, runJobBody, deviceId, dynamicForm, systemTaskLogs.stream().filter(log -> log.getDeviceId().equals(deviceId)).findFirst().orElse(null));
        });
    }

    /**
     * 把 SystemTask + SystemTaskLog 推到 IN_EXECUTION 并落库（不影响 queue 中后续 consumer 的最终态：
     *   - consumer 走 execute → fillSystemTaskForExecution 再刷一次 IN_EXECUTION（幂等）；
     *   - consumer 走 enqueue → 直接覆盖为 IN_QUEUE）。
     * <p>
     * 仅当当前 status 是 BE_EXECUTED（初始态）时才推，避免覆盖 IN_EXECUTION / IN_QUEUE / 终态。
     */
    private void promoteToInExecution(SystemTask systemTask, List<SystemTaskLog> systemTaskLogs) {
        try {
            if (systemTask != null && systemTask.getTaskStatus() == TaskStatusEnum.BE_EXECUTED) {
                systemTask.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
                this.updateById(systemTask);
            }
            if (CollUtil.isNotEmpty(systemTaskLogs)) {
                for (SystemTaskLog log : systemTaskLogs) {
                    if (log != null && log.getTaskStatus() == TaskStatusEnum.BE_EXECUTED) {
                        log.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
                        systemTaskLogService.updateById(log);
                    }
                }
            }
        } catch (Exception e) {
            // 推进状态失败不应阻塞入队；记录日志便于排查
            log.warn("executeNow 推进 status=IN_EXECUTION 失败, taskId={}",
                    systemTask != null ? systemTask.getId() : null, e);
        }
    }

    /**
     * 过滤在线设备并补齐账号/分组信息。
     * <p>
     * 注意：此方法仅做"过滤+补齐"，不再抛业务异常 — 离线设备由调用方入
     * {@code toDoTask/{deviceIp}} 队列，由 {@link cn.callfans.social.api.config.server.job.TaskScheduled#scanToDoTask}
     * 按规则开启后执行（参见 {@code saveTaskAndExecute}）。
     *
     * @param deviceIds 设备id集合
     * @param appId     应用ID
     * @return 在线设备列表（可能为空，调用方需自行处理空集）
     */
    private List<DeviceAccountDTO> filterOnlineDevice(List<String> deviceIds, String appId) {
        // 判断设备状态：离线/在线
        List<MobileDevice> mobileDeviceList = mobileDeviceService.listByIds(deviceIds);
        if (EmptyUtil.isNullOrEmpty(mobileDeviceList)) {
            log.warn("filterOnlineDevice: 设备不存在, deviceIds={}", deviceIds);
            return new ArrayList<>();
        }
        List<MobileDevice> onlineDevices = mobileDeviceList.stream()
                .filter(mobileDevice -> mobileDevice.getDeviceStatus().equals(DeviceStateEnum.ONLINE.name()))
                .toList();
        if (onlineDevices.isEmpty()) {
            // 离线设备由调用方走 toDoTask 队列处理，不再抛异常
            return new ArrayList<>();
        }
//        List<MobileSuiteOrg> mobileSuiteOrgs = suiteOrgMapper.selectList(Wrappers.lambdaQuery(MobileSuiteOrg.class).in(MobileSuiteOrg::getDeviceId, deviceIds).eq(MobileSuiteOrg::getDeviceState, DeviceStateEnum.ONLINE));
        List<DeviceAccountDTO> deviceAccountDTOS = new ArrayList<>();
        onlineDevices.forEach(dto -> {
            if (deviceAccountDTOS.stream().noneMatch(dtos -> dtos.getDeviceId().equals(dto.getId()))) {
                DeviceAccountDTO deviceAccount = PropertyUtils.copy(suiteOrgMapper.listDeviceAcc(dto.getId().toString(), appId), DeviceAccountDTO.class);
                if (Objects.nonNull(deviceAccount)) {
                    deviceAccount.setDeviceIp(dto.getDeviceIp());
                    deviceAccount.setDeviceId(dto.getId());
                    deviceAccount.setDeviceAliases(dto.getDeviceAliases());
                    deviceAccount.setDeviceIdx(dto.getDeviceIdx());
                    deviceAccountDTOS.add(deviceAccount);
                } else {
                    // ★ 兜底：suite 绑定表查不到账号时，按 deviceId 从 Account 表反查 accId
                    // 根因：suiteOrgMapper.listDeviceAcc(deviceId, appId) 可能返回 null，
                    // 导致 SystemTaskLog.accId 永远为 null，schedule 列表 taskId 匹配链路断裂
                    Long fallbackAccId = null;
                    try {
                        Account boundAccount = accountRepository.getOne(Wrappers.lambdaQuery(Account.class)
                                .eq(Account::getDeviceId, dto.getId())
                                .last("LIMIT 1"));
                        if (boundAccount != null) {
                            fallbackAccId = boundAccount.getId();
                        }
                    } catch (Exception e) {
                        log.warn("filterOnlineDevice: Account 兜底查询失败, deviceId={}", dto.getId(), e);
                    }
                    deviceAccountDTOS.add(DeviceAccountDTO.builder()
                            .deviceIp(dto.getDeviceIp()).deviceAliases(dto.getDeviceAliases())
                            .deviceIdx(dto.getDeviceIdx()).deviceId(dto.getId())
                            .accId(fallbackAccId)
                            .build());
                }
            }
        });
        return deviceAccountDTOS;
    }

    private boolean checkDiskExists(String path, String device) {
        try {
            ExecResult execResult = ExecLocal.execCommand(new CheckDishCmd(device, path));
            log.info("adb指令{}", execResult.getResult());
            return execResult.getStates();
        } catch (Exception e) {
            log.error("执行ADB命令时发生错误，设备: {}, 路径: {}", device, path, e);
            return false; // 设备检查失败后返回 false
        }
    }

    private boolean rebootDevice(String device) {
        try {
            ExecResult execResult = ExecLocal.execCommand(new RebootCmd(device));
            log.info("adb指令{}", execResult.getResult());
            return execResult.getStates();
        } catch (Exception e) {
            log.info("执行ADB命令时发生错误，设备: {}", device, e);
            return false; // 设备检查失败后返回 false
        }
    }

    /**
     * 构造执行任务参数
     *
     * @param deviceId    设备id
     * @param dynamicForm 应用功能
     * @param taskDTO     任务参数
     * @return RunJobBody
     */
    public RunJobBody createRunJobBody(String deviceId, DynamicForm dynamicForm, TaskDTO taskDTO, SystemTask systemTask) {
        RunJobBody runJobBody = new RunJobBody();
        runJobBody.setJob_name(dynamicForm.getProgramName());
        runJobBody.setProcess_id(dynamicForm.getScriptId());
        runJobBody.setInterval(0);
        MobileDevice mobileDevice = mobileDeviceService.getById(deviceId);
        if (EmptyUtil.isNullOrEmpty(mobileDevice)) {
            String message = messageSource.getMessage("device.not.exists",
                    null, "设备不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        Account account = accountRepository.getOne(new LambdaQueryWrapper<Account>().eq(Account::getDeviceId, deviceId).eq(Account::getAppId, dynamicForm.getApplicationManagementId()));
        String deviceIp;
        boolean realPhone = Boolean.TRUE.toString().equals(mobileDevice.getIsRealPhone());
        if (realPhone) {
            deviceIp = mobileDevice.getSerialNumber();
        } else {
            // 云机 ADB 走本机隧道，RPA 要用「执行 IP + 隧道端口」；其余设备仍是 device_ip:5555
            String cloudRpaAddress = cloudDeviceRpaAddressResolver.resolve(mobileDevice);
            deviceIp = cloudRpaAddress != null ? cloudRpaAddress : mobileDevice.getDeviceIp() + StrUtil.COLON + PORT;
        }
        // 云机的 adbd 只接一条传输，应用这边一连就把 RPA 的传输顶掉了（详见 docs/云机ADB连接说明.md）
        boolean cloudPhone = !realPhone && cloudDeviceRpaAddressResolver.isCloudArm(mobileDevice.getArmId());
        // 只建通道模式下应用不能自己连云机的 ADB，连接交给 RPA 发起
        boolean localAdbForbidden = cloudPhoneLocalAdbGuard.localAdbForbidden(mobileDevice);

        // Lite：不再做「磁盘挂载检查 / 失效重启设备」（原 FT 类任务专有逻辑）
        if (localAdbForbidden) {
            // 只建通道模式：应用不连云机的 ADB，连接由 RPA 自己发起
            log.info("只建通道模式，云机[{}]不建立本地 ADB 连接，连接由 RPA 发起", deviceId);
        } else {
            try {
                ExecLocal.execCommand(new ConnectCmd(deviceIp));
            } catch (Exception e) {
                log.error("执行ADB命令时发生错误，设备: {}", deviceIp, e);
            }
        }

        runJobBody.setPhones_run(Collections.singletonList(deviceIp));

        if (EmptyUtil.isNotNullOrEmpty(account)) {
            runJobBody.addVar(var -> var.id("")
                    .name("accountId")
                    .cuser("")
                    .scope("flow")
                    .value(String.valueOf(account.getId()))
                    .visible("yes")
                    .dataType("string")
                    .job_editable(true)
                    .exec());
        }
        // 解析form字段
        List<Map<String, Object>> form = dynamicForm.getForm();
        JSONArray jsonArray = JSONUtil.parseArray(form);
        AtomicReference<String> folderName = new AtomicReference<>("");
        jsonArray.forEach(item -> {
            JSONObject entries = JSONUtil.parseObj(item);
            String prop = entries.getStr("prop");
            String type = entries.getStr("type");
            Object value = null;

            if ("variableNumber".equals(type)) {
                value = processVariableNumber(entries, taskDTO, prop);

                // 关键修复：将随机/计算后的值保存回 taskDTO
                taskDTO.put(prop, value);

                // 关键：保存可变数值的配置参数到 taskDTO
                // 这样后续的 handleTemplateTaskDate 才能正确保存这些配置
                String mode = String.valueOf(taskDTO.getOrDefault(prop + "_mode", entries.getStr("mode")));
                if (StrUtil.isNotBlank(mode) && !"null".equals(mode) && !"fixed".equals(mode)) {
                    // 保存 mode
                    taskDTO.put(prop + "_mode", mode);

                    // 根据不同模式保存对应参数
                    if ("range".equals(mode)) {
                        Object min = taskDTO.get(prop + "_min");
                        Object max = taskDTO.get(prop + "_max");
                        if (min != null) taskDTO.put(prop + "_min", min);
                        if (max != null) taskDTO.put(prop + "_max", max);
                    } else if ("increment".equals(mode)) {
                        Object initial = taskDTO.get(prop + "_initial");
                        Object step = taskDTO.get(prop + "_step");
                        if (initial != null) taskDTO.put(prop + "_initial", initial);
                        if (step != null) taskDTO.put(prop + "_step", step);
                    }
                }
                systemTask.setTaskData(taskDTO);
                this.updateById(systemTask);
            } else {
                value = taskDTO.get(prop);
            }

            if ("images_nums".equals(prop)) {
                // 素材数量以本次实际要发的素材条数为准；没有素材时沿用表单里的值
                Integer materialCount = MaterialCountUtils.countMaterials(taskDTO.get("file"));
                if (Objects.nonNull(materialCount)) {
                    value = materialCount;
                }
            }
            if (EmptyUtil.isNotNullOrEmpty(value)) {
                // 处理Base64编码的参数
                String finalValue = String.valueOf(value);
                if (EncodingEnum.BASE64.name().equals(entries.getStr("encoding"))) {
                    // 如果是Base64参数 则进行Base64编码
                    String valueToDecode = String.valueOf(value);
                    if (StrUtil.isNotBlank(valueToDecode)) {
                        try {
                            // 进行Base64编码
                            finalValue = Base64.getEncoder().encodeToString(valueToDecode.getBytes());
                        } catch (Exception e) {
                            log.warn("Base64编码失败，使用原始值: {}", valueToDecode, e);
                        }
                    }
                }

                String finalValue1 = finalValue;
                runJobBody.addVar(var -> var.id("")
                        .name(prop)
                        .cuser("")
                        .scope("flow")
                        .value(finalValue1)
                        .visible("yes")
                        .dataType("string")
                        .job_editable(true)
                        .exec());
            }

            String folderProp = entries.getStr("prop");
            Object object = null;
            if (folderProp.equals("folder")) {
                object = taskDTO.get(folderProp);
                folderName.set(String.valueOf(object));
            }
            if (Objects.isNull(object)) {
                if (prop.equals("folder")) {
                    folderName.set(generateFolderName(deviceId, dynamicForm));
                    runJobBody.addVar(var -> var.id("")
                            .name("folder")
                            .cuser("")
                            .scope("flow")
                            .value(folderName.get())
                            .visible("yes")
                            .dataType("string")
                            .job_editable(true)
                            .exec());

                    // 将folder赋值给taskDto中的
                    taskDTO.put("folder", folderName);
                    systemTask.setTaskData(taskDTO);
                    this.updateById(systemTask);
                }
            }
            if (StrUtil.isBlank(entries.getStr("encoding"))) {
                // 设置编码为常规
                entries.set("encoding", EncodingEnum.routine);
            }
        });

        // 素材推送不在派单阶段执行：此刻设备可能尚未开机，用旧 IP 推送必然失败。
        // 统一由 TaskExecutorService 在设备就绪（开机 + IP 校准）后、RPA 下发前调用 pushMaterialToDevice。

//        if (systemTask.getProjectId() != null) {
//            DispatchProject project = dispatchProjectRepository.getById(systemTask.getProjectId());
//            if (project != null && StrUtil.isNotBlank(project.getTargetUrl())) {
//                runJobBody.addVar(var -> var.id("")
//                        .name("target_url")
//                        .value(project.getTargetUrl())
//                        .cuser("").scope("flow").visible("yes").dataType("string").job_editable(true).exec());
//            }
//        }

        return runJobBody;
    }

    private Object processVariableNumber(JSONObject entries, TaskDTO taskDTO, String prop) {
        try {
            String mode = String.valueOf(taskDTO.getOrDefault(prop + "_mode", entries.getStr("mode")));
            Integer precision = entries.getInt("precision", 2);

            if (StrUtil.isBlank(mode) || "null".equals(mode)) {
                mode = "fixed";
            }

            return switch (mode) {
                case "range" -> {
                    Double min = taskDTO.containsKey(prop + "_min") ? Double.parseDouble(String.valueOf(taskDTO.get(prop + "_min"))) : entries.getDouble("min", 0.0);
                    Double max = taskDTO.containsKey(prop + "_max") ? Double.parseDouble(String.valueOf(taskDTO.get(prop + "_max"))) : entries.getDouble("max", 100.0);
                    double randomValue = min + (Math.random() * (max - min));
                    yield String.format("%." + precision + "f", randomValue);
                }
                case "increment" -> {
                    Double initialValue = taskDTO.containsKey(prop + "_initial") ? Double.parseDouble(String.valueOf(taskDTO.get(prop + "_initial"))) : entries.getDouble("initialValue", entries.getDouble("min", 0.0));
                    Double step = taskDTO.containsKey(prop + "_step") ? Double.parseDouble(String.valueOf(taskDTO.get(prop + "_step"))) : entries.getDouble("step", 1.0);
                    yield String.format("%." + precision + "f", initialValue + step);
                }
                default -> {
                    Object value = taskDTO.get(prop);
                    if (value != null) {
                        Double fixedValue = Double.parseDouble(String.valueOf(value));
                        yield String.format("%." + precision + "f", fixedValue);
                    }
                    Double defaultValue = entries.getDouble("defaultValue", 0.0);
                    yield String.format("%." + precision + "f", defaultValue);
                }
            };
        } catch (Exception e) {
            log.warn("处理可变数值参数失败，prop: {}, 使用默认值", prop, e);
            Object value = taskDTO.get(prop);
            return value != null ? String.valueOf(value) : entries.getStr("defaultValue", "0");
        }
    }

    private String generateFolderName(String deviceId, DynamicForm dynamicForm) {

        Account account = accountRepository.getService().getOne(new LambdaQueryWrapper<Account>()
                .eq(Account::getDeviceId, deviceId)
                .eq(Account::getAppId, dynamicForm.getApplicationManagementId()));
        if (EmptyUtil.isNullOrEmpty(account)) {
            return "default_folder" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMddHHmmss"));
        }
        // 获取第一个账号名称
        String accountName = account.getAppAccount();

        String formattedTotal = String.format("%02d", 1);

        // 生成文件夹名称列表
        String formattedIndex = String.format("%02d", 1);

        String todayDate = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMddHHmmss"));

        // 构建完整文件夹名称
        return String.format("%s_%s_%s_%s",
                accountName,
                todayDate,
                formattedTotal,
                formattedIndex);
    }

    @Override
    public boolean pushMaterialToDevice(SystemTask systemTask, MobileDevice mobileDevice) {
        if (systemTask == null || mobileDevice == null) {
            return false;
        }
        // 只有发帖任务需要把素材推送到设备本地
        if (!MobileTaskCategory.FT.equals(systemTask.getProgramCategory())) {
            return true;
        }
        if (StrUtil.isBlank(mobileDevice.getDeviceIp())) {
            log.error("设备缺少 deviceIp，无法推送素材, deviceId={}", mobileDevice.getId());
            return false;
        }
        Map<String, Object> taskData = systemTask.getTaskData();
        if (EmptyUtil.isNullOrEmpty(taskData)
                || EmptyUtil.isNullOrEmpty(taskData.get("file"))) {
            log.warn("发帖任务缺少素材或目标目录，跳过推送, taskId={}", systemTask.getId());
            return true;
        }
        String folderName = String.valueOf(taskData.get("folder"));
        if ("null".equals(folderName) || StrUtil.isBlank(folderName)) {
            folderName = "";
        }
        // 云机走云平台开放平台：本地 adb 连的是云机的内网地址（10.128.x.x），
        // 每条命令都要等到超时，素材既慢又推不进去
        if (isCloudPhone(mobileDevice)) {
            return pushMaterialToCloudPhone(mobileDevice, taskData, folderName);
        }
        // 创建文件夹
        ExecResult execResult;
        try {
            execResult = ExecLocal.execCommand(new CreateDirToPhoneCmd(mobileDevice.getDeviceIp(), folderName));
        } catch (Exception e) {
            log.error("设备「{}」创建文件夹异常：{}", mobileDevice.getDeviceIp(), folderName, e);
            return false;
        }
        if (!execResult.getStates()) {
            log.error("设备「{}」创建文件夹失败：{}", mobileDevice.getDeviceIp(), folderName);
            return false;
        }
        log.info("文件夹创建成功: /sdcard/Movies/{}", folderName);

        JSONArray jsonArray = JSONUtil.parseArray(JSONUtil.toJsonStr(taskData.get("file")));
        boolean allSuccess = true;
        int second = 1;
        // 同步处理每个文件，确保顺序
        for (Object o : jsonArray) {
            JSONObject jsonObject = JSONUtil.parseObj(o);
            // 初始化文件时间
            LocalDateTime fileTime = LocalDateTime.now().plusSeconds(second);
            String outPath = null;
            try {
                String fileUrl = jsonObject.getStr("fileUrl");
                String fileName = "IMG_".concat(String.valueOf(DateUtil.current()));
                fileName = fileName.concat("." + StrUtil.subAfter(fileUrl, StrUtil.DOT, true));

                // 连接设备
                ExecLocal.execCommand(new ConnectCmd(mobileDevice.getDeviceIp()));

                // 用 Java 直接读取对象存储到本机临时文件（不依赖 wget / 固定 /tmp，Windows 与 macOS 都可用）
                outPath = downloadMaterialToLocal(fileUrl);
                // 修改文件三大时间 使用智能设置（跨平台兼容）
                AdvancedFileTimeModifier.FileTimeResult result = AdvancedFileTimeModifier.setFileTimesSmart(outPath, fileTime, fileTime, LocalDateTime.now());
                log.info("修改处理文件时间结果：{}", JSON.toJSONString(result));
                // 后续时间增加1s
                second++;
                // 推送文件到手机
                ExecResult pushResult = ExecLocal.execCommand(new PushUrlToPhoneCmd(mobileDevice.getDeviceIp(), outPath, StrUtil.format("{}", fileName)));
                if (pushResult != null && Boolean.TRUE.equals(pushResult.getStates())) {
                    log.info("文件推送成功: {}", fileName);
                } else {
                    log.error("文件推送失败: {}", fileName);
                    allSuccess = false;
                }
                // 扫描文件
                ExecResult scanResult = ExecLocal.execCommand(new RefreshFileIndexToPhoneCmd(mobileDevice.getDeviceIp(), "/sdcard/Movies/"));
                if (scanResult == null || !Boolean.TRUE.equals(scanResult.getStates())) {
                    log.error("文件扫描失败: {}", fileName);
                    allSuccess = false;
                }
            } catch (Exception e) {
                log.error("处理文件时发生异常: {}", jsonObject, e);
                allSuccess = false;
            } finally {
                if (outPath != null) {
                    FileUtil.del(outPath);
                }
            }
        }
        return allSuccess;
    }

    /**
     * 把任务素材从对象存储下载到本机临时文件。
     * <p>
     * 不再调用外部 {@code wget} 和固定 {@code /tmp}：Windows 没有 wget 会直接失败，
     * 且 Lite 本地存储模式下 {@code minio-sc} 地址并不可达；统一走 {@link OssUtil} 读取，
     * 本地存储与 MinIO 高性能模式都能用，临时目录使用系统默认临时目录（macOS / Windows 均可）。
     */
    private String downloadMaterialToLocal(String fileUrl) throws IOException {
        if (ossUtil == null) {
            throw new IOException("对象存储客户端未初始化");
        }
        String objectName = resolveMaterialObjectName(fileUrl);
        if (StrUtil.isBlank(objectName)) {
            throw new IOException("素材地址缺少对象名：" + fileUrl);
        }
        String ext = StrUtil.subAfter(objectName, StrUtil.DOT, true);
        String suffix = StrUtil.isBlank(ext) || ext.length() > 16 ? ".tmp" : "." + ext;
        Path local = Files.createTempFile(materialTempDir(), "callfans-img-", suffix);
        try (InputStream in = ossUtil.getObject(MATERIAL_BUCKET, objectName);
             OutputStream out = Files.newOutputStream(local)) {
            in.transferTo(out);
        } catch (Exception e) {
            try {
                Files.deleteIfExists(local);
            } catch (IOException ignored) {
                // ignore
            }
            throw new IOException("读取素材对象失败：" + objectName + "：" + e.getMessage(), e);
        }
        return local.toString();
    }

    private static final String MATERIAL_BUCKET = "social-media";
    private static final String OSS_VIEW_PATH = "social/oss/view/";

    private static String resolveMaterialObjectName(String fileUrl) {
        if (StrUtil.isBlank(fileUrl)) {
            return null;
        }
        String clean = StrUtil.subBefore(fileUrl.trim(), "?", false);
        int idx = clean.indexOf(OSS_VIEW_PATH);
        if (idx >= 0) {
            return StrUtil.removePrefix(clean.substring(idx + OSS_VIEW_PATH.length()), "/");
        }
        if (clean.startsWith("http://") || clean.startsWith("https://")) {
            int slash = clean.indexOf("/social-media/");
            if (slash >= 0) {
                return clean.substring(slash + "/social-media/".length());
            }
            return StrUtil.removePrefix(StrUtil.subAfter(clean, "/", true), "/");
        }
        return StrUtil.removePrefix(clean, "/");
    }

    /** 临时目录选无空格的路径：adb push 命令由底层直接拼接参数，路径带空格会断开。 */
    private static Path materialTempDir() throws IOException {
        Path dir = Paths.get(System.getProperty("java.io.tmpdir", "."));
        if (dir.toString().contains(" ")) {
            if (isWindowsOs()) {
                String pub = System.getenv("PUBLIC");
                dir = Paths.get(StrUtil.isBlank(pub) ? "C:\\Users\\Public" : pub, "CallFansTmp");
            } else {
                dir = Paths.get("/tmp");
            }
        }
        Files.createDirectories(dir);
        return dir;
    }

    private static boolean isWindowsOs() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }


    /**
     * 这台设备是不是云机。
     *
     * @param mobileDevice 设备实体
     * @return 是云机返回 true
     */
    private boolean isCloudPhone(MobileDevice mobileDevice) {
        if (mobileDevice == null) {
            return false;
        }
        // 真机走的是物理设备的 ADB
        if (Boolean.TRUE.toString().equals(mobileDevice.getIsRealPhone())) {
            return false;
        }
        return cloudDeviceRpaAddressResolver.isCloudArm(mobileDevice.getArmId());
    }

    /**
     * 把素材推进云机（走云平台开放平台）。
     * <p>
     * 云机够不着我们自己的对象存储，素材先由后端下载到本地，
     * 再上传成云平台的租户文件、由平台推进云机，
     * 最后用脚本接口设置文件时间（素材要按顺序排列）并刷新媒体索引。
     *
     * @param mobileDevice 设备实体
     * @param taskData 任务数据
     * @param folderName 素材目录名
     * @return 全部推送成功返回 true
     */
    private boolean pushMaterialToCloudPhone(MobileDevice mobileDevice, Map<String, Object> taskData, String folderName) {
        String deviceId = String.valueOf(mobileDevice.getId());
        JSONArray jsonArray = JSONUtil.parseArray(JSONUtil.toJsonStr(taskData.get("file")));
        List<CloudMaterialFile> materials = new ArrayList<>();
        int second = 1;
        // 同步处理每个文件，确保顺序
        for (Object o : jsonArray) {
            JSONObject jsonObject = JSONUtil.parseObj(o);
            // 初始化文件时间
            LocalDateTime fileTime = LocalDateTime.now().plusSeconds(second);
            try {
                String fileUrl = jsonObject.getStr("fileUrl");
                String fileName = "IMG_".concat(String.valueOf(DateUtil.current()));
                fileName = fileName.concat("." + StrUtil.subAfter(fileUrl, StrUtil.DOT, true));

                // 先下载到本地临时文件，云机后面从云平台的租户文件里取（Windows/macOS 通用，不依赖 wget）
                String outPath = downloadMaterialToLocal(fileUrl);
                // 后续时间增加1s
                second++;
                materials.add(CloudMaterialFile.builder()
                        .localPath(outPath)
                        .fileName(fileName)
                        .fileTime(fileTime)
                        .build());
            } catch (Exception e) {
                log.error("处理文件时发生异常: {}", jsonObject, e);
            }
        }
        try {
            return cloudPhoneMaterialPushService.pushMaterials(deviceId, folderName, materials);
        } finally {
            // 本地临时文件用完就删，别在 /tmp 里越堆越多
            for (CloudMaterialFile material : materials) {
                FileUtil.del(material.getLocalPath());
            }
        }
    }

    /**
     * 批量删除任务
     *
     * <p>任务日志不存在时也允许删除任务：仅在存在日志时校验执行中状态并清理日志。</p>
     *
     * @param taskIds 任务id集合
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteBatchTask(List<String> taskIds) {
        if (EmptyUtil.isNullOrEmpty(taskIds)) {
            return;
        }
        // 根据id查询任务记录
        List<SystemTask> systemTasks = this.listByIds(taskIds);
        if (EmptyUtil.isNullOrEmpty(systemTasks)) {
            String message = messageSource.getMessage("task.record.not.exists",
                    null, "任务记录不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 仅取真实存在的任务id，避免传入不存在的id导致 removeBatchByIds 返回 false
        List<String> existingTaskIds = systemTasks.stream().map(SystemTask::getId).toList();
        // 查询任务日志（允许为空，没有日志也能删除任务）
        List<SystemTaskLog> systemTaskLogs = systemTaskLogService.list(
                new LambdaQueryWrapper<SystemTaskLog>().in(SystemTaskLog::getSystemTaskId, existingTaskIds));
        // 仅当存在日志时，校验是否存在执行中的日志
        if (EmptyUtil.isNotNullOrEmpty(systemTaskLogs)) {
            boolean hasInExecution = systemTaskLogs.stream()
                    .anyMatch(log -> TaskStatusEnum.IN_EXECUTION.equals(log.getTaskStatus()));
            if (hasInExecution) {
                String message = messageSource.getMessage("task.in.execution.cannot.delete",
                        null, "任务正在执行中，不能删除", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        }
        // 删除任务
        boolean result = this.removeBatchByIds(existingTaskIds);
        if (!result) {
            String message = messageSource.getMessage("delete.task.failed",
                    null, "删除任务失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 仅当存在日志时删除日志
        if (EmptyUtil.isNotNullOrEmpty(systemTaskLogs)) {
            boolean b = systemTaskLogService.removeBatchByIds(systemTaskLogs);
            if (!b) {
                String message = messageSource.getMessage("delete.task.log.failed",
                        null, "删除任务日志失败", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
        }
    }

    /**
     * 根据任务id查询任务
     *
     * @param id 任务id
     * @return 结果
     */
    @Override
    public JSONObject getTaskById(String id) {
        SystemTask systemTask = this.getById(id);
        if (EmptyUtil.isNullOrEmpty(systemTask)) {
            String message = messageSource.getMessage("task.not.exists",
                    null, "任务不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        JSONObject jsonObject = JSONUtil.parseObj(systemTask);
        JSONObject entries = JSONUtil.parseObj(systemTask.getTaskData());
        jsonObject.putAll(entries);
        List<SystemTaskLog> systemTaskLogs = systemTaskLogService.list(new LambdaQueryWrapper<SystemTaskLog>().eq(SystemTaskLog::getSystemTaskId, id));
        if (EmptyUtil.isNullOrEmpty(systemTaskLogs)) {
            String message = messageSource.getMessage("task.log.not.exists",
                    null, "任务日志不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        List<String> deviceIps = systemTaskLogs.stream().map(SystemTaskLog::getDeviceIp).toList();
        jsonObject.put("deviceIps", deviceIps);

        return jsonObject;
    }


    /**
     * 执行任务
     *
     * @param taskPerformDTO 任务参数
     */
    @Override
    public void performTasks(TaskPerformDTO taskPerformDTO) {
        // 查询任务
        SystemTask systemTask = this.getById(taskPerformDTO.getId());
        if (EmptyUtil.isNullOrEmpty(systemTask)) {
            String message = messageSource.getMessage("task.not.exists",
                    null, "任务不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 查询应用
        ApplicationManagement applicationManagement = applicationManagementService.getById(systemTask.getAppId());
        if (EmptyUtil.isNullOrEmpty(applicationManagement)) {
            String message = messageSource.getMessage("app.not.exists",
                    null, "应用不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // ★ 兼容历史派单任务：programId 为空时回退用 taskTypeId（两者都是 DynamicForm 主键），
        //   否则「立即执行」会因取不到 DynamicForm 报「应用功能不存在」。
        String programId = systemTask.getProgramId();
        if (StrUtil.isBlank(programId) && systemTask.getTaskTypeId() != null) {
            programId = String.valueOf(systemTask.getTaskTypeId());
        }
        DynamicForm dynamicForm = dynamicFormService.getById(programId);
        if (EmptyUtil.isNullOrEmpty(dynamicForm)) {
            String message = messageSource.getMessage("app.function.not.exists",
                    null, "应用功能不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        TaskPerformDTO.Child child = taskPerformDTO.getChild();
        if (EmptyUtil.isNullOrEmpty(child)) {
            String message = messageSource.getMessage("select.task.perform",
                    null, "请选择任务执行", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        List<SystemTaskLog> systemTaskLogs;
        if (EmptyUtil.isNotNullOrEmpty(child.getId())) {
            SystemTaskLog systemTaskLog = systemTaskLogService.getById(child.getId());
            if (EmptyUtil.isNullOrEmpty(systemTaskLog)) {
                String message = messageSource.getMessage("task.log.not.exists",
                        null, "任务日志不存在", LocaleContextHolder.getLocale());
                throw new BusinessException(message);
            }
            // 日志必须属于当前任务，避免拿别的任务的日志重跑
            if (!Objects.equals(systemTask.getId(), systemTaskLog.getSystemTaskId())) {
                throw new BusinessException("任务日志不属于当前任务");
            }
            // 原日志会被直接复用重跑，执行中/排队中不允许重复触发
            if (isRunningStatus(systemTaskLog.getTaskStatus())) {
                throw new BusinessException("任务正在执行中，请勿重复执行");
            }
            systemTaskLogs = Collections.singletonList(systemTaskLog);
        } else {
            // 不指定日志时重跑该任务下全部日志，执行中的日志跳过（避免覆盖正在跑的结果）
            systemTaskLogs = systemTaskLogService.list(new LambdaQueryWrapper<SystemTaskLog>()
                            .eq(SystemTaskLog::getSystemTaskId, taskPerformDTO.getId()))
                    .stream()
                    .filter(systemTaskLog -> !isRunningStatus(systemTaskLog.getTaskStatus()))
                    .toList();
        }

        systemTaskLogs.forEach(systemTaskLog -> {
            TaskDTO taskDTO = BeanUtil.toBean(taskPerformDTO, TaskDTO.class);
            processTask(taskDTO, systemTaskLog, systemTask, applicationManagement, dynamicForm);
        });
    }

    /**
     * 派单链路写入 taskData、但不在 dynamicForm 表单中声明的内容策略变量。
     * 重新执行（perform）时需一并透传给 RPA，否则评论脚本拿不到话术/话题。
     */
    private static final Set<String> CONTENT_VAR_KEYS = Set.of(
            "dispatch_content", "dispatchContent", "topicContents", "scriptType",
            "interactionMode", "interactionIntimacy", "topicControl", "matchTag",
            "topicDeviceType", "topicDeviceAssign", "topicPoolType", "topicPool",
            "screenDominance");

    private void processTask(TaskDTO taskDTO, SystemTaskLog systemTaskLog, SystemTask systemTask, ApplicationManagement applicationManagement, DynamicForm dynamicForm) {
        RunJobBody runJobBody = new RunJobBody();
        runJobBody.setJob_name(dynamicForm.getProgramName());
        runJobBody.setProcess_id(dynamicForm.getScriptId());
        runJobBody.setInterval(0);
        MobileDevice mobileDevice = mobileDeviceService.getById(systemTaskLog.getDeviceId());
        if (EmptyUtil.isNullOrEmpty(mobileDevice)) {
            String message = messageSource.getMessage("device.not.exists",
                    null, "设备不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // ★ 多设备任务逐条执行日志，账号必须按"当前日志的设备"反查，不能用任务上记录的单台设备
        Account account = accountRepository.getOne(new LambdaQueryWrapper<Account>().eq(Account::getDeviceId, systemTaskLog.getDeviceId()).eq(Account::getAppId, dynamicForm.getApplicationManagementId()));
        String deviceIp;
        if (Boolean.TRUE.toString().equals(mobileDevice.getIsRealPhone())) {
            deviceIp = mobileDevice.getSerialNumber();
        } else {
            // 云机 ADB 走本机隧道，RPA 要用「执行 IP + 隧道端口」；其余设备仍是 device_ip:5555
            String cloudRpaAddress = cloudDeviceRpaAddressResolver.resolve(mobileDevice);
            deviceIp = cloudRpaAddress != null ? cloudRpaAddress : mobileDevice.getDeviceIp() + StrUtil.COLON + PORT;
        }
        runJobBody.setPhones_run(Collections.singletonList(deviceIp));
        Map<String, Object> dataMap = new LinkedHashMap<>();

        // 获取表单配置信息，用于判断字段编码类型和确定哪些字段需要传递给RPA
        List<Map<String, Object>> formConfig = dynamicForm.getForm();
        Map<String, String> fieldEncodingMap = new HashMap<>();
        Set<String> formFieldNames = new HashSet<>(); // 存储表单字段名

        if (formConfig != null) {
            formConfig.forEach(fieldConfig -> {
                JSONObject fieldObj = JSONUtil.parseObj(fieldConfig);
                String prop = fieldObj.getStr("prop");
                String encoding = fieldObj.getStr("encoding");
                if (prop != null) {
                    formFieldNames.add(prop); // 收集表单字段名
                    if (encoding != null) {
                        fieldEncodingMap.put(prop, encoding);
                    }
                }
            });
        }

        Map<String, Object> taskData = systemTask.getTaskData();
        JSONObject parsedObj = JSONUtil.parseObj(taskData);

        // ★ 修复：手动执行/重跑路径同样按「本次要发的素材条数」重算 images_nums，
        //   与正常派发路径 createRunJobBody 保持一致。
        //   此前该路径直接透传 taskData 里存的旧值，任务数据里没存过就是空值，
        //   最终会以字符串 "null" 发给 RPA，导致 RPA 拿不到图片数量。
        final Integer imagesNums = MaterialCountUtils.countMaterials(
                Objects.isNull(taskData) ? null : taskData.get("file"));

        parsedObj.forEach((key, value) -> {
            // 只处理表单字段，排除系统字段
            if (!formFieldNames.contains(key)) {
                return; // 跳过非表单字段
            }

            Object effectiveValue = value;
            if ("images_nums".equals(key)) {
                if (Objects.nonNull(imagesNums)) {
                    // 有素材：按素材条数重算
                    effectiveValue = imagesNums;
                } else if (Objects.isNull(effectiveValue)) {
                    // 没有素材且表单也没值：不下发该变量（与 createRunJobBody 的空值跳过保持一致）
                    return;
                }
            }

            // 处理Base64编码的参数
            String finalValue = String.valueOf(effectiveValue);
            // 从字段编码映射中获取该字段的编码类型
            String fieldEncoding = fieldEncodingMap.get(key);
            if (EncodingEnum.BASE64.name().equals(fieldEncoding)) {
                // 如果是Base64参数 则进行Base64编码
                String valueToDecode = String.valueOf(effectiveValue);
                if (StrUtil.isNotBlank(valueToDecode)) {
                    try {
                        // 进行Base64编码
                        finalValue = Base64.getEncoder().encodeToString(valueToDecode.getBytes());
                    } catch (Exception e) {
                        log.warn("Base64编码失败，使用原始值: {}", valueToDecode, e);
                    }
                }
            }

            String finalValue1 = finalValue;
            runJobBody.addVar(var -> var.id("")
                    .name(key)
                    .cuser("")
                    .scope("flow")
                    .value(String.valueOf(finalValue1))
                    .visible("yes")
                    .dataType("string")
                    .job_editable(true)
                    .exec());
            dataMap.put(key, effectiveValue);
        });

        // 表单里声明了 images_nums 但任务数据中根本没有这个 key 时，按素材条数补一个变量给 RPA
        if (Objects.nonNull(imagesNums)
                && formFieldNames.contains("images_nums")
                && !dataMap.containsKey("images_nums")) {
            runJobBody.addVar(var -> var.id("")
                    .name("images_nums")
                    .cuser("")
                    .scope("flow")
                    .value(String.valueOf(imagesNums))
                    .visible("yes")
                    .dataType("string")
                    .job_editable(true)
                    .exec());
            dataMap.put("images_nums", imagesNums);
        }

        // ★ 内容策略变量透传：派单生成的任务点"立即执行"时，表单字段以外的话术/话题
        //   也要一并发给 RPA（与正常派发保持一致），否则评论脚本无内容可执行。
        if (parsedObj != null) {
            for (String key : CONTENT_VAR_KEYS) {
                if (dataMap.containsKey(key)) {
                    continue;
                }
                Object value = parsedObj.get(key);
                if (value == null) {
                    continue;
                }
                String text = (value instanceof String || value instanceof Number)
                        ? String.valueOf(value) : JSONUtil.toJsonStr(value);
                if (StrUtil.isBlank(text) || "null".equalsIgnoreCase(text)) {
                    continue;
                }
                runJobBody.addVar(var -> var.id("")
                        .name(key)
                        .cuser("")
                        .scope("flow")
                        .value(text)
                        .visible("yes")
                        .dataType("string")
                        .job_editable(true)
                        .exec());
                dataMap.put(key, value);
            }
        }

        if (EmptyUtil.isNotNullOrEmpty(account)) {
            runJobBody.addVar(var -> var.id("")
                    .name("accountId")
                    .cuser("")
                    .scope("flow")
                    .value(String.valueOf(account.getId()))
                    .visible("yes")
                    .dataType("string")
                    .job_editable(true)
                    .exec());
        } else if (parsedObj != null && parsedObj.get("accountId") != null) {
            // ★ 账号表反查不到时，兜底复用派单时写入 taskData 的 accountId
            String accountIdFallback = String.valueOf(parsedObj.get("accountId"));
            runJobBody.addVar(var -> var.id("")
                    .name("accountId")
                    .cuser("")
                    .scope("flow")
                    .value(accountIdFallback)
                    .visible("yes")
                    .dataType("string")
                    .job_editable(true)
                    .exec());
        }

        if (systemTask.getProjectId() != null) {
            DispatchProject project = dispatchProjectRepository.getById(systemTask.getProjectId());
            if (project != null && StrUtil.isNotBlank(project.getTargetUrl())) {
                runJobBody.addVar(var -> var.id("")
                        .name("target_url")
                        .value(project.getTargetUrl())
                        .cuser("").scope("flow").visible("yes").dataType("string").job_editable(true).exec());
            }
        }

        // ★ 「立即执行」改为在原任务 / 原执行日志上重跑，不再新建记录：
        //   1) 重跑会覆盖当前日志的执行结果，先把上一轮结果快照到历史表（多轮留存）
        //   2) 复用父任务：刷新设备、任务数据并把状态落库为执行中（enqueue 对终态会直接短路，必须先落库）
        //   3) 复用原日志：清空上一轮结果字段后置为执行中
        archiveTaskLogHistory(systemTaskLog);

        // 用独立对象落库，避免覆盖内存里 systemTask 的原始 taskData：
        // 不指定日志时会对同一任务的多条日志循环重跑，后续轮次还要按原始 taskData 重算素材条数
        SystemTask taskUpdate = new SystemTask();
        taskUpdate.setId(systemTask.getId());
        taskUpdate.setTaskData(dataMap);
        // 设备 IP 落库不再拼 ADB 端口,需要时由调用方(RPA / adb 命令)按需拼接
        taskUpdate.setDeviceIp(mobileDevice.getDeviceIp());
        taskUpdate.setDeviceNum(mobileDevice.getDeviceIdx());
        taskUpdate.setDeviceId(systemTaskLog.getDeviceId());
        taskUpdate.setAppName(applicationManagement.getApplicationName());
        taskUpdate.setProgramId(dynamicForm.getId().toString());
        taskUpdate.setTaskType(dynamicForm.getProgramName());
        taskUpdate.setTaskTypeId(dynamicForm.getId());
        taskUpdate.setProgramCategory(dynamicForm.getProgramCategory());
        taskUpdate.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
        this.updateById(taskUpdate);

        // 内存对象同步，随消息下发给执行侧
        systemTask.setDeviceIp(mobileDevice.getDeviceIp());
        systemTask.setDeviceNum(mobileDevice.getDeviceIdx());
        systemTask.setDeviceId(systemTaskLog.getDeviceId());
        systemTask.setTaskStatus(TaskStatusEnum.IN_EXECUTION);

        LocalDateTime startTime = LocalDateTime.now();
        // updateById 默认忽略 null，清空上一轮结果字段必须用 UpdateWrapper 显式 set null
        systemTaskLogService.update(new LambdaUpdateWrapper<SystemTaskLog>()
                .eq(SystemTaskLog::getId, systemTaskLog.getId())
                .set(SystemTaskLog::getTaskStatus, TaskStatusEnum.IN_EXECUTION)
                .set(SystemTaskLog::getStartTime, startTime)
                .set(SystemTaskLog::getEndTime, null)
                .set(SystemTaskLog::getRpaJobId, null)
                .set(SystemTaskLog::getRpaTaskId, null)
                .set(SystemTaskLog::getPostLink, null)
                .set(SystemTaskLog::getTaskPics, null)
                .set(SystemTaskLog::getTaskDocuments, null)
                .set(SystemTaskLog::getAiLog, null)
                .set(SystemTaskLog::getFailReason, null)
                .set(SystemTaskLog::getAiPhotos, null)
                .set(SystemTaskLog::getDeviceNum, mobileDevice.getDeviceIdx())
                .set(SystemTaskLog::getDeviceIp, mobileDevice.getDeviceIp()));

        // 内存对象同步为重置后的状态，随消息下发给执行侧
        systemTaskLog.setTaskStatus(TaskStatusEnum.IN_EXECUTION);
        systemTaskLog.setStartTime(startTime);
        systemTaskLog.setEndTime(null);
        systemTaskLog.setRpaJobId(null);
        systemTaskLog.setRpaTaskId(null);
        systemTaskLog.setPostLink(null);
        systemTaskLog.setTaskPics(null);
        systemTaskLog.setTaskDocuments(null);
        systemTaskLog.setAiLog(null);
        systemTaskLog.setFailReason(null);
        systemTaskLog.setAiPhotos(null);
        systemTaskLog.setDeviceNum(mobileDevice.getDeviceIdx());
        systemTaskLog.setDeviceIp(mobileDevice.getDeviceIp());

        // 通知按 logId+状态去重且 TTL 24h，复用自己的 logId 时必须清掉，否则重跑不再推送
        redisTemplate.delete(NOTIFY_DEDUP_KEY_PREFIX + systemTaskLog.getId() + ":QUEUED");
        redisTemplate.delete(NOTIFY_DEDUP_KEY_PREFIX + systemTaskLog.getId() + ":STARTED");

        // 入队列
        addQueue(taskDTO, systemTask, runJobBody, systemTaskLog.getDeviceId(), dynamicForm, systemTaskLog);
    }

    /**
     * 是否为执行中/排队中状态（此状态下日志仍在跑，不允许被重跑覆盖）。
     */
    private boolean isRunningStatus(TaskStatusEnum taskStatus) {
        return TaskStatusEnum.IN_EXECUTION.equals(taskStatus) || TaskStatusEnum.IN_QUEUE.equals(taskStatus);
    }

    /**
     * 重跑前把当前执行日志的结果快照到历史表，保留多轮执行产物。
     * <p>只有确实产生过执行结果（rpaJobId / 帖子链接 / 截图 / 文档 / AI 日志）时才归档，
     * 从未执行过或没有产物的空轮次不写入。</p>
     *
     * @param systemTaskLog 即将被覆盖的执行日志
     */
    private void archiveTaskLogHistory(SystemTaskLog systemTaskLog) {
        boolean hasResult = StrUtil.isNotBlank(systemTaskLog.getRpaJobId())
                || StrUtil.isNotBlank(systemTaskLog.getPostLink())
                || StrUtil.isNotBlank(systemTaskLog.getAiLog())
                || CollUtil.isNotEmpty(systemTaskLog.getTaskPics())
                || CollUtil.isNotEmpty(systemTaskLog.getTaskDocuments())
                || CollUtil.isNotEmpty(systemTaskLog.getAiPhotos());
        if (!hasResult) {
            return;
        }
        Long historyCount = systemTaskLogHistoryMapper.selectCount(new LambdaQueryWrapper<SystemTaskLogHistory>()
                .eq(SystemTaskLogHistory::getTaskLogId, systemTaskLog.getId()));
        SystemTaskLogHistory history = new SystemTaskLogHistory();
        history.setTaskLogId(systemTaskLog.getId());
        history.setSystemTaskId(systemTaskLog.getSystemTaskId());
        history.setRoundNo(historyCount == null ? 1 : historyCount.intValue() + 1);
        history.setTaskStatus(systemTaskLog.getTaskStatus());
        history.setDeviceNum(systemTaskLog.getDeviceNum());
        history.setDeviceAliases(systemTaskLog.getDeviceAliases());
        history.setDeviceIp(systemTaskLog.getDeviceIp());
        history.setDeviceId(systemTaskLog.getDeviceId());
        history.setAccId(systemTaskLog.getAccId());
        history.setSuiteId(systemTaskLog.getSuiteId());
        history.setStartTime(systemTaskLog.getStartTime());
        history.setEndTime(systemTaskLog.getEndTime());
        history.setRpaJobId(systemTaskLog.getRpaJobId());
        history.setRpaTaskId(systemTaskLog.getRpaTaskId());
        history.setPostLink(systemTaskLog.getPostLink());
        history.setTaskPics(systemTaskLog.getTaskPics());
        history.setTaskDocuments(systemTaskLog.getTaskDocuments());
        String aiLog = systemTaskLog.getAiLog();
        // history.ai_log 是 JSON 列；旧数据里的 aiLog 可能是纯文本，需先转成合法 JSON
        history.setAiLog(StrUtil.isBlank(aiLog) ? null
                : (JSON.isValid(aiLog) ? aiLog : JSON.toJSONString(aiLog)));
        history.setAiPhotos(systemTaskLog.getAiPhotos());
        history.setCreateTime(LocalDateTime.now());
        systemTaskLogHistoryMapper.insert(history);
    }


    /**
     * 计划任务查询应用和表单配置
     *
     * @param systemTaskPlanDTO 查询参数
     * @return 结果
     */
    @Override
    public Page<JSONObject> queryTaskPlanPage(SystemTaskPlanDTO systemTaskPlanDTO) {
        // 创建新的 Page 对象并设置记录列表
        Page<JSONObject> resultPage = new Page<>(systemTaskPlanDTO.getCurrent(), systemTaskPlanDTO.getSize(), 0);

        QueryWrapper<SystemTask> queryWrapper = new QueryWrapper<>();
        queryWrapper.lambda()
                // 任务名称
                .like(EmptyUtil.isNotNullOrEmpty(systemTaskPlanDTO.getTitle()), SystemTask::getTitle, systemTaskPlanDTO.getTitle())
//                .in(!applicationManagements.isEmpty(), SystemTask::getAppId, applicationManagements.stream().map(ApplicationManagement::getId).toList())
                // 按创建时间降序
                .orderByDesc(SystemTask::getCreateTime);

        List<SystemTask> taskTitles = this.list(queryWrapper);
        List<String> programIds = new ArrayList<>();
        taskTitles.stream().map(SystemTask::getProgramId).toList().forEach(programId -> {
            if (dynamicFormService.exists(Wrappers.lambdaQuery(DynamicForm.class)
                    .eq(DynamicForm::getId, programId))) {
                programIds.add(programId);
            }
        });
        if (programIds.isEmpty()) return resultPage;

        queryWrapper.lambda().in(SystemTask::getProgramId, programIds);
        Page<SystemTask> page = this.page(new Page<>(systemTaskPlanDTO.getCurrent(), systemTaskPlanDTO.getSize()), queryWrapper);

        List<JSONObject> objectList = page.getRecords().stream().map(item -> {
            JSONObject jsonObject = new JSONObject();
            jsonObject.putAll(JSONUtil.parseObj(item));
            jsonObject.put("taskData", item.getTaskData());

            // 将 taskData 转换为 JSONObject 后再合并
            if (item.getTaskData() != null) {
                JSONObject taskDataJson = JSONUtil.parseObj(item.getTaskData());
                jsonObject.putAll(taskDataJson);
            }

            return jsonObject;
        }).collect(Collectors.toList());

        resultPage.setRecords(objectList);

        return resultPage;
    }

    /**
     * 更新任务
     *
     * @param dto 更新参数
     */
    @Override
    public void updateBySystemTask(SystemTaskUpdateDTO dto) {
        SystemTask systemTask = this.getById(dto.getId());
        if (EmptyUtil.isNullOrEmpty(systemTask)) {
            String message = messageSource.getMessage("task.not.exists",
                    null, "任务不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 查询应用功能表单
        DynamicForm dynamicForm = dynamicFormService.getById(systemTask.getProgramId());
        if (EmptyUtil.isNullOrEmpty(dynamicForm)) {
            String message = messageSource.getMessage("app.function.not.exists",
                    null, "应用不存在", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
        // 解析json字段
        List<Map<String, Object>> form = dynamicForm.getForm();

        // 创建一个 Map 来存储 prop 和 value
        Map<String, Object> dataMap = new LinkedHashMap<>();
        JSONArray jsonArray = JSONUtil.parseArray(form);
        jsonArray.forEach(item -> {
            JSONObject entries = JSONUtil.parseObj(item);
            String prop = entries.getStr("prop");
            Object value = dto.get(prop);
            // 将 prop 和 value 封装成 Map
            dataMap.put(prop, value);
        });
        systemTask.setTaskData(dataMap);
        boolean result = this.updateById(systemTask);
        if (!result) {
            String message = messageSource.getMessage("update.task.failed",
                    null, "更新任务失败", LocaleContextHolder.getLocale());
            throw new BusinessException(message);
        }
    }

    @Override
    public List<DownloadSystemTaskLogVO> downloadTaskLog(DownloadTaskDTO taskLogDTO) {
        return systemTaskMapper.selectTaskLog(taskLogDTO);
    }
}

