package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.commons.config.DB;
import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.entity.SysUsers;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.utils.I18nUtils;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Objects;

import cn.callfans.mobile.api.entities.DeviceOrg;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IDeviceOrgService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.dispatch.*;
import cn.callfans.social.api.config.api.dto.forest.body.StopJobBody;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.event.ProjectLifecycleEvent;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.*;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.callfans.social.api.config.api.service.ISystemTaskLogService;
import cn.callfans.social.api.config.api.service.dispatch.DispatchCoreService;
import cn.callfans.commons.local.ISysUserService;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import cn.callfans.social.api.config.api.vo.dispatch.*;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.forest.vo.rpa.GetTasksVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import cn.callfans.social.api.config.server.impl.dispatch.EventExecutionService;
import cn.callfans.social.api.config.server.impl.dispatch.event.DispatchCacheRepository;
import cn.callfans.social.api.config.server.impl.dispatch.event.EventEditImpact;
import cn.callfans.social.api.config.server.impl.dispatch.event.EventEditPlanner;
import cn.callfans.social.api.config.server.impl.dispatch.event.EventEditValidator;
import cn.callfans.social.api.config.server.impl.dispatch.event.EventSideEffects;
import cn.callfans.social.api.config.server.impl.dispatch.event.EventVoAssembler;
import cn.callfans.social.api.config.server.service.dispatch.WaterLevelConfigPersistenceService;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.WaterLevelTaskManager;
import cn.callfans.social.api.config.server.impl.dispatch.strategy.LiveRoomViewerMonitorJob;
import cn.callfans.commons.utils.CronUtils;
import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.framework.job.req.JobInfo;
import com.xxl.job.core.biz.model.ReturnT;
import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.convert.Convert;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.MessageSource;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;
import java.util.stream.Collectors;


@Service
@DS(DB.CS)
@Slf4j
public class DispatchCoreServiceImpl implements DispatchCoreService {

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private MobileNetworkAssRepository mobileNetworkAssRepository;

    @Resource
    private MobileNetworkRepository mobileNetworkRepository;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private DispatchDashboardMetricConfigRepository dispatchDashboardMetricConfigRepository;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private DeviceStatusService deviceStatusService;

    @Resource
    private DeviceDisableCacheService deviceDisableCacheService;

    @Resource
    private DispatchEventRepository dispatchEventRepository;

    @Resource
    private DispatchEventDeviceRepository dispatchEventDeviceRepository;

    @Resource
    private DispatchTopicRepository dispatchTopicRepository;

    @Resource
    private DispatchTopicDeviceRepository dispatchTopicDeviceRepository;

    @Resource
    private EventStrategyRepository eventStrategyRepository;

    @Value("${callfans.job.groupId}")
    private Integer jobGroup;

    @Resource
    private CallfansJobService callfansJobService;

    @Resource
    private RpaClient rpaClient;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    /**
     * 线索转化持久化表仓库（social_clue_record） —— 项目终止时与 Redis key 同步清理
     */
    @Resource
    private cn.callfans.social.api.config.api.repository.SocialClueRecordRepository socialClueRecordRepository;

    /**
     * 调度任务统一写入门面：写主表的同时写调度日志。本类所有 DispatchJobTask 的写操作都必须走它，
     * 不要直接用 dispatchJobTaskRepository 写。
     */
    @Resource
    private DispatchJobTaskWriter jobTaskWriter;

    @Resource
    private MessageSource messageSource;

    @Resource
    private ApplicationEventPublisher eventPublisher;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private ObjectMapper objectMapper;

    @Resource
    private AccountTagOrgRepository accountTagOrgRepository;

    @Resource
    private DispatchWaterLevelLogRepository dispatchWaterLevelLogRepository;

    /**
     * 水位配置主表仓库 —— 用于 page / detail / computeMetricValue 读当前配置（替代旧 log 表）。
     * <p>
     * 详见 {@link cn.callfans.social.api.config.server.service.dispatch.WaterLevelConfigPersistenceService}。
     */
    @Resource
    private DispatchWaterLevelConfigRepository dispatchWaterLevelConfigRepository;

    /**
     * 水位配置明细子表仓库 —— 用于 page / detail / computeMetricValue 读最新水位快照
     * （currentLevel 等"实时水位"列）。
     */
    @Resource
    private DispatchWaterLevelConfigDetRepository dispatchWaterLevelConfigDetRepository;

    /**
     * 水位配置写门面 —— {@link #updateWaterLevel} 唯一落盘点。
     * <p>
     * 业务表写一律走本门面（参照 DispatchJobTaskWriter / SystemTaskDispatchWriter 模式），
     * 不要在 {@code DispatchCoreServiceImpl} 里直接 {@code save / updateById} config / det。
     */
    @Resource
    private WaterLevelConfigPersistenceService waterLevelConfigPersistenceService;

    @Resource
    private ApplicationRepository applicationRepository;

    @Resource
    private IDynamicFormService dynamicFormService;

    @Resource
    private EventExecutionService eventExecutionService;

    @Resource
    private SystemTaskRepository systemTaskRepository;

    /**
     * 新增注入：项目/事件级暂停/终止时同步维护 {@code social_system_task_log} 状态。
     * <p>
     * 历史实现只更新 DispatchJobTask 与 SystemTask，{@code system_task_log} 仍停留在 IN_EXECUTION/BE_EXECUTED，
     * 任务管理页查询时会显示"任务还在跑"，与实际情况不符。本次补上：
     * <ul>
     *     <li>{@code stopEvent}：事件级暂停，同步该事件下 SystemTask + SystemTaskLog → CANCEL</li>
     *     <li>{@code terminateProjectAsync} / {@code pauseProjectAsync}：项目级终止/暂停，同步全项目 SystemTaskLog → CANCEL</li>
     * </ul>
     */
    @Resource
    private ISystemTaskLogService systemTaskLogService;

    /**
     * 风控熔断 / 事件暂停专用 LC 离场脚本门面 —— 封装 snapshotRpaBoundedDeviceIds / waitRunningRpaTasksToTerminal /
     * triggerExitScriptByDeviceIds。从本类抽出避免 {@code DispatchCoreServiceImpl} 继续膨胀。
     */
    @Resource
    private RiskControlExitSupport riskControlExitSupport;

    /** R19：RC 入场保留设备（项目终止时并入离场快照并清空保留）。 */
    @Resource
    private RcReservedDeviceRegistry rcReservedDeviceRegistry;

    @Resource
    private IDeviceOrgService deviceOrgService;

    @Resource
    private MobileSuiteOrgRepository mobileSuiteOrgRepository;

    @Resource
    private MobileSuiteRepository mobileSuiteRepository;

    @Resource
    private ISysUserService sysUserService;

    @Resource
    private WaterLevelTaskManager waterLevelTaskManager;

    @Resource
    private LiveRoomViewerMonitorJob liveRoomViewerMonitorJob;

    @Resource
    private cn.callfans.social.api.config.server.job.ClueConvertJobLifecycleManager clueConvertJobLifecycleManager;

    @Resource
    private EventTaskShutdownHelper eventTaskShutdownHelper;

    /**
     * 评论派单记录状态写入门面 —— 项目暂停 / 终止、事件暂停 / 取消时同步刷
     * {@code social_dispatch_comment_record} 表的 SEND/SENT 记录。
     */
    @Resource
    private DispatchCommentRecordStateService dispatchCommentRecordStateService;

    @Resource
    private cn.callfans.social.api.config.api.repository.DispatchCommentRecordRepository dispatchCommentRecordRepository;

    @Resource
    private DevicePoolQueryService devicePoolQueryService;

    @Resource
    private AccountSuiteOrgRepository accountSuiteOrgRepository;

    @Resource(name = "eventExecutionExecutor")
    private ThreadPoolTaskExecutor eventExecutionExecutor;

    @Resource
    private EventSideEffects eventSideEffects;
    @Resource
    private DispatchCacheRepository dispatchCacheRepository;

    private static final long SCREEN_DOMINANCE_IDEMPOTENCY_WINDOW_MS = 30_000L;

    private final ConcurrentHashMap<String, Long> screenDominanceFires = new ConcurrentHashMap<>();

    /**
     * 霸屏 idempotency 窗口：同一 {@code eventId + topicId} 在该时长内只派一次。
     * 防止前端双击 / 状态机重复触发导致同事件多次派单（数据上变成 4 台设备 × 2 次 = 8 条任务）。
     */

    /**
     * 新增项目
     *
     * @param dto 新增项目参数
     */
    @Override
    public String add(ProjectAddDTO dto) {
        validateProjectBasics(dto.getProjectName(), true, dto.getAppId(), true,
                dto.getStartTime(), dto.getEndTime(), true, null);
        if (StrUtil.isNotBlank(dto.getProjectName())) {
            long count = dispatchProjectRepository.getService().count(
                    new LambdaQueryWrapper<DispatchProject>()
                            .eq(DispatchProject::getProjectName, dto.getProjectName()));
            if (count > 0) {
                throw new BusinessException(I18nUtils.getMessage("dispatch.project.name.duplicate"));
            }
        }
        DispatchProject bean = BeanUtil.toBean(dto, DispatchProject.class);
        bean.setProjectStatus(ProjectStatusEnum.CONFIGURING);
        // 设备范围（设备数量）：MySQL 里这列是 NOT NULL 无默认值，前端没传时按 0 台，避免高性能模式下新建项目失败
        if (bean.getDeviceScope() == null) {
            bean.setDeviceScope(0);
        }
        // autoStart 缺省 false（历史项目/未传均不会被 ProjectAutoStartJob 误启动）
        if (bean.getAutoStart() == null) {
            bean.setAutoStart(Boolean.FALSE);
        }
        // ★ 倒计时分钟数 null 时兜底为 15（与历史硬编码行为一致，避免依赖 MyBatis-Plus FieldStrategy 行为）
        if (bean.getLiveRoomOverCountdownMinutes() == null) {
            bean.setLiveRoomOverCountdownMinutes(15);
        }
        ApplicationManagement app = applicationRepository.getById(bean.getAppId());
        if (ObjectUtil.isNotEmpty(app)) {
            bean.setAppName(app.getApplicationName());
        }
        dispatchProjectRepository.getService().save(bean);
        if (CollUtil.isNotEmpty(dto.getDeviceIds())) {
            addDevicePool(dto.getDeviceIds(), bean);
        }
        // 新增项目：创建直播间人数监控 Job（每10秒一次）——仅直播间运营业务需要。
        // 项目当前为 CONFIGURING，定时任务会空转（executeCheck 内有 EXECUTING 状态守卫），
        // 待项目 START 后自动生效。
        if (bean.getBusiness() != null && bean.getBusiness().isLiveRoomLike()) {
            try {
                liveRoomViewerMonitorJob.startMonitoring(bean.getId());
            } catch (Exception e) {
                log.warn("新增项目: 启动直播间人数监控异常, projectId={}", bean.getId(), e);
            }
        }
        return String.valueOf(bean.getId());
    }

    /** 项目名称最大长度（与前端 maxlength 一致）。 */
    static final int PROJECT_NAME_MAX_LENGTH = 30;

    /**
     * 项目基本字段后端校验（新增 / 编辑共用）：
     * 名称非空且 ≤30 字符、appId 非空、endTime 必须晚于当前时间（编辑时仅当 endTime 相对库中值发生变化才校验，
     * 避免已过期项目仅编辑设备池时被拒）、startTime 必须早于 endTime（取 DTO 值，缺省取库中值）。
     * 校验失败抛 {@link BusinessException}（i18n 文案）。
     */
    static void validateProjectBasics(String name, boolean checkName, String appId, boolean checkApp,
                                      LocalDateTime start, LocalDateTime end, boolean isAdd,
                                      DispatchProject existing) {
        if (checkName) {
            if (StrUtil.isBlank(name)) {
                throw new BusinessException(I18nUtils.getMessage("dispatch.project.name.required"));
            }
            if (name.trim().length() > PROJECT_NAME_MAX_LENGTH) {
                throw new BusinessException(I18nUtils.getMessage("dispatch.project.name.too.long"));
            }
        }
        if (checkApp && StrUtil.isBlank(appId)) {
            throw new BusinessException(I18nUtils.getMessage("dispatch.project.app.required"));
        }
        LocalDateTime now = LocalDateTime.now();
        if (end != null) {
            boolean endChanged = isAdd || existing == null || !end.equals(existing.getEndTime());
            if (endChanged && !end.isAfter(now)) {
                throw new BusinessException(I18nUtils.getMessage("dispatch.project.time.end.past"));
            }
        }
        LocalDateTime effStart = start != null ? start : (existing != null ? existing.getStartTime() : null);
        LocalDateTime effEnd = end != null ? end : (existing != null ? existing.getEndTime() : null);
        boolean timesTouched = isAdd || start != null || end != null;
        if (timesTouched && effStart != null && effEnd != null && !effStart.isBefore(effEnd)
                && (isAdd || existing == null || !effStart.equals(existing.getStartTime())
                || !effEnd.equals(existing.getEndTime()))) {
            throw new BusinessException(I18nUtils.getMessage("dispatch.project.time.start.after.end"));
        }
    }

    /**
     * 添加设备池
     *
     * @param deviceIds 设备ID集合
     * @param bean      项目
     */
    private void addDevicePool(List<String> deviceIds, DispatchProject bean) {
        if (CollUtil.isEmpty(deviceIds)) {
            return;
        }
        // B9 去重：入参自身去重 + 过滤本项目设备池里已存在的 (projectId, deviceId)，只插入新增的
        List<String> distinctIds = deviceIds.stream().filter(Objects::nonNull).distinct().collect(Collectors.toList());
        Set<String> existed = dispatchDevicePoolRepository.getService().list(
                        new LambdaQueryWrapper<DispatchDevicePool>()
                                .eq(DispatchDevicePool::getProjectId, bean.getId())
                                .in(DispatchDevicePool::getDeviceId, distinctIds)).stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        int skipped = deviceIds.size() - distinctIds.size() + existed.size();
        deviceIds = distinctIds.stream().filter(id -> !existed.contains(id)).collect(Collectors.toList());
        if (deviceIds.isEmpty()) {
            log.info("添加设备池: 全部已存在, 跳过, projectId={}, skipped={}", bean.getId(), skipped);
            return;
        }
        List<MobileDevice> mobileDevices = mobileDeviceService.listByDeviceIds(deviceIds);
        if (CollUtil.isEmpty(mobileDevices)) {
            return;
        }

        Map<String, MobileDevice> deviceMap = mobileDevices.stream()
                .collect(Collectors.toMap(d -> String.valueOf(d.getId()), Function.identity()));

        List<Account> accounts = accountRepository.list(
                new LambdaQueryWrapper<Account>().in(Account::getDeviceId, deviceIds));
        Map<String, Account> accountMap = accounts.stream()
                .filter(a -> ObjectUtil.isNotEmpty(a.getDeviceId()))
                .collect(Collectors.toMap(Account::getDeviceId, Function.identity(), (v1, v2) -> v1));

        // 全局人工禁用的设备：即使新加入项目也直接 DISABLED（全局禁用跨项目生效）
        Set<String> globalDisabledIds = deviceDisableCacheService.getGlobalDisabledDeviceIds();

        List<DispatchDevicePool> dispatchDevicePools = new ArrayList<>();
        for (String deviceId : deviceIds) {
            MobileDevice device = deviceMap.get(deviceId);
            if (device == null) {
                continue;
            }

            DispatchDevicePool pool = new DispatchDevicePool();
            pool.setProjectId(bean.getId());
            pool.setDeviceId(deviceId);
            pool.setDeviceIp(device.getDeviceIp());
            if (globalDisabledIds.contains(deviceId)) {
                pool.setAccountStatus(ProjectAccountStatusEnum.DISABLED);
            }

            Account account = accountMap.get(deviceId);
            if (account != null) {
                pool.setAccountId(String.valueOf(account.getId()));
                pool.setAccountName(account.getAppAccount());
            }

            dispatchDevicePools.add(pool);
        }

        dispatchDevicePoolRepository.getService().saveBatch(dispatchDevicePools);
        log.info("添加设备池完成: projectId={}, added={}, skipped={}", bean.getId(), dispatchDevicePools.size(), skipped);
    }

    /**
     * 编辑项目
     *
     * @param dto 编辑项目参数
     */
    @Override
    public void edit(ProjectEditDTO dto) {
        // 校验：名称/应用（传了才校验，null=沿用库中值）、起止时间（endTime 变更为过去则拒绝；执行中也不允许改到过去）
        DispatchProject existing = StrUtil.isNotBlank(dto.getProjectId())
                ? dispatchProjectRepository.getService().getById(dto.getProjectId()) : null;
        validateProjectBasics(dto.getProjectName(), dto.getProjectName() != null,
                dto.getAppId(), dto.getAppId() != null, dto.getStartTime(), dto.getEndTime(), false, existing);
        if (StrUtil.isNotBlank(dto.getProjectName()) && StrUtil.isNotBlank(dto.getProjectId())) {
            long count = dispatchProjectRepository.getService().count(
                    new LambdaQueryWrapper<DispatchProject>()
                            .eq(DispatchProject::getProjectName, dto.getProjectName())
                            .ne(DispatchProject::getId, Long.valueOf(dto.getProjectId())));
            if (count > 0) {
                throw new BusinessException(I18nUtils.getMessage("dispatch.project.name.duplicate"));
            }
        }
        DispatchProject bean = BeanUtil.toBean(dto, DispatchProject.class);
        if (StrUtil.isNotBlank(dto.getProjectId())) {
            bean.setId(Long.valueOf(dto.getProjectId()));
        }
        // ★ 倒计时分钟数：null 时不覆盖原值（依赖 MyBatis-Plus FieldStrategy.NOT_NULL 默认 UPDATE 策略，
        //   与 audienceListCapture / commentUserCapture 处理一致）。
        dispatchProjectRepository.getService().updateById(bean);

        Long projectId = Long.valueOf(dto.getProjectId());
        List<String> newDeviceIds = dto.getDeviceIds();

        // 获取旧的设备池记录
        List<DispatchDevicePool> existingPools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>().eq(DispatchDevicePool::getProjectId, projectId));
        Set<String> oldDeviceIds = existingPools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (CollUtil.isEmpty(newDeviceIds) && CollUtil.isEmpty(dto.getRemoveDeviceIds())) {
            return;
        }

        // 新增设备
        if (CollUtil.isNotEmpty(newDeviceIds)) {
            Set<String> newDeviceIdSet = new HashSet<>(newDeviceIds);
            // 过滤已存在的设备
            Set<String> addIds = new HashSet<>(newDeviceIdSet);
            addIds.removeAll(oldDeviceIds);
            if (CollUtil.isNotEmpty(addIds)) {
                List<MobileDevice> mobileDevices = mobileDeviceService.listByDeviceIds(new ArrayList<>(addIds));
                Map<String, MobileDevice> deviceMap = mobileDevices.stream()
                        .collect(Collectors.toMap(d -> String.valueOf(d.getId()), Function.identity()));

                List<Account> accounts = accountRepository.list(
                        new LambdaQueryWrapper<Account>().in(Account::getDeviceId, addIds));
                Map<String, Account> accountMap = accounts.stream()
                        .filter(a -> ObjectUtil.isNotEmpty(a.getDeviceId()))
                        .collect(Collectors.toMap(Account::getDeviceId, Function.identity(), (v1, v2) -> v1));

                // 全局人工禁用的设备：即使新加入项目也直接 DISABLED（全局禁用跨项目生效）
                Set<String> editGlobalDisabledIds = deviceDisableCacheService.getGlobalDisabledDeviceIds();

                List<DispatchDevicePool> newPools = new ArrayList<>();
                for (String deviceId : addIds) {
                    MobileDevice device = deviceMap.get(deviceId);
                    if (device == null) continue;

                    DispatchDevicePool pool = new DispatchDevicePool();
                    pool.setProjectId(projectId);
                    pool.setDeviceId(deviceId);
                    pool.setDeviceIp(device.getDeviceIp());
                    if (editGlobalDisabledIds.contains(deviceId)) {
                        pool.setAccountStatus(ProjectAccountStatusEnum.DISABLED);
                    }

                    Account account = accountMap.get(deviceId);
                    if (account != null) {
                        pool.setAccountId(String.valueOf(account.getId()));
                        pool.setAccountName(account.getAppAccount());
                    }
                    newPools.add(pool);
                }

                if (CollUtil.isNotEmpty(newPools)) {
                    dispatchDevicePoolRepository.getService().saveBatch(newPools);
                }
            }
        }

        // 移除设备
        if (CollUtil.isNotEmpty(dto.getRemoveDeviceIds())) {
            log.info("移除项目设备池设备 projectId={}, removeDeviceIds={}", projectId, dto.getRemoveDeviceIds());

            // 检查是否存在执行中的任务
            List<String> removeDeviceIds = dto.getRemoveDeviceIds();
            List<Long> removeDeviceLongIds = removeDeviceIds.stream()
                    .filter(Objects::nonNull)
                    .map(Long::valueOf)
                    .toList();

            long executingCount = dispatchJobTaskRepository.getService().count(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, projectId)
                            .in(DispatchJobTask::getDeviceId, removeDeviceLongIds)
                            .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION));
            if (executingCount > 0) {
                throw new BusinessException(I18nUtils.getMessage("dispatch.device.task.executing.cannot.remove"));
            }

            // R26：先摘除这些设备在本项目各事件的绑定（含话题设备关联、事件 totalDevices 同步、未结束任务单设备收尾）。
            //   失败只记日志，不阻断移除设备池（旧实现根本不处理事件绑定）。
            try {
                detachDevicesFromEvents(String.valueOf(projectId),
                        removeDeviceLongIds.stream().map(String::valueOf).toList(), false, "移除项目设备");
            } catch (Exception e) {
                log.error("移除项目设备: 摘除事件绑定异常(继续移除设备池), projectId={}, devices={}", projectId, removeDeviceIds, e);
            }

            // 移除关联的任务记录（连同日志，由门面统一软删）
            jobTaskWriter.removeByWrapper(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, projectId)
                            .in(DispatchJobTask::getDeviceId, removeDeviceLongIds));

            // 移除设备池
            dispatchDevicePoolRepository.getService().remove(new LambdaQueryWrapper<DispatchDevicePool>()
                    .eq(DispatchDevicePool::getProjectId, projectId)
                    .in(DispatchDevicePool::getDeviceId, removeDeviceIds));
        }
    }

    /**
     * 项目分页
     *
     * @param dto 项目分页参数
     * @return 项目分页结果
     */
    @Override
    public Page<ProjectPageVO> page(ProjectPageDTO dto) {
        QueryWrapper<DispatchProject> dispatchProjectQueryWrapper = new QueryWrapper<>();
        Page<DispatchProject> objectPage = new Page<>(dto.getCurrent(), dto.getSize());
        Page<DispatchProject> page = dispatchProjectRepository.getService().page(objectPage, dispatchProjectQueryWrapper);

        List<Long> projectIds = page.getRecords().stream().map(DispatchProject::getId).toList();
        Map<Long, List<String>> projectDeviceMap = new HashMap<>();
        Map<Long, DispatchWaterLevelConfig> projectConfigMap = new HashMap<>();
        // 当前生效水位阈值：按子表 time_point <= NOW() 过滤后，按项目 groupBy 取最大 timePoint 的 waterLevel
        Map<Long, Integer> currentWaterLevelMap = new HashMap<>();
        if (CollUtil.isNotEmpty(projectIds)) {
            List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>().in(DispatchDevicePool::getProjectId, projectIds));
            projectDeviceMap = pools.stream()
                    .filter(p -> p.getDeviceId() != null)
                    .collect(Collectors.groupingBy(DispatchDevicePool::getProjectId,
                            Collectors.mapping(DispatchDevicePool::getDeviceId, Collectors.toList())));

            // 主表按 project_id UNIQUE,一项目一行固定配置(slope / programId / entryMode)
            List<DispatchWaterLevelConfig> configs = dispatchWaterLevelConfigRepository.getService().list(
                    new LambdaQueryWrapper<DispatchWaterLevelConfig>()
                            .in(DispatchWaterLevelConfig::getProjectId, projectIds));
            projectConfigMap = configs.stream()
                    .filter(c -> c.getProjectId() != null)
                    .collect(Collectors.toMap(DispatchWaterLevelConfig::getProjectId, c -> c, (a, b) -> a));

            // 当前生效水位阈值:子表 det 按 time_point <= NOW() 过滤,内存 groupBy 取每个项目最大 timePoint 的 waterLevel
            LocalDateTime now = LocalDateTime.now();
            List<DispatchWaterLevelConfigDet> allDets = dispatchWaterLevelConfigDetRepository.getService().list(
                    new LambdaQueryWrapper<DispatchWaterLevelConfigDet>()
                            .in(DispatchWaterLevelConfigDet::getProjectId, projectIds)
                            .le(DispatchWaterLevelConfigDet::getTimePoint, now));
            currentWaterLevelMap = allDets.stream()
                    .filter(d -> d.getProjectId() != null && d.getWaterLevel() != null)
                    .collect(Collectors.groupingBy(DispatchWaterLevelConfigDet::getProjectId,
                            Collectors.collectingAndThen(
                                    Collectors.maxBy(java.util.Comparator.comparing(
                                            DispatchWaterLevelConfigDet::getTimePoint,
                                            java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()))),
                                    opt -> opt.map(DispatchWaterLevelConfigDet::getWaterLevel).orElse(null))));
        }

        Map<Long, List<String>> finalProjectDeviceMap = projectDeviceMap;
        Map<Long, DispatchWaterLevelConfig> finalProjectConfigMap = projectConfigMap;
        Map<Long, Integer> finalCurrentWaterLevelMap = currentWaterLevelMap;
        return (Page<ProjectPageVO>) page.convert(project -> {
            DispatchWaterLevelConfig config = finalProjectConfigMap.get(project.getId());
            return ProjectPageVO.builder()
                    .projectId(String.valueOf(project.getId()))
                    .projectName(project.getProjectName())
                    .business(project.getBusiness())
                    // 库里可能存在枚举已下线的历史/脏值（如 WORD_OF_MOUTH_MAINTENANCE），
                    // MyBatis 映射为 null，这里必须判空，否则一条脏数据会把整页打成 500
                    .businessName(project.getBusiness() != null ? I18nUtils.getMessage(project.getBusiness().getContent()) : null)
                    .appId(project.getAppId())
                    .appName(project.getAppName())
                    .targetUrl(project.getTargetUrl())
                    .startTime(project.getStartTime())
                    .endTime(project.getEndTime())
                    .priority(project.getPriority())
                    .priorityName(project.getPriority() != null ? I18nUtils.getMessage(project.getPriority().getContent()) : null)
                    .projectStatus(project.getProjectStatus())
                    .projectStatusName(project.getProjectStatus() != null ? I18nUtils.getMessage(project.getProjectStatus().getContent()) : null)
                    .deviceScope(project.getDeviceScope())
                    .deviceIds(finalProjectDeviceMap.get(project.getId()))
                    .waterLevel(finalCurrentWaterLevelMap.get(project.getId()))
                    .programId(config != null ? config.getProgramId() : null)
                    .slope(config != null ? config.getSlope() : null)
                    .projectStartTime(project.getExecutionStartTime())
                    .crateTime(project.getCreateTime())
                    .anchorId(project.getAnchorId())
                    .liveRoomOverCountdownMinutes(project.getLiveRoomOverCountdownMinutes())
                    .autoStart(Boolean.TRUE.equals(project.getAutoStart()))
                    .build();
        });
    }

    /**
     * 删除项目
     *
     * @param projectId 项目ID
     */
    @Override
    public void delete(String projectId) {
        DispatchProject dispatchProject = dispatchProjectRepository.getService().getById(projectId);
        if (ObjectUtil.isNotEmpty(dispatchProject)) {
            if (ProjectStatusEnum.EXECUTING.equals(dispatchProject.getProjectStatus())) {
                String message = messageSource.getMessage("dispatch.project.delete.error",
                        null, "项目执行中，无法删除", Locale.getDefault());
                throw new BusinessException(message);
            }

            // 删除关联的XXL-Job任务
            List<DispatchEvent> events = dispatchEventRepository.getService().list(
                    new LambdaQueryWrapper<DispatchEvent>().eq(DispatchEvent::getProjectId, projectId));
            List<Long> eventIds = events.stream().map(DispatchEvent::getId).collect(Collectors.toList());
            if (CollUtil.isNotEmpty(events)) {
                for (DispatchEvent event : events) {
                    if (event.getJobId() != null) {
                        try {
                            callfansJobService.remove(event.getJobId());
                        } catch (Exception e) {
                            log.warn("删除XXL-Job失败, eventId={}, jobId={}", event.getId(), event.getJobId(), e);
                        }
                    }
                }
            }
            // 删除线索转化 XXL-Job（项目被删除时，连带清理；与 monitorJobId 同思路但 monitor 不在删除路径处理）
            if (dispatchProject.getClueConvertJobId() != null) {
                try {
                    clueConvertJobLifecycleManager.removeClueJob(Long.parseLong(projectId));
                } catch (Exception e) {
                    log.warn("删除线索转化 XXL-Job 失败, projectId={}", projectId, e);
                }
            }

            // 删除关联表数据
            if (CollUtil.isNotEmpty(eventIds)) {
                log.info("第三个删除标记: 删除事件策略关系 projectId={}, eventIds={}", projectId, eventIds);
                eventStrategyRepository.getService().remove(
                        new LambdaQueryWrapper<EventStrategy>().in(EventStrategy::getEventId, eventIds));
            }
            log.info("第四个删除标记: 删除事件设备绑定关系 projectId={}", projectId);
            dispatchEventDeviceRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchEventDevice>().eq(DispatchEventDevice::getProjectId, projectId));
            // R27：删除任务记录之前先收集该项目任务的 rpaJobId，用于后面清理由调度中心派发的 SystemTask / SystemTaskLog
            List<String> projectRpaJobIds = collectProjectRpaJobIds(projectId);
            log.info("第五个删除标记: 删除任务记录 projectId={}", projectId);
            jobTaskWriter.removeByWrapper(
                    new LambdaQueryWrapper<DispatchJobTask>().eq(DispatchJobTask::getProjectId, projectId));
            log.info("第六个删除标记: 删除水位日志 projectId={}", projectId);
            // 旧 social_dispatch_water_level_log 表保留级联清理（兼容历史数据）
            dispatchWaterLevelLogRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchWaterLevelLog>().eq(DispatchWaterLevelLog::getProjectId, projectId));
            log.info("第六个删除标记: 删除水位配置明细子表 projectId={}", projectId);
            // 注意顺序:先删 det(子表)再删 config(主表),避免外键悬挂
            dispatchWaterLevelConfigDetRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchWaterLevelConfigDet>().eq(DispatchWaterLevelConfigDet::getProjectId, projectId));
            log.info("第六个删除标记: 删除水位配置主表 projectId={}", projectId);
            dispatchWaterLevelConfigRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchWaterLevelConfig>().eq(DispatchWaterLevelConfig::getProjectId, projectId));
            log.info("第七个删除标记: 删除项目设备池 projectId={}", projectId);
            dispatchDevicePoolRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchDevicePool>().eq(DispatchDevicePool::getProjectId, projectId));
            if (CollUtil.isNotEmpty(eventIds)) {
                log.info("第八个删除标记: 删除事件 projectId={}", projectId);
                dispatchEventRepository.getService().remove(
                        new LambdaQueryWrapper<DispatchEvent>().eq(DispatchEvent::getProjectId, projectId));
            }

            // R27：补清理残留（评论派单记录 / 话题表 / SystemTask+Log / RC 保留 / 话题已用集合）；单项失败只记日志
            cleanupProjectResidue(projectId, eventIds, projectRpaJobIds);

            log.info("第九个删除标记: 删除项目 projectId={}", projectId);
            dispatchProjectRepository.getService().removeById(projectId);
        }
        dispatchCacheRepository.clearUndo(projectId);
        dispatchCacheRepository.clearRedo(projectId);
        // 清理人工调度禁用 Redis Set（项目删除后不再需要保留禁用标记）
        redisTemplate.delete(cn.callfans.social.api.config.api.utils.RedisKeyUtils.DEVICE_DISABLE_MANUAL + projectId);
        eventPublisher.publishEvent(new ProjectLifecycleEvent(projectId, ProjectLifecycleEvent.Type.DELETED));
    }

    /** R27：该项目下调度任务的非空 rpaJobId（去重）；异常返回空列表。 */
    private List<String> collectProjectRpaJobIds(String projectId) {
        try {
            List<DispatchJobTask> rows = dispatchJobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, Long.valueOf(projectId))
                            .select(DispatchJobTask::getId, DispatchJobTask::getRpaJobId));
            if (CollUtil.isEmpty(rows)) {
                return List.of();
            }
            return rows.stream().map(DispatchJobTask::getRpaJobId).filter(StrUtil::isNotBlank).distinct().toList();
        } catch (Exception e) {
            log.warn("删除项目: 收集 rpaJobId 异常, projectId={}", projectId, e);
            return List.of();
        }
    }

    /**
     * R27：删除项目后补清理残留数据，每一项独立 try-catch，失败只记日志不中断：
     * 评论派单记录、话题表 + 话题设备关联、由调度中心派发（rpaJobId 可关联到该项目调度任务）的
     * SystemTask / SystemTaskLog、RC 入场保留 Set、话题已用行号集合与霸屏标记。
     */
    private void cleanupProjectResidue(String projectId, List<Long> eventIds, List<String> rpaJobIds) {
        Long pid;
        try {
            pid = Long.valueOf(projectId);
        } catch (NumberFormatException e) {
            return;
        }
        try {
            dispatchCommentRecordRepository.getService().remove(
                    new LambdaQueryWrapper<cn.callfans.social.api.config.api.entities.DispatchCommentRecord>()
                            .eq(cn.callfans.social.api.config.api.entities.DispatchCommentRecord::getProjectId, pid));
        } catch (Exception e) {
            log.warn("删除项目: 清理评论派单记录失败, projectId={}", projectId, e);
        }
        if (CollUtil.isNotEmpty(eventIds)) {
            try {
                dispatchTopicDeviceRepository.getService().remove(
                        new LambdaQueryWrapper<DispatchTopicDevice>().in(DispatchTopicDevice::getEventId, eventIds));
                dispatchTopicRepository.getService().remove(
                        new LambdaQueryWrapper<DispatchTopic>().in(DispatchTopic::getEventId, eventIds));
            } catch (Exception e) {
                log.warn("删除项目: 清理话题表失败, projectId={}", projectId, e);
            }
        }
        if (CollUtil.isNotEmpty(rpaJobIds)) {
            try {
                for (int i = 0; i < rpaJobIds.size(); i += BATCH_SIZE) {
                    List<String> chunk = rpaJobIds.subList(i, Math.min(i + BATCH_SIZE, rpaJobIds.size()));
                    List<SystemTask> sysTasks = systemTaskRepository.getService().list(
                            new LambdaQueryWrapper<SystemTask>().in(SystemTask::getRpaJobId, chunk));
                    if (CollUtil.isEmpty(sysTasks)) {
                        continue;
                    }
                    List<String> sysTaskIds = sysTasks.stream().map(SystemTask::getId).filter(Objects::nonNull).toList();
                    if (sysTaskIds.isEmpty()) {
                        continue;
                    }
                    systemTaskLogService.remove(
                            new LambdaQueryWrapper<SystemTaskLog>().in(SystemTaskLog::getSystemTaskId, sysTaskIds));
                    systemTaskRepository.getService().remove(
                            new LambdaQueryWrapper<SystemTask>().in(SystemTask::getId, sysTaskIds));
                }
            } catch (Exception e) {
                log.warn("删除项目: 清理 SystemTask/SystemTaskLog 失败, projectId={}", projectId, e);
            }
        }
        try {
            if (rcReservedDeviceRegistry != null) {
                rcReservedDeviceRegistry.releaseAll(pid);
            }
        } catch (Exception e) {
            log.warn("删除项目: 清理 RC 保留失败, projectId={}", projectId, e);
        }
        if (CollUtil.isNotEmpty(eventIds)) {
            for (Long eid : eventIds) {
                try {
                    scanDeleteByPrefix("dispatch:topic:used:" + eid + ":");
                    redisTemplate.delete("dispatch:event:screen-dominance:" + eid);
                    redisTemplate.delete(SCREEN_DOMINANCE_TOPIC_KEY_PREFIX + eid);
                } catch (Exception e) {
                    log.warn("删除项目: 清理话题已用集合失败, eventId={}", eid, e);
                }
            }
        }
    }

    /**
     * 项目详情
     *
     * @param projectId 项目ID
     * @return 项目详情
     */
    @Override
    public ProjectPageVO detail(String projectId) {
        DispatchProject dispatchProject = dispatchProjectRepository.getService().getById(projectId);
        if (ObjectUtil.isNotEmpty(dispatchProject)) {
            List<String> deviceIds = dispatchDevicePoolRepository.getService().list(
                            new LambdaQueryWrapper<DispatchDevicePool>()
                                    .eq(DispatchDevicePool::getProjectId, Long.parseLong(projectId)))
                    .stream()
                    .map(DispatchDevicePool::getDeviceId)
                    .filter(Objects::nonNull)
                    .toList();

            DispatchWaterLevelConfig latestConfig = dispatchWaterLevelConfigRepository.getService().getOne(
                    new LambdaQueryWrapper<DispatchWaterLevelConfig>()
                            .eq(DispatchWaterLevelConfig::getProjectId, Long.parseLong(projectId))
                            .last("LIMIT 1"));

            // 当前生效水位阈值:按子表 time_point <= NOW() 找最大那条
            Integer currentWaterLevel = waterLevelConfigPersistenceService.getCurrentWaterLevel(
                    Long.parseLong(projectId), LocalDateTime.now());

            // 全部阶梯水位值:按子表 timePoint 升序输出(供前端完整可视化阶梯配置)
            List<DispatchWaterLevelConfigDet> allDets = dispatchWaterLevelConfigDetRepository.getService().list(
                    new LambdaQueryWrapper<DispatchWaterLevelConfigDet>()
                            .eq(DispatchWaterLevelConfigDet::getProjectId, Long.parseLong(projectId))
                            .orderByAsc(DispatchWaterLevelConfigDet::getTimePoint));
            List<WaterLevelStepVO> waterLevelSteps = allDets == null ? Collections.emptyList()
                    : allDets.stream()
                    .filter(d -> d.getTimePoint() != null && d.getWaterLevel() != null)
                    .map(d -> WaterLevelStepVO.builder()
                            .id(d.getId())
                            .timePoint(d.getTimePoint())
                            .waterLevel(d.getWaterLevel())
                            .build())
                    .collect(Collectors.toList());

            return ProjectPageVO.builder()
                    .projectId(String.valueOf(dispatchProject.getId()))
                    .projectName(dispatchProject.getProjectName())
                    .business(dispatchProject.getBusiness())
                    // 同 page()：枚举值可能已下线，判空兜底
                    .businessName(dispatchProject.getBusiness() != null ? I18nUtils.getMessage(dispatchProject.getBusiness().getContent()) : null)
                    .appId(dispatchProject.getAppId())
                    .appName(dispatchProject.getAppName())
                    .targetUrl(dispatchProject.getTargetUrl())
                    .startTime(dispatchProject.getStartTime())
                    .endTime(dispatchProject.getEndTime())
                    .priority(dispatchProject.getPriority())
                    .priorityName(dispatchProject.getPriority() != null ? I18nUtils.getMessage(dispatchProject.getPriority().getContent()) : null)
                    .projectStatus(dispatchProject.getProjectStatus())
                    .projectStatusName(dispatchProject.getProjectStatus() != null ? I18nUtils.getMessage(dispatchProject.getProjectStatus().getContent()) : null)
                    .deviceScope(dispatchProject.getDeviceScope())
                    .deviceIds(deviceIds)
                    .waterLevel(currentWaterLevel)
                    .waterLevelSteps(waterLevelSteps)
                    .peak(latestConfig != null ? latestConfig.getPeak() : null)
                    .projectStartTime(dispatchProject.getExecutionStartTime())
                    .appId(dispatchProject.getAppId())
                    .appName(dispatchProject.getAppName())
                    .crateTime(dispatchProject.getCreateTime())
                    .programId(latestConfig != null ? latestConfig.getProgramId() : null)
                    .slope(latestConfig != null ? latestConfig.getSlope() : null)
                    .entryMode(latestConfig != null ? latestConfig.getEntryMode() : null)
                    .anchorId(dispatchProject.getAnchorId())
                    .anchorName(dispatchProject.getAnchorName())
                    .audienceListCapture(dispatchProject.getAudienceListCapture())
                    .commentUserCapture(dispatchProject.getCommentUserCapture())
                    .liveRoomOverCountdownMinutes(dispatchProject.getLiveRoomOverCountdownMinutes())
                    .autoStart(Boolean.TRUE.equals(dispatchProject.getAutoStart()))
                    .build();
        }
        return new ProjectPageVO();
    }


    /**
     * 查询项目设备池
     *
     * @param dto 应用id
     * @return 设备池
     */
    @Override
    public Page<ProjectDevicePoolVO> queryDevicePool(ProjectDevicePoolQueryDTO dto) {
        return devicePoolQueryService.queryDevicePool(dto);
    }

    /**
     * 移除任务
     *
     * @param dto 移除任务参数
     */
    @Override
    public void removeTask(ProjectRemoveTaskDTO dto) {
        detachDevicesFromEvents(dto.getProjectId(), dto.getDeviceIds(), true, "移出任务");
    }

    /**
     * 摘除设备在事件里的绑定（removeTask 与「编辑项目移除设备」共用，R26）：
     * 该设备未结束任务单设备收尾 → 删 event_device 绑定 → 删话题设备关联 → 事件 totalDevices（含行为策略）同步。
     *
     * @param pushUndo true=先压撤销快照（removeTask 语义）；编辑项目移除设备时为 false（设备已出池，不应可撤销恢复绑定）
     * @param reason   取消任务/日志用的原因文案
     */
    private void detachDevicesFromEvents(String projectId, List<String> deviceIds, boolean pushUndo, String reason) {

        if (StrUtil.isBlank(projectId) && CollUtil.isEmpty(deviceIds)) {
            return;
        }

        Long pid = StrUtil.isNotBlank(projectId) ? Long.parseLong(projectId) : null;

        LambdaQueryWrapper<DispatchEventDevice> deviceQuery = new LambdaQueryWrapper<>();
        if (pid != null) {
            deviceQuery.eq(DispatchEventDevice::getProjectId, pid);
        }
        if (CollUtil.isNotEmpty(deviceIds)) {
            List<Long> deviceIdLongs = deviceIds.stream()
                    .map(id -> {
                        try {
                            return Long.parseLong(id);
                        } catch (NumberFormatException e) {
                            return null;
                        }
                    })
                    .filter(Objects::nonNull).toList();
            if (CollUtil.isNotEmpty(deviceIdLongs)) {
                deviceQuery.in(DispatchEventDevice::getDeviceId, deviceIdLongs);
            }
        }

        List<DispatchEventDevice> eventDevices = dispatchEventDeviceRepository.getService().list(deviceQuery);
        if (CollUtil.isEmpty(eventDevices)) {
            return;
        }

        // B6：只摘除「设备在事件里的绑定」，事件本身（含其它设备、Job、策略）保留；
        // 事件因此没有设备也保留（设备数 0），不再整体删除事件。
        Map<Long, Set<Long>> devicesByEvent = new LinkedHashMap<>();
        Map<Long, Integer> removedCountByEvent = new HashMap<>();
        for (DispatchEventDevice b : eventDevices) {
            if (b.getEventId() == null || b.getDeviceId() == null) {
                continue;
            }
            devicesByEvent.computeIfAbsent(b.getEventId(), k -> new LinkedHashSet<>()).add(b.getDeviceId());
            removedCountByEvent.merge(b.getEventId(), 1, Integer::sum);
        }
        List<Long> eventIdLongs = new ArrayList<>(devicesByEvent.keySet());
        if (eventIdLongs.isEmpty()) {
            return;
        }
        List<DispatchEvent> events = dispatchEventRepository.getService().listByIds(eventIdLongs);
        if (CollUtil.isEmpty(events)) {
            return;
        }

        // 撤销快照（改动前）：撤销时就地恢复绑定
        if (pushUndo) {
            eventSideEffects.pushUndoSnapshot(events);
        }

        for (DispatchEvent event : events) {
            Set<Long> removedDevices = devicesByEvent.get(event.getId());
            if (CollUtil.isEmpty(removedDevices)) {
                continue;
            }
            // 该设备在此事件里仍有未结束任务（执行中/排队）：取消这些任务并释放设备（只动该设备，不停整个事件）
            try {
                cancelDeviceTasksInEvent(event, removedDevices, reason);
            } catch (Exception e) {
                log.error("{}: 取消设备任务/释放设备异常(继续摘除绑定), eventId={}, devices={}",
                        reason, event.getId(), removedDevices, e);
            }
        }

        log.info("{}: 删除设备绑定 eventIds={}", reason, eventIdLongs);
        dispatchEventDeviceRepository.getService().remove(deviceQuery);

        // 话题-设备关联里该设备的行
        try {
            Set<String> removedDeviceStrs = devicesByEvent.values().stream()
                    .flatMap(Set::stream).map(String::valueOf).collect(Collectors.toSet());
            if (!removedDeviceStrs.isEmpty()) {
                dispatchTopicDeviceRepository.getService().remove(
                        new LambdaQueryWrapper<DispatchTopicDevice>()
                                .in(DispatchTopicDevice::getEventId, eventIdLongs)
                                .in(DispatchTopicDevice::getDeviceId, removedDeviceStrs));
            }
        } catch (Exception e) {
            log.warn("{}: 清理话题设备关联异常, eventIds={}", reason, eventIdLongs, e);
        }

        // 事件设备数同步：总数减去摘除的绑定数（下限 0），行为策略 totalDevices 同步
        for (DispatchEvent event : events) {
            int removed = removedCountByEvent.getOrDefault(event.getId(), 0);
            int before = event.getTotalDevices() != null ? event.getTotalDevices() : 0;
            int after = Math.max(0, before - removed);
            if (after != before) {
                event.setTotalDevices(after);
                dispatchEventRepository.getService().updateById(event);
                updateBehaviorStrategyTotalDevices(event.getId(), after);
            }
        }
        // 设备池本身保持原状：移出任务不改变设备在项目设备池中的存在（仅删除项目 / 编辑项目移除设备时才出池）
        eventPublisher.publishEvent(new DispatchEventChangedEvent(
                String.valueOf(events.get(0).getProjectId())));
    }

    /**
     * 单设备版收尾（复用 {@link #shutdownEventExecution} 的各步，但限定在给定设备上，不停事件 Job、不改事件状态）：
     * 该设备在此事件下的 DispatchJobTask 非终态 → CANCEL → SystemTask/SystemTaskLog → CANCEL → 取消 RPA →
     * 设备按失败数 IDLE/EXCEPTION 释放 → 清该设备 Redis 任务缓存。
     */
    private void cancelDeviceTasksInEvent(DispatchEvent event, Set<Long> deviceIdLongs, String reason) {
        Set<String> deviceStrs = deviceIdLongs.stream().map(String::valueOf).collect(Collectors.toSet());
        List<String> rpaJobIds = batchCancelDispatchJobTasksByEvent(event.getId(), deviceIdLongs);
        List<SystemTask> cancelledSystemTasks = cancelSystemTaskByEvent(event.getId(), deviceStrs);
        cancelSystemTaskLogByEvent(event.getId(), cancelledSystemTasks.stream()
                .map(SystemTask::getId).filter(Objects::nonNull).toList());
        if (CollUtil.isNotEmpty(rpaJobIds)) {
            try {
                Semaphore rpaPermits = new Semaphore(
                        Math.min(eventTaskShutdownHelper.getPermitUpperBound(), rpaJobIds.size()));
                eventTaskShutdownHelper.cancelRpaJobsByIdsThrottled(
                        rpaJobIds, rpaPermits, String.valueOf(event.getProjectId()), reason);
            } catch (Exception ex) {
                log.warn("{}: 批量取消RPA异常(不阻塞), eventId={}", reason, event.getId(), ex);
            }
        }
        adjustDevicesOnEventStop(event.getId(), event.getProjectId(), deviceStrs);
        clearEventTaskCaches(event.getId(), event.getProjectId(), deviceStrs);
    }


    /**
     * 分配挂载
     *
     * @param dto 分配挂载参数
     */
    @Override
    public void allocate(ProjectAllocateDTO dto) {
        DispatchProject dispatchProject = dispatchProjectRepository.getById(dto.getProjectId());
        if (ObjectUtil.isNotEmpty(dispatchProject)) {
            // 设备和项目关联
            addDevicePool(dto.getDeviceIds(), dispatchProject);
        }
    }

    /**
     * 暂停任务
     *
     * @param dto 暂停任务参数
     */
    @Override
    public void pauseTask(ProjectStopTaskDTO dto) {
        if (StrUtil.isBlank(dto.getRapTaskId())) {
            log.warn("暂停任务: rapTaskId为空");
            return;
        }
        try {
            StopJobBody stopJobBody = new StopJobBody();
            stopJobBody.setJob_id(dto.getRapTaskId());
            rpaClient.cancelJob(stopJobBody);
        } catch (Exception e) {
            log.error("暂停任务失败, rapTaskId={}", dto.getRapTaskId(), e);
        }
    }

    /**
     * 新增事件
     *
     * @param dto 新增事件参数
     */
    @Override
    public DispatchEventVO addEvent(DispatchEventAddDTO dto) {
        // 互动密度来自 DTO 顶层字段，同步进每个 topic map（供 social_dispatch_topic.interaction_intimacy 写入）
        EventEditValidator.syncInteractionIntimacy(dto.getInteractionIntimacy(), dto.getTopics());

        DispatchProject project = checkProjectNotTerminated(dto);
        DispatchEvent event = buildEventFromAddDto(dto);
        if (StrUtil.isNotBlank(dto.getProjectId()) && project == null) {
            project = dispatchProjectRepository.getService().getById(dto.getProjectId());
        }
        event.setTaskData(buildAddEventTaskData(dto, project));
        dispatchEventRepository.getService().save(event);
        Long eventId = event.getId();

        if (dto.getStartTime() != null) {
            boolean projectExecuting = ObjectUtil.isNotEmpty(project)
                    && ProjectStatusEnum.EXECUTING.equals(project.getProjectStatus());
            eventSideEffects.registerJob(event, dto.getEventName(), dto.getStartTime(), projectExecuting);
        }

        // 项目级默认策略（B/策略接口）：请求未显式给出的键用项目默认补齐；项目没保存过则与旧行为完全一致
        Map<String, Object> projectDefault = project == null ? null
                : ProjectStrategyPolicy.parse(project.getDefaultStrategy(), objectMapper);
        saveStrategy(eventId, EventStrategyEnum.BEHAVIOR_STRATEGY, ProjectStrategyPolicy.overlay(
                projectDefault == null ? null : projectDefault.get(ProjectStrategyPolicy.BEHAVIOR),
                EventEditPlanner.buildBehaviorStrategy(dto), ProjectStrategyPolicy.BEHAVIOR));
        saveStrategy(eventId, EventStrategyEnum.CONTENT_STRATEGY, ProjectStrategyPolicy.overlay(
                projectDefault == null ? null : projectDefault.get(ProjectStrategyPolicy.CONTENT),
                EventEditPlanner.buildContentStrategy(dto), ProjectStrategyPolicy.CONTENT));
        saveStrategy(eventId, EventStrategyEnum.RISK_STRATEGY, buildRiskStrategyWithProjectDefault(dto, projectDefault));
        if (CollUtil.isNotEmpty(dto.getDevices())) {
            saveEventDeviceBindings(eventId, event.getProjectId(), dto.getDevices());
        }

        log.info("addEvent 调用 saveTopicPools: eventId={}, topics==null={}, topics.size={}",
                eventId, dto.getTopics() == null, dto.getTopics() == null ? 0 : dto.getTopics().size());
        // addEvent 保守处理：话题池落库失败只记日志（事件 / job / 策略已创建，保持「先建事件再落话题」的容错）
        saveTopicPools(eventId, event.getProjectId(), event.getTotalDevices(), dto.getTopics(), event, false);

        applyTotalDevicesAndContentQuantity(event, dto);
        eventSideEffects.publishEventChanged(dto.getProjectId(), eventId);
        return buildAddEventVo(event, dto);
    }

    /** 校验项目：已过期且非执行中不允许新增事件（执行中允许）。无 projectId 返回 null。 */
    private DispatchProject checkProjectNotTerminated(DispatchEventAddDTO dto) {
        if (StrUtil.isBlank(dto.getProjectId())) {
            return null;
        }
        DispatchProject project = dispatchProjectRepository.getService().getById(dto.getProjectId());
        if (project != null && project.getEndTime() != null && project.getEndTime().isBefore(LocalDateTime.now())
                && !ProjectStatusEnum.EXECUTING.equals(project.getProjectStatus())) {
            String message = messageSource.getMessage("dispatch.project.terminated.add.event.error",
                    null, "项目已终止，无法新增事件", Locale.getDefault());
            throw new BusinessException(message);
        }
        return project;
    }

    /** DTO → 事件实体（尚未入库，未设 taskData）。 */
    private DispatchEvent buildEventFromAddDto(DispatchEventAddDTO dto) {
        DispatchEvent event = new DispatchEvent();
        if (StrUtil.isNotBlank(dto.getProjectId())) {
            event.setProjectId(Long.valueOf(dto.getProjectId()));
        }
        event.setEventName(dto.getEventName());
        event.setEventStatus(ProjectEventStatusEnum.NOT_STARTED);
        event.setProgramId(dto.getProgramId());
        event.setStartTime(dto.getStartTime());
        event.setEndTime(dto.getEndTime());
        event.setTrack(dto.getTrack());
        event.setTriggerType(EventTypeEnum.EVENT);
        event.setTotalDevices(dto.getTotalDevices() != null ? dto.getTotalDevices() : dto.getExecuteCount());
        return event;
    }

    /** 新增事件的 taskData：在 dto.taskData 上补 executeCount / 项目目标 / 主播信息，去 tagId，规范化可变参数。 */
    private Map<String, Object> buildAddEventTaskData(DispatchEventAddDTO dto, DispatchProject project) {
        Map<String, Object> taskData = dto.getTaskData() != null ? dto.getTaskData() : new HashMap<>();
        if (dto.getExecuteCount() != null) {
            taskData.put("executeCount", dto.getExecuteCount());
        }
        if (StrUtil.isNotBlank(dto.getProjectId()) && project != null) {
            if (StrUtil.isNotBlank(project.getTargetUrl())) {
                taskData.put(DispatchConstants.TASK_DATA_TARGET_URL, project.getTargetUrl());
            }
            if (StrUtil.isNotBlank(project.getAnchorId())) {
                taskData.put("anchor_id", project.getAnchorId());
            }
            if (StrUtil.isNotBlank(project.getAnchorName())) {
                taskData.put("anchor_name", project.getAnchorName());
            }
        }
        taskData.remove(DispatchConstants.TASK_DATA_TAG_ID);
        // 与 SystemTaskServiceImpl.saveSystemTask 对齐：按 _mode 规范化派生字段（只清理，不补默认值）
        processEventVariableParams(taskData);
        return taskData;
    }

    /**
     * saveTopicPools 之后：应用 totalDevices（以 dto 为准，变化则落库）并计算话题内容数量
     * （quantity_i = floor(min(base_i, M_i × N_i))，变化则落库）。放在 saveTopicPools 之后避免被其内部同步覆盖。
     */
    private void applyTotalDevicesAndContentQuantity(DispatchEvent event, DispatchEventAddDTO dto) {
        Integer totalBeforeApply = event.getTotalDevices();
        applyContentStrategyTotalDevices(event, dto);
        if (event.getTotalDevices() != null && !event.getTotalDevices().equals(totalBeforeApply)) {
            boolean updated = dispatchEventRepository.getService().updateById(event);
            log.info("addEvent: 内容策略覆盖 totalDevices 已持久化, eventId={}, {} → {}, 影响行数={}",
                    event.getId(), totalBeforeApply, event.getTotalDevices(), updated);
        }
        String contentQtyBefore = event.getTopicContentQuantity();
        applyContentQuantity(event, dto);
        if (event.getTopicContentQuantity() != null
                && !event.getTopicContentQuantity().equals(contentQtyBefore)) {
            boolean updated = dispatchEventRepository.getService().updateById(event);
            log.info("addEvent: 话题内容数量已写入, eventId={}, json={}, 影响行数={}",
                    event.getId(), event.getTopicContentQuantity(), updated);
        }
    }

    /** addEvent 返回 VO：回显 DTO 字段并给设备补齐 accountName。 */
    private DispatchEventVO buildAddEventVo(DispatchEvent event, DispatchEventAddDTO dto) {
        DispatchEventVO vo = new DispatchEventVO();
        vo.setEventId(String.valueOf(event.getId()));
        vo.setEventName(dto.getEventName());
        vo.setStartTime(dto.getStartTime());
        vo.setEndTime(dto.getEndTime());
        vo.setProgramId(dto.getProgramId());
        vo.setEventStatus(ProjectEventStatusEnum.NOT_STARTED);
        vo.setEventStatusName(I18nUtils.getMessage(ProjectEventStatusEnum.NOT_STARTED.getContent()));
        vo.setTaskData(event.getTaskData());
        if (CollUtil.isNotEmpty(dto.getDevices())) {
            List<String> deviceIdStrs = dto.getDevices().stream()
                    .map(DeviceInfoVO::getDeviceId)
                    .filter(Objects::nonNull)
                    .toList();
            Map<String, String> accountNameMap = new HashMap<>();
            if (CollUtil.isNotEmpty(deviceIdStrs)) {
                List<Account> accounts = accountRepository.list(
                        new LambdaQueryWrapper<Account>()
                                .in(Account::getDeviceId, deviceIdStrs)
                                .isNotNull(Account::getAppAccount));
                for (Account acc : accounts) {
                    accountNameMap.putIfAbsent(acc.getDeviceId(), acc.getAppAccount());
                }
            }
            List<DeviceInfoVO> enrichedDevices = dto.getDevices().stream()
                    .map(d -> {
                        DeviceInfoVO enriched = new DeviceInfoVO();
                        enriched.setDeviceId(d.getDeviceId());
                        enriched.setDeviceIp(d.getDeviceIp());
                        enriched.setAccountName(accountNameMap.get(d.getDeviceId()));
                        return enriched;
                    })
                    .toList();
            vo.setDevices(enrichedDevices);
            vo.setTotalDevices(enrichedDevices.size());
        }
        return vo;
    }

    /**
     * 处理事件 taskData 中的可变参数（_mode + _min/_max 或 _initial/_step）。
     * <p>
     * 参考 {@code SystemTaskServiceImpl.saveSystemTask} 的可变参数处理：
     * 遍历 taskData 中所有以 {@code _mode} 结尾的 key，按 mode 值规范化派生字段：
     * <ul>
     *   <li>{@code mode = "range"}：保留 {@code _min} / {@code _max}，移除 {@code _initial} / {@code _step}</li>
     *   <li>{@code mode = "increment"}：保留 {@code _initial} / {@code _step}，移除 {@code _min} / {@code _max}</li>
     *   <li>{@code mode = "fixed"} / 空 / "null"：移除 {@code _mode} 和所有派生字段（固定值不需要可变参数配置）</li>
     *   <li>其他未知 mode：保留原样（不清理，避免误删）</li>
     * </ul>
     * <p>
     * 与 {@code saveSystemTask} 的差别：{@code saveSystemTask} 从 form 配置构造 dataMap 时按 mode
     * <b>put</b> 派生字段（taskDTO 有就用，否则 entries 兜底）；这里 taskData 已由前端组装，
     * 只做规范化清理（<b>不补默认值</b> —— 事件无 dynamicForm 配置可做 fallback）。
     *
     * @param taskData 事件任务数据 map（直接修改；空 / null 时静默跳过）
     */
    private void processEventVariableParams(Map<String, Object> taskData) {
        if (taskData == null || taskData.isEmpty()) {
            return;
        }
        // 先快照 _mode 键，避免在遍历过程中修改 map 结构
        List<String> modeKeys = new ArrayList<>();
        for (String k : taskData.keySet()) {
            if (k != null && k.endsWith("_mode")) {
                // ★ 修复：仅当 mode 值是已知的可变参数模式时，才视为模式键。
                //   event_mode / dispatch_mode 这类业务字段（值为 "ONE_TIME_TASK" 等）
                //   不应被当成可变参数模式处理，原样保留。
                Object modeVal = taskData.get(k);
                String mode = modeVal == null ? "" : String.valueOf(modeVal).trim();
                if ("range".equals(mode) || "increment".equals(mode) || "fixed".equals(mode)
                        || mode.isEmpty() || "null".equalsIgnoreCase(mode)) {
                    modeKeys.add(k);
                }
            }
        }
        for (String modeKey : modeKeys) {
            String prop = modeKey.substring(0, modeKey.length() - "_mode".length());
            Object modeVal = taskData.get(modeKey);
            String mode = modeVal == null ? "" : String.valueOf(modeVal);
            if (StrUtil.isBlank(mode) || "null".equals(mode) || "fixed".equals(mode)) {
                // mode 无效或固定值：清理所有衍生字段
                taskData.remove(modeKey);
                taskData.remove(prop + "_min");
                taskData.remove(prop + "_max");
                taskData.remove(prop + "_initial");
                taskData.remove(prop + "_step");
            } else if ("range".equals(mode)) {
                // range 模式：清理 increment 字段
                taskData.remove(prop + "_initial");
                taskData.remove(prop + "_step");
            } else if ("increment".equals(mode)) {
                // increment 模式：清理 range 字段
                taskData.remove(prop + "_min");
                taskData.remove(prop + "_max");
            }
            // 未知 mode：保留原样，不清理
        }
    }

    /**
     * 解析 taskData 中的可变参数（_mode + _min/_max 或 _initial/_step），把计算后的实际值
     * <b>覆盖</b>到 prop 字段上，并清理所有衍生字段。
     * <p>
     * 与 {@link #processEventVariableParams}（addEvent 阶段使用，规范化清理）的关键差别：
     * <ul>
     *   <li>本方法把 {@code _mode} + {@code _min}/{@code _max} 或 {@code _initial}/{@code _step}
     *       解析成具体的数值，写回 {@code prop} 字段（覆盖原值）</li>
     *   <li>处理后移除所有 {@code _mode} / {@code _min} / {@code _max} / {@code _initial} / {@code _step} 衍生字段</li>
     *   <li>不修改原 map 以外的引用（原地修改，所以调用方应传入副本以避免污染 event.taskData）</li>
     * </ul>
     * <p>
     * 模式定义（与 {@code SystemTaskServiceImpl.processVariableNumber} 对齐）：
     * <ul>
     *   <li>{@code mode = "range"}：随机整数 ∈ [min, max] <b>闭区间</b>（用 long 截断，确保 max 也可能取到）</li>
     *   <li>{@code mode = "increment"}：值 = initial + step（不累加，仅计算一次），按精度格式化</li>
     *   <li>{@code mode = "fixed"} / 空 / "null"：跳过计算（prop 字段保留原值或被外部覆盖）</li>
     *   <li>其他未知 mode：跳过，保留原样</li>
     * </ul>
     * <p>
     * <b>精度控制</b>：默认 <b>0</b> 位小数（整数，与 RPA 侧期望对齐；任务侧
     * {@code SystemTaskServiceImpl.processVariableNumber} 默认 precision=2，但事件侧用户明确要整数）。
     * 可通过 taskData 中的 {@code {prop}_precision} 字段（Integer / 数字字符串）自定义为 2/4 等小数位数。
     * 计算结果以 <b>字符串</b> 形式写入 prop（参考任务侧 {@code String.format("%.{precision}f", value)}），
     * 避免传给 RPA 时出现 {@code 5.329443162848506} 这类长串小数。
     *
     * @param dataMap 待解析的 map（原地修改；通常传入 event.taskData 的副本，避免污染原始 event 数据）
     */
    public static void resolveVariableParams(Map<String, Object> dataMap) {
        if (dataMap == null || dataMap.isEmpty()) {
            return;
        }
        // 快照 _mode 键，避免遍历中修改 map 结构
        List<String> modeKeys = new ArrayList<>();
        for (String k : dataMap.keySet()) {
            if (k != null && k.endsWith("_mode")) {
                // ★ 修复：必须先判定 mode 值是否"可变参数模式"，避免误伤业务字段。
                //   之前 endsWith("_mode") 太宽，把 event_mode / dispatch_mode / simulation_mode
                //   这类业务 key 也当成"可变参数模式键"处理，最后 dataMap.remove(modeKey) 把它们删了，
                //   导致传给 RPA 时这些业务字段丢失。
                //   修复：仅当 mode 值是已知的可变参数模式时，才视为模式键。
                Object modeVal = dataMap.get(k);
                String mode = modeVal == null ? "" : String.valueOf(modeVal).trim();
                if ("range".equals(mode) || "increment".equals(mode) || "fixed".equals(mode)
                        || mode.isEmpty() || "null".equalsIgnoreCase(mode)) {
                    modeKeys.add(k);
                }
                // 未知 mode 值（如 "ONE_TIME_TASK" / "DIRECT_ENTRY" / "LONG_STAY"）：
                //   这是业务字段而不是可变参数模式，**不要**移除，让它原样透传给 RPA。
            }
        }
        for (String modeKey : modeKeys) {
            String prop = modeKey.substring(0, modeKey.length() - "_mode".length());
            Object modeVal = dataMap.get(modeKey);
            String mode = modeVal == null ? "" : String.valueOf(modeVal);
            // 读精度（可选，默认 0 = 整数）
            int precision = resolvePrecision(dataMap.get(prop + "_precision"));
            if ("range".equals(mode)) {
                Double min = toDouble(dataMap.get(prop + "_min"));
                Double max = toDouble(dataMap.get(prop + "_max"));
                if (min != null && max != null && max >= min) {
                    // 闭区间 [min, max] 整数：(long)(min + Math.random() * (max - min + 1))
                    //   random ∈ [0,1) → randomValue ∈ [min, max+1) → long 截断后 ∈ {min, min+1, ..., max}
                    long randomValue = (long) (min + Math.random() * (max - min + 1));
                    dataMap.put(prop, String.format("%." + precision + "f", (double) randomValue));
                }
            } else if ("increment".equals(mode)) {
                Double initial = toDouble(dataMap.get(prop + "_initial"));
                Double step = toDouble(dataMap.get(prop + "_step"));
                if (initial != null && step != null) {
                    dataMap.put(prop, String.format("%." + precision + "f", initial + step));
                }
            }
            // 不论是否成功计算，统一清理衍生字段，避免 RPA 收到 _mode/_min/_max 等无关变量
            dataMap.remove(modeKey);
            dataMap.remove(prop + "_min");
            dataMap.remove(prop + "_max");
            dataMap.remove(prop + "_initial");
            dataMap.remove(prop + "_step");
            dataMap.remove(prop + "_precision");
        }
    }

    /**
     * 把对象转成 Double，无法转换返回 null（用于可变参数计算容错）。
     */
    private static Double toDouble(Object val) {
        if (val == null) return null;
        if (val instanceof Number) {
            return ((Number) val).doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(val));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 读取精度配置（默认 <b>0</b> = 整数；事件侧用户明确要整数；任务侧
     * {@code SystemTaskServiceImpl.processVariableNumber} 默认 precision=2 但走的是不同入口）。
     * 非法值 / null / 负数 → 0。
     */
    private static int resolvePrecision(Object val) {
        if (val == null) {
            return 0;
        }
        if (val instanceof Number) {
            int p = ((Number) val).intValue();
            return p < 0 ? 0 : p;
        }
        try {
            int p = Integer.parseInt(String.valueOf(val));
            return p < 0 ? 0 : p;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void saveEventDeviceBindings(Long eventId, Long projectId, List<DeviceInfoVO> devices) {
        if (CollUtil.isEmpty(devices)) return;

        // 验证设备属于该项目，过滤掉跨项目的设备
        Set<String> deviceIdStrs = devices.stream()
                .map(DeviceInfoVO::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (CollUtil.isNotEmpty(deviceIdStrs)) {
            Set<String> poolDeviceIds = dispatchDevicePoolRepository.getService().list(
                            new LambdaQueryWrapper<DispatchDevicePool>()
                                    .eq(DispatchDevicePool::getProjectId, projectId)
                                    .in(DispatchDevicePool::getDeviceId, deviceIdStrs))
                    .stream()
                    .map(DispatchDevicePool::getDeviceId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            long invalidCount = deviceIdStrs.size() - poolDeviceIds.size();
            if (invalidCount > 0) {
                log.warn("跨项目设备被过滤: projectId={}, 设备共{}台, 不属于该项目{}台", projectId, deviceIdStrs.size(), invalidCount);
            }
            devices = devices.stream()
                    .filter(d -> d != null && poolDeviceIds.contains(d.getDeviceId()))
                    .toList();
        }

        if (CollUtil.isEmpty(devices)) return;

        List<DispatchEventDevice> bindings = devices.stream()
                .map(d -> {
                    DispatchEventDevice binding = new DispatchEventDevice();
                    binding.setEventId(eventId);
                    binding.setProjectId(projectId);
                    binding.setDeviceId(Long.valueOf(d.getDeviceId()));
                    binding.setDeviceIp(d.getDeviceIp());
                    return binding;
                })
                .collect(Collectors.toList());

        dispatchEventDeviceRepository.getService().saveBatch(bindings);
    }

    // ===== 内容策略 totalDevices 应用（addEvent 用）=====

    /**
     * 默认互动密度（每分钟每台设备执行次数）。与
     * {@link =#} 保持一致。
     */
    private static final int DEFAULT_INTERACTION_DENSITY_INT = DispatchConstants.DEFAULT_INTERACTION_DENSITY;

    /**
     * addEvent：根据内容策略覆盖 event.totalDevices，满足互动密度公式。
     * <p>
     * 公式：{@code totalDevices = interactionDensity × periodMinutes × Σ expansionCount}
     * <ul>
     *   <li>interactonDensity 来自 {@code taskData.contentSchedule.interactionDensity}，默认 10</li>
     *   <li>periodMinutes 来自 event.startTime/endTime，默认 10 分钟</li>
     *   <li>Σ expansionCount = 各 topic.expansionCount 之和（per 设备循环次数求和）</li>
     * </ul>
     * 适用范围（用户确认）：所有<b>非脉冲、非立即</b>的节奏都按此公式算，包括：
     * <ul>
     *   <li>{@link ContentRhythmEnum#LINEAR}（匀速）</li>
     *   <li>{@link ContentRhythmEnum#S_LINEAR}（S 曲线）</li>
     *   <li>默认节奏 / 未指定节奏（兜底走 S_LINEAR）</li>
     * </ul>
     * <b>不适用</b>的节奏（沿用 dto.totalDevices）：
     * <ul>
     *   <li>{@link ContentRhythmEnum#WAVE_INCREMENT}（脉冲 PULSE）</li>
     *   <li>{@link ContentRhythmEnum#IMMEDIATE}（立即 IMMEDIATELY）</li>
     * </ul>
     * 理由：脉冲 / 立即的派发节奏由各自 entryRhythm 决定，与"互动密度"无关。
     * <p>
     * 例：density=10/分钟, period=5 分钟, 1 话题 expansion=5 → totalDevices = 10×5×5 = 250。
     */
    private void applyContentStrategyTotalDevices(DispatchEvent event, DispatchEventAddDTO dto) {
        try {
            // ★ 用户确认：totalDevices 不再做公式覆盖，直接以 dto.totalDevices 为准。
            //   设备数量由调用方在 DTO 里显式指定（即事件配置界面的"设备数量"输入框），
            //   不与 density / periodMinutes / 循环次数耦合——
            //   循环次数由派单侧 ContentScheduleService 的 M × N 模型独立处理（applyContentQuantity 仅展示）。
            //   本方法保留为空占位，避免 addEvent 主流程引用处报错；保留 try/catch 以便未来需要时再启用。
            Integer dtoTotal = dto != null ? dto.getTotalDevices() : null;
            Integer curTotal = event.getTotalDevices();
            if (dtoTotal != null && !dtoTotal.equals(curTotal)) {
                log.info("addEvent: totalDevices 直接取自 dto（不应用密度公式）, eventId={}, dto.totalDevices={}, prev={}",
                        event.getId(), dtoTotal, curTotal);
                event.setTotalDevices(dtoTotal);
            } else if (dtoTotal == null && curTotal != null) {
                log.info("addEvent: dto.totalDevices 为空, 沿用 event.totalDevices={}", curTotal);
            }
        } catch (Exception ex) {
            log.warn("addEvent: 应用 totalDevices 失败, eventId={}", event.getId(), ex);
        }
    }

    /**
     * 计算每个话题的内容数量（向下取整），写入 {@code event.topicContentQuantity}（JSON 格式）。
     * <p>
     * 公式（用户最新确认）：每个 topic 取 base 与 内容数量（M×N）的较小值，再向下取整
     * <pre>{@code 单话题 quantity = floor( min( density × periodMinutes × percentage / 100,  M × N ) )}</pre>
     * <ul>
     *   <li>density 来自 DTO 顶层 {@code interactionIntimacy}（默认 10/分钟）</li>
     *   <li>periodMinutes 来自 event.startTime/endTime（默认 10 分钟）</li>
     *   <li>percentage 来自 dto.topics[i].percentage，<b>单位为百分比（0-100）</b>，参与乘法前需 /100</li>
     *   <li><b>M</b> = 话题内容池行数（{@code contentPool} 数组长度 / {@code presetTopicPoolContent} 按 \n 拆分 / {@code content} 按 \n 拆分；
     *       缺省时兜底为 1）</li>
     *   <li><b>N</b> = 单话题循环次数（{@code topic.expansionCount}，缺省时兜底为 1）</li>
     *   <li><b>M×N</b> = 该话题的"内容数量"——即 SyncTaskStatusListen 里的"话题内容池行数总和"按循环展开后的总量</li>
     *   <li>base 不 floor（小数），最后 min + floor</li>
     * </ul>
     * <b>min 语义</b>（"内容数量"作为硬上限）：
     * <ul>
     *   <li>base &lt; M×N：密度驱动的派发次数不足以覆盖该话题内容量 → 按 base 走（密度优先）</li>
     *   <li>base ≥ M×N：密度派发次数 ≥ 内容数量 → 截到 M×N（多派也是浪费，每个话题最多派 M×N 次）</li>
     * </ul>
     * <b>关键性质</b>：Σ quantity ≤ Σ M×N（事件级"内容数量总和"是 quantity 的硬上限）。
     * 改周期让 density 上升时，quantity 也不会突破这个上限。
     * 用户原话："假设 a 话题 4 条循环 3，b 话题 8 条，这时候随机周期改了，
     * 这个数量最大就是内容数量也就是 20"——
     * 即不管周期改成多少，Σ quantity ≤ Σ M×N = 20。
     * <p>
     * 适用节奏：与 {@link #applyContentStrategyTotalDevices} 一致——非脉冲 / 非立即。
     * 派单侧（{@code ContentScheduleService}）读取此 JSON 决定每个话题的循环派发次数。
     * <p>
     * 例：话题A M=4, N=3（M×N=12），话题B M=8, N=1（M×N=8），Σ M×N=20
     * → period=5min, density=3/min, A 50%, B 30%：base_a=7.5, base_b=4.5
     * → quantity_a = floor(min(7.5, 12)) = 7；quantity_b = floor(min(4.5, 8)) = 4
     * → Σ quantity = 11（≤20）
     * → period 改 20min：base_a=30, base_b=18
     * → quantity_a = min(30, 12) = 12；quantity_b = min(18, 8) = 8
     * → Σ quantity = 20 = Σ M×N ✓（达到硬上限，不再随周期增长）
     */
    private void applyContentQuantity(DispatchEvent event, DispatchEventAddDTO dto) {
        try {
            ContentRhythmEnum rhythm = resolveContentRhythmForDensity(dto);
            recomputeTopicContentQuantity(event, dto.getInteractionIntimacy(),
                    dto.getTopics(), rhythm, "addEvent");
        } catch (Exception ex) {
            log.warn("addEvent: 计算话题内容数量失败, eventId={}", event.getId(), ex);
        }
    }

    /**
     * 共享核心：计算每个话题的内容数量，写入 {@code event.topicContentQuantity}。
     * <p>
     * addEvent / updateEvent / batchUpdateEvent / splitEvent 共用本方法，避免多处代码漂移。
     * 参数全部取自调用方已 set 好的 event 状态（startTime/endTime 已是最新值），
     * 不再依赖任何具体 DTO 类型。
     * <p>
     * 公式：{@code quantity_i = floor(min(base_i, M_i × N_i))}，
     * 保证 Σ quantity ≤ Σ M×N（事件级"内容数量总和"作为硬上限）。
     *
     * @param event               事件对象（入参前应已 set 最新 startTime/endTime，公式才会准）
     * @param interactionIntimacy 互动密度（density，<=0 走默认 10/分钟）
     * @param topics              话题列表（每条含 id/percentage/expansionCount/content[Pool]；null/空 → 不写入）
     * @param rhythm              内容节奏；脉冲 / 立即跳过密度计算
     * @param caller              调用方标识（仅日志："addEvent" / "updateEvent" / "splitEvent" / "batchUpdateEvent"）
     */
    private void recomputeTopicContentQuantity(DispatchEvent event,
                                               Integer interactionIntimacy,
                                               List<Map<String, Object>> topics,
                                               ContentRhythmEnum rhythm,
                                               String caller) {
        try {
            // ★ 用户确认：所有节奏都按 density × periodMinutes × percentage / 100 计算 topicContentQuantity，
            //   不再根据 entryRhythm（IMMEDIATELY / 脉冲 / S_LINEAR / LINEAR / 其它）早退。
            //   之前 IMMEDIATELY/WAVE_INCREMENT 会直接 return，导致 event.topicContentQuantity 保持 null，
            //   派单侧拿到 null 后 quantity 默认 0，话题内容完全派不出去。
            int density = interactionIntimacy != null ? interactionIntimacy : 0;
            if (density <= 0) density = DEFAULT_INTERACTION_DENSITY_INT;
            int periodMinutes = computePeriodMinutes(event);
            if (periodMinutes <= 0) periodMinutes = 10;

            if (topics == null || topics.isEmpty()) {
                return;
            }

            // 单遍：每个 topic 独立计算 quantity = floor(min(base_i, M_i × N_i))
            //   base 不 floor（小数）
            //   M×N = 内容数量（内容池行数 × 循环次数），缺省各 1
            //   min 语义：每个 topic 的 quantity 不超过自己的内容量
            //   floor 语义：最后结果向下取整
            // 关键性质：Σ quantity ≤ Σ M×N（事件级"内容数量总和"），密度再大也不会突破该上限。
            java.util.LinkedHashMap<String, Integer> quantityByTopic = new java.util.LinkedHashMap<>();
            int totalQuantity = 0;
            int totalContentTotal = 0;   // Σ M×N（事件级内容数量总和，作为 quantity 的硬上限）
            for (Map<String, Object> topic : topics) {
                if (topic == null) continue;
                Object idObj = topic.get("id");
                if (idObj == null) continue;
                String topicBizId = idObj.toString();
                int percentage = readTopicPercentage(topic);
                if (percentage <= 0) continue;

                // base 不 floor，保留小数
                double base = (double) density * periodMinutes * percentage / 100.0;
                if (base < 0) base = 0;
                int m = readTopicContentLineCount(topic);
                if (m <= 0) m = 1;
                int n = readTopicExpansionCount(topic);
                if (n <= 0) n = 1;
                int contentTotal = m * n;  // 内容数量 = M × N

                // ★ 用户最新确认：quantity = floor(min(base_i, M_i × N_i))
                //   - base < M×N：按 base 走（密度驱动，不浪费派发配额）
                //   - base ≥ M×N：截到 M×N（密度已超过该话题内容量，多派也是浪费）
                //   即：每个 topic 的 quantity 永远不会超过自己的内容量
                //   Σ quantity 也永远不会超过 Σ M×N（事件级"内容数量总和"）
                // ★ 用户最新要求：计算结果 < 1 时直接 set 为 1（保证每个 topic 至少派 1 次，
                //   避免密度过低 / 内容量 < 1 的 topic 完全不派单）
                double minValue = Math.min(base, (double) contentTotal);
                int quantity = (int) Math.floor(minValue);
                if (quantity < 1) quantity = 1;

                quantityByTopic.put(topicBizId, quantity);
                totalQuantity += quantity;
                totalContentTotal += contentTotal;
            }

            if (quantityByTopic.isEmpty()) {
                return;
            }

            String json = objectMapper.writeValueAsString(quantityByTopic);
            event.setTopicContentQuantity(json);
            // 用户确认：quantity = floor(min(base_i, M_i×N_i))，Σ quantity ≤ Σ M×N，
            //   改了周期 density 上升也不会突破事件级"内容数量总和"上限。
            log.info("{}: 话题内容数量计算完成 (公式 quantity=floor(min(base, M*N))), eventId={}, " +
                            "density={}/min, periodMin={}, Σ M×N={}（硬上限）, Σ各话题quantity={}（≤硬上限）, 详情={}",
                    caller, event.getId(), density, periodMinutes,
                    totalContentTotal, totalQuantity, json);
        } catch (Exception ex) {
            log.warn("{}: 计算话题内容数量失败, eventId={}", caller, event.getId(), ex);
        }
    }

    /**
     * 读取 topic 内容池行数（M = presetTopicPoolContent 按 \n 拆分 / contentPool 数组长度）。
     * <p>
     * 与 {@link #} 口径一致：
     * 优先 presetTopicPoolContent（按 \n 拆分），否则 contentPool（数组），否则 content（按 \n 拆分）。
     * 全部为空 → 返回 0（外层兜底为 1）。
     */
    private int readTopicContentLineCount(Map<String, Object> topic) {
        if (topic == null) return 0;
        Object contentPool = topic.get("contentPool");
        if (contentPool instanceof List<?> list && !list.isEmpty()) {
            return list.size();
        }
        Object preset = topic.get("presetTopicPoolContent");
        if (preset instanceof String s && StrUtil.isNotBlank(s)) {
            return s.split("\n").length;
        }
        Object content = topic.get("content");
        if (content instanceof String c && StrUtil.isNotBlank(c)) {
            return c.split("\n").length;
        }
        return 0;
    }

    /**
     * 读取 topic.expansionCount（单话题循环次数）。
     * <p>
     * 兼容字段名：{@code expansionCount}（主流）。缺省 / 非法 → 返回 0（让外层决定保底）。
     */
    private int readTopicExpansionCount(Map<String, Object> topic) {
        if (topic == null) return 0;
        Object v = topic.get("expansionCount");
        if (v instanceof Number) {
            int n = ((Number) v).intValue();
            return n > 0 ? n : 0;
        }
        if (v != null) {
            try {
                int n = Integer.parseInt(v.toString());
                return n > 0 ? n : 0;
            } catch (NumberFormatException ignore) {
                // 退化为 0
            }
        }
        return 0;
    }

    /**
     * 读取 topic.percentage（百分比 / 权重）。
     * 兼容字段名：{@code percentage}（主流）、{@code weight}（早期别名）、{@code topicRatio}。
     */
    private int readTopicPercentage(Map<String, Object> topic) {
        for (String key : new String[]{"percentage", "weight", "topicRatio"}) {
            Object v = topic.get(key);
            if (v instanceof Number) {
                int n = ((Number) v).intValue();
                if (n > 0) return n;
            } else if (v != null) {
                try {
                    int n = Integer.parseInt(v.toString());
                    if (n > 0) return n;
                } catch (NumberFormatException ignore) {
                    // 退化为下一个 key
                }
            }
        }
        return 0;
    }

    /**
     * 解析 {@code event.topicContentQuantity}（JSON Map）并求和。
     * <p>
     * 返回 null 表示"事件未启用内容数量配置"（topicContentQuantity 字段为空），
     * 此时调用方应回退到 {@code event.totalDevices}（设备数）。
     * <p>
     * JSON 格式：{@code {"topicBizId1": 6, "topicBizId2": 4}}，求和 = 10。
     */
    private Integer sumTopicContentQuantity(DispatchEvent event) {
        if (event == null) return null;
        String json = event.getTopicContentQuantity();
        if (StrUtil.isBlank(json)) return null;
        try {
            JSONObject obj = JSONUtil.parseObj(json);
            long sum = 0;
            for (String key : obj.keySet()) {
                Object v = obj.get(key);
                if (v instanceof Number) {
                    sum += ((Number) v).longValue();
                } else if (v != null) {
                    try {
                        sum += Long.parseLong(v.toString());
                    } catch (NumberFormatException ignore) {
                        // 退化：忽略非法条目
                    }
                }
            }
            return (int) Math.min(sum, Integer.MAX_VALUE);
        } catch (Exception ex) {
            log.warn("解析 topicContentQuantity 求和失败, eventId={}, json={}",
                    event.getId(), json, ex);
            return null;
        }
    }

    /**
     * 从 dto 推断内容节奏：
     * 优先级 taskData.contentSchedule.rhythm → dto.entryRhythm 映射 → 默认 S_LINEAR。
     */
    private ContentRhythmEnum resolveContentRhythmForDensity(DispatchEventAddDTO dto) {
        return resolveContentRhythmForDensity(
                dto.getTaskData(),
                dto.getEntryRhythm());
    }

    /**
     * 从原语参数推断内容节奏（addEvent / updateEvent 共用）：
     * 优先级 taskData.contentSchedule.rhythm → entryRhythm 映射 → 默认 S_LINEAR。
     */
    private ContentRhythmEnum resolveContentRhythmForDensity(Map<String, Object> taskData,
                                                             EntryRhythmEnum entryRhythm) {
        // 1) taskData.contentSchedule.rhythm（支持枚举名 / i18n key）
        if (taskData != null && taskData.get("contentSchedule") instanceof Map) {
            Object rhObj = ((Map<String, Object>) taskData.get("contentSchedule")).get("rhythm");
            if (rhObj != null) {
                String rhStr = rhObj.toString();
                try {
                    return ContentRhythmEnum.valueOf(rhStr);
                } catch (IllegalArgumentException ignore) {
                    // i18n key 形式
                }
                for (ContentRhythmEnum e : ContentRhythmEnum.values()) {
                    if (e.getContent() != null && e.getContent().equalsIgnoreCase(rhStr)) {
                        return e;
                    }
                }
            }
        }
        // 2) entryRhythm 映射（与 ContentScheduleService.mapEntryToContentRhythm 一致）
        if (entryRhythm != null) {
            switch (entryRhythm) {
                case S_SHAPE:
                    return ContentRhythmEnum.S_LINEAR;
                case IMMEDIATELY:
                    return ContentRhythmEnum.IMMEDIATE;
                case LINEAR:
                    return ContentRhythmEnum.LINEAR;
                case PULSE:
                    return ContentRhythmEnum.WAVE_INCREMENT;
                default: // fall through
            }
        }
        return ContentRhythmEnum.S_LINEAR;
    }

    /**
     * 事件周期（分钟）：{@code (endTime - startTime) / 60}，最少 1 分钟；
     * startTime / endTime 任一为空 → 返回 0（外层回退到默认 10）。
     */
    private int computePeriodMinutes(DispatchEvent event) {
        if (event == null || event.getStartTime() == null || event.getEndTime() == null) {
            return 0;
        }
        long sec = Duration.between(event.getStartTime(), event.getEndTime()).getSeconds();
        if (sec <= 0) return 0;
        return Math.max(1, (int) (sec / 60));
    }

    /**
     * Σ topic.expansionCount（每个话题的循环次数求和）。
     * topics 为空 / 所有 expansionCount 缺省 → 返回 0（外层回退到 1）。
     */
    private int computeExpansionTotal(List<Map<String, Object>> topics) {
        if (topics == null || topics.isEmpty()) return 0;
        int total = 0;
        for (Map<String, Object> topic : topics) {
            if (topic == null) continue;
            Object expObj = topic.get("expansionCount");
            int exp = 1;
            if (expObj instanceof Number) {
                exp = ((Number) expObj).intValue();
            } else if (expObj != null) {
                try {
                    exp = Integer.parseInt(expObj.toString());
                } catch (NumberFormatException ignore) {
                    // 退化为 1
                }
            }
            if (exp <= 0) exp = 1;
            total += exp;
        }
        return total;
    }

    @SuppressWarnings("unchecked")
    private void saveTopicPools(Long eventId, Long projectId, Integer totalDevices, List<Map<String, Object>> topics) {
        saveTopicPools(eventId, projectId, totalDevices, topics, null, false);
    }

    /**
     * saveTopicPools 的"带 event"版本：写入 DispatchTopic 后立即从新表读取、重新生成
     * {@code event.topicContentQuantity}，保证 JSON key 永远跟 {@code social_dispatch_topic.topic_id}
     * 同源——根治 "JSON key 跟 DispatchTopic.topicId 失配 → 派单走密度重算 → quantity 偏离" 这一族 bug。
     *
     * @param event 事件对象（提供 startTime/endTime 用于周期计算；可为 null——null 时跳过 JSON 同步）
     */
    @SuppressWarnings("unchecked")
    private void saveTopicPools(Long eventId, Long projectId, Integer totalDevices,
                                List<Map<String, Object>> topics, DispatchEvent event, boolean strict) {
        log.info("saveTopicPools 入口: eventId={}, topics.size={}, topics.isEmpty={}, strict={}",
                eventId, topics == null ? -1 : topics.size(),
                topics == null ? true : topics.isEmpty(), strict);

        // ★ 严格模式（编辑路径）：先做不碰库的规整校验，数据本身有问题时在清空旧话题表之前就失败，不破坏现有话题池。
        if (strict && CollUtil.isNotEmpty(topics)) {
            try {
                normalizeTopicRows(eventId, topics);
            } catch (Exception e) {
                log.error("话题池规整失败, eventId={}, err={}", eventId, e.getMessage(), e);
                throw new BusinessException(TOPIC_POOL_SAVE_FAILED_MESSAGE);
            }
        }

        // ★ 关键：每次 saveTopicPools 进入时，先清空新表（话题 + 设备关联），避免 updateEvent
        //    重复触发导致 social_dispatch_topic_device 行数翻倍。
        //    老表 social_dispatch_topic_pool 已废弃不再写。
        dispatchTopicDeviceRepository.getService().remove(
                new LambdaQueryWrapper<DispatchTopicDevice>()
                        .eq(DispatchTopicDevice::getEventId, eventId));
        dispatchTopicRepository.getService().remove(
                new LambdaQueryWrapper<DispatchTopic>()
                        .eq(DispatchTopic::getEventId, eventId));

        if (CollUtil.isEmpty(topics)) return;

        saveTopicPoolsToNewTables(eventId, topics, strict);

        // ★ 根治 patch：写入 DispatchTopic 之后，立刻从新表读出话题、用 DispatchTopic.topicId 作为
        //   JSON key 重算 event.topicContentQuantity 并持久化。
        //   之前 addEvent / updateEvent 的 recomputeTopicContentQuantity 用的是 dto.topics[i].id，
        //   一旦 dto 跟 saveTopicPoolsToNewTables 写入的 ID 不一致（addEvent 写入 X，updateEvent
        //   写入了 Y 但 JSON 没同步重算）→ JSON key=X 跟 DispatchTopic.topic_id=Y 失配 →
        //   派单侧 quantityOverride 全部 miss → 走 density 重算 → quantity 跟 addEvent 预期
        //   偏离 → 派单数不对。
        //   此处从新写入的 DispatchTopic 读 → 强一致。
        if (event != null) {
            try {
                Integer density = readContentStrategyInteractionIntimacy(eventId);
                syncTopicContentQuantityFromDispatchTopics(event, density);
            } catch (Exception ex) {
                // 不抛出：避免 topic_content_quantity 同步失败连累 saveTopicPools 主流程
                log.warn("saveTopicPools: 同步 topic_contentQuantity 失败, eventId={}", eventId, ex);
            }
        }

        // ★ 用户确认：totalDevices 不在此处覆盖。
        //   设备数量由 addEvent 主流程的 dto.totalDevices 显式传入并由 applyContentStrategyTotalDevices 同步，
        //   本方法只负责话题主表 + 设备关联表的新表写入，不再做"按内容池行数总和"或"话题绑设备总数"覆盖。
        //   保留 try/catch 占位以便未来需要时再启用；当前实现为空操作。
        log.info("saveTopicPools: totalDevices 不再覆盖, 沿用 dto/applyContentStrategyTotalDevices 写入值, eventId={}, totalDevices={}",
                eventId, totalDevices);
    }

    /**
     * 从刚写入的 {@code social_dispatch_topic} 读取话题列表，按 {@link DispatchTopic#getTopicId()}
     * 作为 JSON key 重算 {@code event.topicContentQuantity} 并 updateById。
     * <p>
     * 与 {@link #loadTopicsAsMaps(Long)} 复用同一思路，但会立刻写回 event 并 updateById。
     */
    private void syncTopicContentQuantityFromDispatchTopics(DispatchEvent event, Integer density) {
        if (event == null || event.getId() == null) return;
        Long eventId = event.getId();
        List<DispatchTopic> topics = dispatchTopicRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopic>().eq(DispatchTopic::getEventId, eventId));
        if (CollUtil.isEmpty(topics)) {
            // 表里没话题了 → 清空 JSON（避免旧失配 JSON 残留继续误导派单侧）
            if (StrUtil.isNotBlank(event.getTopicContentQuantity())) {
                event.setTopicContentQuantity(null);
                dispatchEventRepository.getService().updateById(event);
                log.info("saveTopicPools: topicContentQuantity 已清空, eventId={}（新表无话题）", eventId);
            }
            return;
        }
        List<Map<String, Object>> maps = new ArrayList<>(topics.size());
        for (DispatchTopic t : topics) {
            if (t == null || StrUtil.isBlank(t.getTopicId())) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.getTopicId());
            Integer ratio = t.getTopicRatio();
            if (ratio == null) ratio = t.getWeight();
            if (ratio != null) m.put("percentage", ratio);
            if (t.getExpansionCount() != null) m.put("expansionCount", t.getExpansionCount());
            if (StrUtil.isNotBlank(t.getContent())) m.put("content", t.getContent());
            if (StrUtil.isNotBlank(t.getPresetTopicPoolContent())) {
                m.put("presetTopicPoolContent", t.getPresetTopicPoolContent());
            }
            maps.add(m);
        }
        if (maps.isEmpty()) return;
        String contentQtyBefore = event.getTopicContentQuantity();
        recomputeTopicContentQuantity(event, density, maps, null, "saveTopicPoolsSync");
        if (event.getTopicContentQuantity() != null
                && !event.getTopicContentQuantity().equals(contentQtyBefore)) {
            dispatchEventRepository.getService().updateById(event);
            log.info("saveTopicPools: topicContentQuantity 已同步, eventId={}, before={}, after={}",
                    eventId, contentQtyBefore, event.getTopicContentQuantity());
        }
    }

    /**
     * 累计所有话题的派发次数（行数 × expansionCount）。
     * <p>
     * 行数来源优先级：{@code contentPool}（数组，每元素一行）→ {@code presetTopicPoolContent}（按 {@code \n} 拆分）。
     * 两者都为空时该话题贡献 0 行。
     * <p>
     * 派发次数 = lines × expansionCount（{@code social_dispatch_topic.expansion_count}）。
     * 这是 ContentScheduleService 实际会 fire 的次数：每条 (device, topic) 派单循环 N 次
     * （行号按"每设备"独立去重，所以同一台设备循环 N 次时会派 N 个不同行号）。
     * <p>
     * 例：
     * <ul>
     *   <li>5 话题 × 1 行 × expansion=2 → 10 次 fire</li>
     *   <li>1 话题 × 5 行 × expansion=2 → 10 次 fire</li>
     *   <li>1 话题 × 2 行 × expansion=2 → 4 次 fire（每行被循环 2 次）</li>
     * </ul>
     */
    private int computeTotalContentLines(List<Map<String, Object>> topics) {
        if (CollUtil.isEmpty(topics)) return 0;
        int total = 0;
        for (Map<String, Object> topic : topics) {
            if (topic == null) continue;
            int lines = 0;
            Object contentPool = topic.get("contentPool");
            if (contentPool instanceof List<?> list && !list.isEmpty()) {
                lines = list.size();
            }
            if (lines == 0) {
                Object preset = topic.get("presetTopicPoolContent");
                if (preset instanceof String s && StrUtil.isNotBlank(s)) {
                    lines = s.split("\n").length;
                }
            }
            int expansion = 1;
            Object expObj = topic.get("expansionCount");
            if (expObj instanceof Number num) {
                int v = num.intValue();
                if (v > 0) expansion = v;
            } else if (expObj != null) {
                try {
                    int v = Integer.parseInt(expObj.toString());
                    if (v > 0) expansion = v;
                } catch (NumberFormatException ignore) {
                    // 退化为 1
                }
            }
            total += lines * expansion;
        }
        return total;
    }

    /**
     * 把前端 topics[] 展开写入新表（话题主表 + 设备关联表）。
     * <p>
     * 与 {@link #saveTopicPools} 的差异：
     * <ul>
     *     <li>新模型：{@code social_dispatch_topic} 一行 = 一个话题（按 topicId 持久化）；
     *         {@code social_dispatch_topic_device} 一行 = 一台绑设备（一个 topic 可绑 N 台）</li>
     *     <li>不再使用老表 topic_id 字符串作为业务键 —— 用 topic 自身自增 id 作为关联键</li>
     * </ul>
     * <p>
     * 注意：前端 topics[].id 是前端临时 id，不写入；topicId 用业务侧 topicId 字符串（如 {@code topic-1785821026167-b49i}）。
     */
    private void saveTopicPoolsToNewTables(Long eventId, List<Map<String, Object>> topics) {
        saveTopicPoolsToNewTables(eventId, topics, false);
    }

    /** 话题池落库失败时给用户的提示（严格模式）。 */
    private static final String TOPIC_POOL_SAVE_FAILED_MESSAGE = "话题池保存失败，本次编辑未完成，请重试";

    /**
     * @param strict true=落库失败抛 {@link BusinessException}（updateEvent 编辑路径；无事务，旧话题已清空、新话题可能写了一半，
     *               重试编辑会先清后写自愈）；false=只记日志吞掉（addEvent：保持「先建事件再落话题」的容错）
     */
    private void saveTopicPoolsToNewTables(Long eventId, List<Map<String, Object>> topics, boolean strict) {
        if (CollUtil.isEmpty(topics)) return;
        try {
            // 1) 校验/规整：前端 topics[] -> DispatchTopic（按业务 topicId 去重，后者覆盖前者）
            Map<String, DispatchTopic> topicByBizId = normalizeTopicRows(eventId, topics);
            // 2) 落话题表：已存在同 eventId + topicId 则复用主键，否则 save 拿主键
            persistTopicRows(eventId, topicByBizId);
            // 3) 落设备关联表：devices[] 直接绑定 + deviceType 标签解析，拿到话题主键后一次性 saveBatch
            List<DispatchTopicDevice> deviceRecords = buildTopicDeviceRecords(eventId, topics, topicByBizId);
            if (!deviceRecords.isEmpty()) {
                dispatchTopicDeviceRepository.getService().saveBatch(deviceRecords);
            }

            log.info("话题池已写入新表: eventId={}, topicCount={}, deviceCount={}",
                    eventId, topicByBizId.size(), deviceRecords.size());
        } catch (Exception e) {
            // 不再重抛：避免新表写入失败连带 addEvent 接口 500，
            // 但保留完整堆栈供排查
            log.error("写入话题池新表失败, eventId={}, topics.size={}, err={}",
                    eventId, topics == null ? -1 : topics.size(), e.getMessage(), e);
            // 同时打印第一条 topic 的字段（便于人眼看到 key 名差异）
            if (topics != null && !topics.isEmpty()) {
                log.error("样本话题 keys={}", topics.get(0).keySet());
            }
            if (strict) {
                throw new BusinessException(TOPIC_POOL_SAVE_FAILED_MESSAGE);
            }
        }
    }

    /**
     * 校验/规整：把前端 topics[] 转成 {@link DispatchTopic}（尚未入库）。
     * <ul>
     *     <li>topics[].id 是话题业务 id（如 {@code topic-1785821026167-b49i}），缺失时生成 {@code topic-<16位hex>}；</li>
     *     <li>topicRatio 缺失回退 percentage(weight)；content 取 contentPool 以 \n 连接，缺失回退 presetTopicPoolContent；</li>
     *     <li>deviceType（账号标签 ID 列表）以逗号连接持久化到 device_type；</li>
     *     <li>同一业务 id 出现多次时只保留最后一个。</li>
     * </ul>
     */
    @SuppressWarnings("unchecked")
    private Map<String, DispatchTopic> normalizeTopicRows(Long eventId, List<Map<String, Object>> topics) {
        Map<String, DispatchTopic> topicByBizId = new LinkedHashMap<>();
        for (Map<String, Object> topic : topics) {
            String topicBizId = topic.get("id") != null ? topic.get("id").toString() : null;
            String topicName = topic.get("name") != null ? topic.get("name").toString() : null;
            // 没业务 id 的兜底
            if (StrUtil.isBlank(topicBizId)) {
                topicBizId = "topic-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            }

            DispatchTopic topicRow = new DispatchTopic();
            topicRow.setEventId(eventId);
            topicRow.setTopicId(topicBizId);
            topicRow.setTopicName(topicName);
            topicRow.setWeight(toInteger(topic.get("percentage")));
            topicRow.setExpansionMode(toStringOrNull(topic.get("expansionMode")));
            Integer expansionCount = toInteger(topic.get("expansionCount"));
            topicRow.setExpansionCount(expansionCount);
            topicRow.setPresetTopicPoolContent(toStringOrNull(topic.get("presetTopicPoolContent")));
            topicRow.setPresetTopicPoolMode(toStringOrNull(topic.get("presetTopicPoolMode")));
            String content = null;
            if (topic.get("contentPool") instanceof List) {
                content = String.join("\n", ((List<Object>) topic.get("contentPool"))
                        .stream().map(Object::toString).collect(Collectors.toList()));
            }
            if (content == null) content = topicRow.getPresetTopicPoolContent();
            topicRow.setContent(content);
            topicRow.setInteractionIntimacy(toInteger(topic.get("interactionIntimacy")));
            Integer topicRatio = toInteger(topic.get("topicRatio"));
            if (topicRatio == null) topicRatio = topicRow.getWeight(); // 兜底
            topicRow.setTopicRatio(topicRatio);

            // ★ 把 deviceType（账号标签 ID 列表）持久化到 social_dispatch_topic.device_type
            //    内容策略执行时，若 social_dispatch_topic_device 表中该 topic 无设备，
            //    ContentScheduleService 会按此字段实时解析账号→设备。
            Object deviceTypeForTopic = topic.get("deviceType");
            if (deviceTypeForTopic instanceof List) {
                String dt = ((List<Object>) deviceTypeForTopic).stream()
                        .map(Object::toString)
                        .filter(StrUtil::isNotBlank)
                        .collect(Collectors.joining(","));
                if (StrUtil.isNotBlank(dt)) {
                    topicRow.setDeviceType(dt);
                }
            }

            topicByBizId.put(topicBizId, topicRow);
        }
        return topicByBizId;
    }

    /**
     * 落话题表：按业务 topicId 判断库里是否已有同 eventId 的话题，有则复用（替换 map 里的行，拿到已有主键），
     * 无则 save 回填主键。
     */
    private void persistTopicRows(Long eventId, Map<String, DispatchTopic> topicByBizId) {
        for (String bizId : new ArrayList<>(topicByBizId.keySet())) {
            DispatchTopic existing = dispatchTopicRepository.getService().getOne(
                    new LambdaQueryWrapper<DispatchTopic>()
                            .eq(DispatchTopic::getEventId, eventId)
                            .eq(DispatchTopic::getTopicId, bizId)
                            .last("LIMIT 1"));
            if (existing != null) {
                topicByBizId.put(bizId, existing);
            } else {
                dispatchTopicRepository.getService().save(topicByBizId.get(bizId));
            }
        }
    }

    /**
     * 构造设备关联记录：合并策略 先 devices[]（直接绑定）→ 再 deviceType[] 解析出的设备 → 去重。
     * 没有业务 id 的话题其设备关联被丢弃（与历史行为一致）。
     */
    @SuppressWarnings("unchecked")
    private List<DispatchTopicDevice> buildTopicDeviceRecords(Long eventId, List<Map<String, Object>> topics,
                                                              Map<String, DispatchTopic> topicByBizId) {
        List<DispatchTopicDevice> deviceRecords = new ArrayList<>();
        for (Map<String, Object> topic : topics) {
            String topicBizId = topic.get("id") != null ? topic.get("id").toString() : null;
            if (StrUtil.isBlank(topicBizId)) continue;
            DispatchTopic topicRow = topicByBizId.get(topicBizId);
            if (topicRow == null) continue;

            Object devicesObj = topic.get("devices");
            if (devicesObj instanceof List && !((List<Object>) devicesObj).isEmpty()) {
                for (Map<String, Object> dev : (List<Map<String, Object>>) devicesObj) {
                    DispatchTopicDevice td = new DispatchTopicDevice();
                    td.setTopicPkId(topicRow.getId());
                    td.setTopicId(topicRow.getTopicId());
                    td.setEventId(eventId);
                    td.setDeviceId(dev.get("deviceId") != null ? dev.get("deviceId").toString() : null);
                    td.setDeviceIp(dev.get("deviceIp") != null ? dev.get("deviceIp").toString() : null);
                    td.setAccountName(dev.get("accountName") != null ? dev.get("accountName").toString() : null);
                    Object tagId = dev.get("tagId");
                    if (tagId instanceof Number) td.setTagId(((Number) tagId).longValue());
                    deviceRecords.add(td);
                }
            }
            // ★ 设备类型（deviceType = 账号标签 ID 列表）：解析为该事件项目下的设备并入设备池。
            Object deviceTypeObj = topic.get("deviceType");
            if (deviceTypeObj instanceof List && !((List<Object>) deviceTypeObj).isEmpty()) {
                List<String> accountTagIds = ((List<Object>) deviceTypeObj).stream()
                        .map(Object::toString)
                        .filter(StrUtil::isNotBlank)
                        .toList();
                if (CollUtil.isNotEmpty(accountTagIds)) {
                    List<DispatchTopicDevice> tagResolved = resolveDevicesByAccountTags(
                            eventId, accountTagIds, deviceRecords);
                    // 补 topicPkId / topicId / eventId（resolveDevicesByAccountTags 不知道当前 topic）
                    for (DispatchTopicDevice td : tagResolved) {
                        td.setTopicPkId(topicRow.getId());
                        td.setTopicId(topicRow.getTopicId());
                        td.setEventId(eventId);
                    }
                    deviceRecords.addAll(tagResolved);
                }
            }
        }
        return deviceRecords;
    }

    /**
     * 按账号标签 ID 解析事件项目下的设备。
     * <p>
     * 链路：{@code social_account_tag_org.tagId → accountId → Account.deviceId → DispatchDevicePool}。
     * 去重来源：传入 {@code deviceRecords} 已有设备 deviceId（来自 topics[].devices 直接绑定部分），
     * 标签解析出的设备若与已有重复则丢弃。
     * <p>
     * 只过滤该项目下、{@code accountStatus != EXCEPTION} 的可用设备。
     *
     * @param eventId       事件 ID（用于查项目下设备）
     * @param accountTagIds 账号标签 ID 字符串列表（前端可能传 String 或 Long，统一转 String）
     * @param deviceRecords 当前 topic 已收集的设备记录（用于去重）
     * @return 解析出的新设备记录列表（不与 deviceRecords 重复）
     */
    private List<DispatchTopicDevice> resolveDevicesByAccountTags(Long eventId,
                                                                  List<String> accountTagIds,
                                                                  List<DispatchTopicDevice> deviceRecords) {
        if (CollUtil.isEmpty(accountTagIds) || eventId == null) {
            return Collections.emptyList();
        }
        try {
            // 1) 标签 ID → 账号 ID 列表
            List<Long> tagIdLongs = accountTagIds.stream()
                    .map(id -> {
                        try {
                            return Long.parseLong(id);
                        } catch (NumberFormatException e) {
                            return null;
                        }
                    })
                    .filter(Objects::nonNull)
                    .toList();
            if (CollUtil.isEmpty(tagIdLongs)) {
                return Collections.emptyList();
            }
            List<Long> accountIds = accountTagOrgRepository.getService().list(
                            new LambdaQueryWrapper<AccountTagOrg>()
                                    .in(AccountTagOrg::getTagId, tagIdLongs))
                    .stream().map(AccountTagOrg::getAccountId).distinct().toList();
            if (CollUtil.isEmpty(accountIds)) {
                log.info("deviceType 标签无关联账号, eventId={}, tagIds={}", eventId, accountTagIds);
                return Collections.emptyList();
            }

            // 2) 账号 → 设备 ID
            List<String> deviceIds = accountRepository.getService().list(
                            new LambdaQueryWrapper<Account>()
                                    .in(Account::getId, accountIds)
                                    .isNotNull(Account::getDeviceId)
                                    .ne(Account::getDeviceId, "-")
                                    .ne(Account::getDeviceId, ""))
                    .stream()
                    .map(Account::getDeviceId)
                    .filter(StrUtil::isNotBlank)
                    .distinct()
                    .toList();
            if (CollUtil.isEmpty(deviceIds)) {
                log.info("deviceType 标签下账号无绑定设备, eventId={}, accountCount={}", eventId, accountIds.size());
                return Collections.emptyList();
            }

            // 3) 设备 ID → 项目下设备池
            //    拿项目 ID 查项目下设备池（避免跨项目）
            DispatchEvent ev = dispatchEventRepository.getService().getById(eventId);
            if (ev == null || ev.getProjectId() == null) {
                return Collections.emptyList();
            }
            List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, ev.getProjectId())
                            .in(DispatchDevicePool::getDeviceId, deviceIds));
            if (CollUtil.isEmpty(pools)) {
                log.info("deviceType 解析的设备不在项目池中, eventId={}, projectId={}, deviceIdCount={}",
                        eventId, ev.getProjectId(), deviceIds.size());
                return Collections.emptyList();
            }

            // 4) 与本 topic 已有 devices 去重
            Set<String> existingDeviceIds = deviceRecords.stream()
                    .map(DispatchTopicDevice::getDeviceId)
                    .filter(StrUtil::isNotBlank)
                    .collect(Collectors.toSet());

            List<DispatchTopicDevice> result = new ArrayList<>();
            Set<String> seenInThisBatch = new HashSet<>();
            for (DispatchDevicePool pool : pools) {
                String did = pool.getDeviceId();
                if (StrUtil.isBlank(did)) continue;
                if (existingDeviceIds.contains(did)) continue;
                if (!seenInThisBatch.add(did)) continue;
                // 风控：EXCEPTION 状态设备排除
                if (ProjectAccountStatusEnum.EXCEPTION.equals(pool.getAccountStatus())) {
                    continue;
                }
                DispatchTopicDevice td = new DispatchTopicDevice();
                // topicPkId / topicId / eventId 由外层设置，这里只填充
                // 注：saveTopicPoolsToNewTables 在拿到 topicRow 后再设这些字段
                td.setDeviceId(did);
                td.setDeviceIp(pool.getDeviceIp());
                td.setAccountName(pool.getAccountName());
                // 首个标签 ID 作为该设备的 tagId 记录
                if (!tagIdLongs.isEmpty()) td.setTagId(tagIdLongs.get(0));
                result.add(td);
            }
            log.info("deviceType 解析完成, eventId={}, tagIds={}, poolSize={}, newDevices={}",
                    eventId, accountTagIds, pools.size(), result.size());
            return result;
        } catch (Exception ex) {
            log.error("deviceType 解析异常, eventId={}, tagIds={}", eventId, accountTagIds, ex);
            return Collections.emptyList();
        }
    }

    private static Integer toInteger(Object o) {
        if (o instanceof Number) return ((Number) o).intValue();
        if (o == null) return null;
        try {
            return Integer.parseInt(o.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String toStringOrNull(Object o) {
        return o == null ? null : o.toString();
    }

    /**
     * split 路径专用：把原事件的话题复制到拆分事件，过滤已执行设备。
     * <p>
     * 数据源：{@link #saveTopicPoolsToNewTables} 已经按新模型写入过原事件的话题；
     * 这里直接从新表读、按 topicPkId 复制设备关联。
     */
    private void copyTopicsToNewTablesForSplit(Long origEventId, Long splitEventId, Set<Long> executedDeviceIds) {
        try {
            List<DispatchTopic> origTopics = dispatchTopicRepository.getService().list(
                    new LambdaQueryWrapper<DispatchTopic>()
                            .eq(DispatchTopic::getEventId, origEventId));
            if (CollUtil.isEmpty(origTopics)) {
                return;
            }
            // 复制 topic 主体（eventId → splitEventId）
            Map<Long, Long> origTopicPkToSplitPk = new LinkedHashMap<>();
            for (DispatchTopic t : origTopics) {
                DispatchTopic copy = new DispatchTopic();
                copy.setEventId(splitEventId);
                copy.setTopicId(t.getTopicId());
                copy.setTopicName(t.getTopicName());
                copy.setWeight(t.getWeight());
                copy.setExpansionMode(t.getExpansionMode());
                copy.setExpansionCount(t.getExpansionCount());
                copy.setPresetTopicPoolContent(t.getPresetTopicPoolContent());
                copy.setPresetTopicPoolMode(t.getPresetTopicPoolMode());
                copy.setContent(t.getContent());
                copy.setInteractionIntimacy(t.getInteractionIntimacy());
                copy.setTopicRatio(t.getTopicRatio());
                dispatchTopicRepository.getService().save(copy);
                origTopicPkToSplitPk.put(t.getId(), copy.getId());
            }

            // 复制设备关联：跳过已执行设备
            List<DispatchTopicDevice> origDevices = dispatchTopicDeviceRepository.getService().list(
                    new LambdaQueryWrapper<DispatchTopicDevice>()
                            .eq(DispatchTopicDevice::getEventId, origEventId));
            List<DispatchTopicDevice> splitDevices = new ArrayList<>();
            for (DispatchTopicDevice td : origDevices) {
                Long origTopicPk = td.getTopicPkId();
                if (origTopicPk == null) continue;
                Long splitTopicPk = origTopicPkToSplitPk.get(origTopicPk);
                if (splitTopicPk == null) continue;
                if (td.getDeviceId() != null) {
                    try {
                        if (executedDeviceIds.contains(Long.valueOf(td.getDeviceId()))) {
                            continue;
                        }
                    } catch (NumberFormatException ignore) {
                        // 设备 ID 非数字，保持复制（避免误丢）
                    }
                }
                DispatchTopicDevice copy = new DispatchTopicDevice();
                copy.setTopicPkId(splitTopicPk);
                copy.setTopicId(td.getTopicId());
                copy.setEventId(splitEventId);
                copy.setDeviceId(td.getDeviceId());
                copy.setDeviceIp(td.getDeviceIp());
                copy.setAccountName(td.getAccountName());
                copy.setTagId(td.getTagId());
                splitDevices.add(copy);
            }
            if (!splitDevices.isEmpty()) {
                dispatchTopicDeviceRepository.getService().saveBatch(splitDevices);
            }
            log.info("拆分事件: 话题已复制到新表, splitEventId={}, topics={}, devices={}",
                    splitEventId, origTopics.size(), splitDevices.size());
        } catch (Exception e) {
            log.error("拆分事件复制新表话题失败, origEventId={}, splitEventId={}, err={}",
                    origEventId, splitEventId, e.getMessage(), e);
        }
    }

    private void updateBehaviorStrategyTotalDevices(Long eventId, int totalDevices) {
        List<EventStrategy> strategies = eventStrategyRepository.getService().list(
                new LambdaQueryWrapper<EventStrategy>()
                        .eq(EventStrategy::getEventId, eventId)
                        .eq(EventStrategy::getStrategyType, EventStrategyEnum.BEHAVIOR_STRATEGY));
        if (CollUtil.isNotEmpty(strategies)) {
            EventStrategy strategy = strategies.get(0);
            Map<String, Object> content = strategy.getContent();
            if (content != null) {
                content.put("totalDevices", totalDevices);
                strategy.setContent(content);
                eventStrategyRepository.getService().updateById(strategy);
            }
        }
    }

    /**
     * updateEvent 辅助：从 contentStrategy.interactionIntimacy 读已存的互动密度。
     * <p>
     * 触发场景：用户改了时间但没改 density → dto.getInteractionIntimacy() 为 null，
     * 重算时仍需要用原密度。addEvent 写入 contentStrategy 时已存了一份（行 {@code 962}），
     * 这里读出来兜底。
     */
    private Integer readContentStrategyInteractionIntimacy(Long eventId) {
        try {
            List<EventStrategy> strategies = eventStrategyRepository.getService().list(
                    new LambdaQueryWrapper<EventStrategy>()
                            .eq(EventStrategy::getEventId, eventId)
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.CONTENT_STRATEGY));
            if (CollUtil.isEmpty(strategies)) return null;
            Map<String, Object> content = strategies.get(0).getContent();
            if (content == null) return null;
            Object v = content.get("interactionIntimacy");
            if (v instanceof Number) return ((Number) v).intValue();
            if (v != null) {
                try {
                    return Integer.parseInt(v.toString());
                } catch (NumberFormatException ignore) {
                    return null;
                }
            }
            return null;
        } catch (Exception ex) {
            log.warn("读取 contentStrategy.interactionIntimacy 失败, eventId={}", eventId, ex);
            return null;
        }
    }

    /**
     * updateEvent 辅助：从 social_dispatch_topic 加载该事件现存的话题列表，
     * 转成 {@code List<Map<String, Object>>} 兼容 {@link #recomputeTopicContentQuantity} 的入参格式。
     * <p>
     * 触发场景：用户改了时间但没改 topics → dto.getTopics() 为 null，
     * 重算时仍需要现有话题的 percentage。
     * <p>
     * Map 字段：{@code id} = topicId（业务侧 ID，与 addEvent dto.topics[i].id 一致），
     * {@code percentage} = topicRatio。
     */
    private List<Map<String, Object>> loadTopicsAsMaps(Long eventId) {
        try {
            List<DispatchTopic> topics = dispatchTopicRepository.getService().list(
                    new LambdaQueryWrapper<DispatchTopic>().eq(DispatchTopic::getEventId, eventId));
            if (CollUtil.isEmpty(topics)) return Collections.emptyList();
            List<Map<String, Object>> result = new ArrayList<>(topics.size());
            for (DispatchTopic t : topics) {
                if (t == null || StrUtil.isBlank(t.getTopicId())) continue;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", t.getTopicId());
                if (t.getTopicRatio() != null) m.put("percentage", t.getTopicRatio());
                // ★ 新公式需要 M（内容池行数） + N（循环次数），从 DB 主表一并读出，
                //   让 updateEvent / batchUpdateEvent 走 DB 兜底时也能正确算出 quantity。
                if (t.getExpansionCount() != null) m.put("expansionCount", t.getExpansionCount());
                if (StrUtil.isNotBlank(t.getContent())) m.put("content", t.getContent());
                if (StrUtil.isNotBlank(t.getPresetTopicPoolContent())) {
                    m.put("presetTopicPoolContent", t.getPresetTopicPoolContent());
                }
                result.add(m);
            }
            return result;
        } catch (Exception ex) {
            log.warn("从 DB 加载话题列表失败, eventId={}", eventId, ex);
            return Collections.emptyList();
        }
    }


    private void accumulateExecutedTime(DispatchProject project) {
        if (project.getExecutionStartTime() != null) {
            LocalDateTime lastActive = dispatchCacheRepository.getLastActive(project.getId());
            if (lastActive == null) {
                dispatchCacheRepository.setLastActive(project.getId(), LocalDateTime.now());
                return;
            }
            LocalDateTime now = LocalDateTime.now();
            long sessionSeconds = Duration.between(lastActive, now).getSeconds();
            long current = project.getExecutedSeconds() != null ? project.getExecutedSeconds() : 0L;
            project.setExecutedSeconds(current + Math.max(sessionSeconds, 0));
            dispatchCacheRepository.setLastActive(project.getId(), now);
        }
    }

    private void saveStrategy(Long eventId, EventStrategyEnum strategyType, Map<String, Object> content) {
        if (content == null) {
            return;
        }
        EventStrategy strategy = new EventStrategy();
        strategy.setEventId(eventId);
        strategy.setStrategyType(strategyType);
        strategy.setContent(content);
        eventStrategyRepository.getService().save(strategy);
    }

    private Map<String, Object> loadOrCreateStrategy(Long eventId, EventStrategyEnum strategyType) {
        EventStrategy existing = eventStrategyRepository.getService().getOne(
                new LambdaQueryWrapper<EventStrategy>()
                        .eq(EventStrategy::getEventId, eventId)
                        .eq(EventStrategy::getStrategyType, strategyType));
        if (existing != null && existing.getContent() != null) {
            return new HashMap<>(existing.getContent());
        }
        return new HashMap<>();
    }

    private void saveOrUpdateStrategy(Long eventId, EventStrategyEnum strategyType, Map<String, Object> content) {
        if (content == null) {
            return;
        }
        EventStrategy existing = eventStrategyRepository.getService().getOne(
                new LambdaQueryWrapper<EventStrategy>()
                        .eq(EventStrategy::getEventId, eventId)
                        .eq(EventStrategy::getStrategyType, strategyType));
        if (existing != null) {
            existing.setContent(content);
            eventStrategyRepository.getService().updateById(existing);
        } else {
            EventStrategy strategy = new EventStrategy();
            strategy.setEventId(eventId);
            strategy.setStrategyType(strategyType);
            strategy.setContent(content);
            eventStrategyRepository.getService().save(strategy);
        }
    }

    private void copyStrategy(Long sourceEventId, Long targetEventId, EventStrategyEnum strategyType) {
        Map<String, Object> content = loadOrCreateStrategy(sourceEventId, strategyType);
        if (!content.isEmpty()) {
            saveStrategy(targetEventId, strategyType, content);
        }
    }

    /**
     * 删除事件
     *
     * @param dto 删除事件参数
     */
    @Override
    public void deleteEvent(DispatchEventDelDTO dto) {
        // 删除事件
        DispatchEvent dispatchEvent = dispatchEventRepository.getById(dto.getEventId());
        if (ObjectUtil.isNotEmpty(dispatchEvent)) {
            // B5：先走收尾链路（取消 RPA / 任务置 CANCEL / 释放设备 / 取消内容计划 / 评论记录 CANCEL / 删 Job），再删除
            cleanupEventBeforeDelete(dispatchEvent, "事件删除");
            eventSideEffects.pushUndoSnapshot(List.of(dispatchEvent));
            log.info("第十三个删除标记: 删除单个事件 eventId={}", dto.getEventId());
            dispatchEventRepository.getService().removeById(dispatchEvent);
        }
        // 删除策略
        List<EventStrategy> eventStrategies = eventStrategyRepository.list(new LambdaQueryWrapper<EventStrategy>().eq(EventStrategy::getEventId, dto.getEventId()));
        if (CollUtil.isNotEmpty(eventStrategies)) {
            log.info("第十四个删除标记: 批量删除事件策略 eventId={}", dto.getEventId());
            eventStrategyRepository.getService().removeBatchByIds(eventStrategies);
        }
        // 删除事件设备绑定关系
        log.info("第十五个删除标记: 删除事件设备绑定 eventId={}", dto.getEventId());
        dispatchEventDeviceRepository.getService().remove(
                new LambdaQueryWrapper<DispatchEventDevice>().eq(DispatchEventDevice::getEventId, dto.getEventId()));
        // 话题 / 话题设备关联
        removeTopicRowsByEventIds(List.of(Long.valueOf(String.valueOf(dto.getEventId()))));

        if (dispatchEvent != null) {
            eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(dispatchEvent.getProjectId()), dispatchEvent.getId()));
        }
    }

    /**
     * 删除 / 清空前的事件收尾（B5）：NOT_STARTED / STARTED 事件走 {@link #shutdownEventExecution}
     * （PAUSED 已在暂停时收尾过，终态事件任务早已结束，均不重复触发离场）；随后无条件取消内容节奏计划并 remove XXL-Job。
     * 单步失败只记日志，不抛出，保证调用方继续删除。
     */
    private void cleanupEventBeforeDelete(DispatchEvent event, String reason) {
        try {
            ProjectEventStatusEnum st = event.getEventStatus();
            if (st == null || ProjectEventStatusEnum.NOT_STARTED == st || ProjectEventStatusEnum.STARTED == st) {
                shutdownEventExecution(event, reason);
            }
        } catch (Exception e) {
            log.error("{}: 事件收尾异常(继续删除), eventId={}", reason, event.getId(), e);
        }
        try {
            eventSideEffects.cancelContentSchedule(event.getId());
        } catch (Exception e) {
            log.warn("{}: 取消内容节奏计划异常, eventId={}", reason, event.getId(), e);
        }
        if (event.getJobId() != null) {
            try {
                callfansJobService.remove(event.getJobId());
                log.info("XXL-Job已删除, eventId={}, jobId={}", event.getId(), event.getJobId());
            } catch (Exception e) {
                log.error("删除XXL-Job失败, eventId={}, jobId={}", event.getId(), event.getJobId(), e);
            }
        }
    }

    /** 按事件 ID 批量清话题表与话题设备关联表。 */
    private void removeTopicRowsByEventIds(List<Long> eventIds) {
        if (CollUtil.isEmpty(eventIds)) {
            return;
        }
        try {
            dispatchTopicDeviceRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchTopicDevice>().in(DispatchTopicDevice::getEventId, eventIds));
            dispatchTopicRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchTopic>().in(DispatchTopic::getEventId, eventIds));
        } catch (Exception e) {
            log.warn("清理话题表异常, eventIds={}", eventIds, e);
        }
    }

    /**
     * 修改事件
     *
     * @param dto 修改事件参数
     */
    @Override
    public void updateEvent(DispatchEventUpdateDTO dto) {
        // 与 addEvent 一致：把 DTO 顶层 interactionIntimacy 同步到每个 topic map
        EventEditValidator.syncInteractionIntimacy(dto.getInteractionIntimacy(), dto.getTopics());

        DispatchEvent event = dispatchEventRepository.getById(dto.getEventId());
        if (ObjectUtil.isEmpty(event)) {
            return;
        }
        DispatchEvent before = EventEditImpact.snapshot(event);
        eventSideEffects.pushUndoSnapshot(List.of(event));

        // 执行中的事件编辑时，根据已执行设备数拆分出新事件（拆分时配置变更全部落到拆分事件）
        Set<Long> executedDeviceIds = loadExecutedDeviceIds(event);
        DispatchEvent splitEvent = shrinkAndSplitRunningEvent(event, dto, executedDeviceIds);
        boolean eventSplit = splitEvent != null;
        if (eventSplit) {
            // 撤销时一并删除拆分出的事件，避免遗留重复事件
            eventSideEffects.attachSplitEventToUndo(event.getProjectId(), splitEvent.getId());
        }

        applyEventFieldEdits(event, dto, eventSplit);
        long targetEventId = eventSplit ? splitEvent.getId() : Long.parseLong(dto.getEventId());

        // 任何 updateEvent 都重算 topicContentQuantity（拆分路径已在拆分事件上单独重算）
        if (!eventSplit) {
            recomputeQuantityOnEdit(event, dto.getInteractionIntimacy(), dto.getTopics(),
                    dto.getEntryRhythm(), "updateEvent");
        }
        applyStrategyPatches(targetEventId, dto, true);
        dispatchEventRepository.getService().updateById(event);
        rebindEventDevices(event, dto, splitEvent, executedDeviceIds, targetEventId);

        // 话题池只对非 split 路径生效（split 由 copyTopicsToNewTablesForSplit 处理）。
        // ★ 编辑路径严格模式：落库失败抛业务异常，本次编辑失败（旧实现只记日志仍返回成功）。
        if (!eventSplit) {
            applyTopicPoolEdit(event, targetEventId, dto.getTopics());
        }
        log.info("事件已修改, eventId={}, eventSplit={}, targetEventId={}", event.getId(), eventSplit, targetEventId);

        // ★ 影响派发计划的字段变了：清掉内存里旧的派发计划，让下次 tick 按新配置重新 schedule
        //   （必须在「立即执行」之前，避免清掉刚启动的新计划）
        if (EventEditImpact.requiresDispatchReset(before, event, dto)) {
            eventSideEffects.resetDispatchPlanIfRegistered(event.getId());
        }
        applyJobChangesAfterEdit(event, dto, eventSplit);
        eventSideEffects.publishEventChanged(String.valueOf(event.getProjectId()), event.getId());
    }

    /**
     * 编辑路径统一的话题池同步（updateEvent / batchUpdateEvent 共用）：topics 非空才处理——
     * 严格模式 saveTopicPools = 不碰库的规整校验 → 先清后建话题表 / 话题设备关联 → 按新表重算并落库 topicContentQuantity；
     * 失败抛 {@link BusinessException}。topics 为 null 时不碰话题表；空列表（R18）清空话题表与话题设备关联并清空 topicContentQuantity。
     *
     * @return 是否执行了话题表同步
     */
    private boolean applyTopicPoolEdit(DispatchEvent event, Long targetEventId, List<Map<String, Object>> topics) {
        if (topics == null) {
            // 不带 topics：不碰话题表
            return false;
        }
        if (topics.isEmpty()) {
            // R18：空列表 = 用户删光话题。清话题表 + 话题设备关联，并清空 topicContentQuantity，
            // 否则 isContentRhythmEnabled 仍按话题表存在走内容节奏（旧话题/旧绑定设备）。
            saveTopicPools(targetEventId, event.getProjectId(), event.getTotalDevices(), topics, event, true);
            event.setTopicContentQuantity(null);
            dispatchEventRepository.getService().updateById(event);
            log.info("事件话题已全部删除: eventId={}, 话题表/话题设备关联已清空, topicContentQuantity 已清空", targetEventId);
            return true;
        }
        saveTopicPools(targetEventId, event.getProjectId(), event.getTotalDevices(), topics, event, true);
        return true;
    }

    /** 仅执行中事件需要：该事件下已有任务的设备集合（用于判断是否拆分）。 */
    private Set<Long> loadExecutedDeviceIds(DispatchEvent event) {
        Set<Long> executedDeviceIds = new HashSet<>();
        if (ProjectEventStatusEnum.STARTED == event.getEventStatus()) {
            List<DispatchJobTask> executedTasks = dispatchJobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getEventId, event.getId()));
            executedDeviceIds.addAll(executedTasks.stream()
                    .map(DispatchJobTask::getDeviceId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet()));
        }
        return executedDeviceIds;
    }

    /**
     * 执行中且已有设备执行过 → 原事件收缩 totalDevices 为已执行数并停 job；剩余设备 &gt; 0 时创建拆分事件承接。
     *
     * @return 拆分事件；不拆分（含仅收缩、无剩余设备）返回 null
     */
    private DispatchEvent shrinkAndSplitRunningEvent(DispatchEvent event, DispatchEventUpdateDTO dto,
                                                     Set<Long> executedDeviceIds) {
        int alreadyExecuted = executedDeviceIds.size();
        if (!EventEditPlanner.needsSplit(event, alreadyExecuted)) {
            return null;
        }
        EventEditPlanner.SplitPlan plan = EventEditPlanner.planSplit(event, dto, alreadyExecuted, LocalDateTime.now());
        // 原事件收缩为已执行数（S 曲线循环检测到已满自动退出），不改状态、不取消已有任务；停 XXL-Job 不再分配
        event.setTotalDevices(alreadyExecuted);
        if (event.getJobId() != null) {
            // B17：原事件 Job 不再需要，remove（旧实现只 stop 后把 jobId 置空，Job 在调度端泄漏）
            eventSideEffects.removeJob(event.getJobId());
            event.setJobId(null);
        }
        if (!plan.needsSplitEvent()) {
            return null;
        }
        DispatchEvent splitEvent = EventEditPlanner.buildSplitEvent(event, dto, plan);
        dispatchEventRepository.getService().save(splitEvent);
        Long splitEventId = splitEvent.getId();

        if (dto.getDevices() == null) {
            transferUnexecutedBindings(event.getId(), splitEventId, executedDeviceIds);
        }
        updateBehaviorStrategyTotalDevices(event.getId(), alreadyExecuted);

        // 为拆分事件注册并启动 XXL-Job
        Integer splitJobId = eventSideEffects.registerJob(splitEvent, splitEvent.getEventName(),
                splitEvent.getStartTime(), true);
        if (splitJobId != null) {
            log.info("拆分事件XXL-Job已注册: splitEventId={}, jobId={}", splitEventId, splitJobId);
        }

        // 复制策略 + 话题（去掉已执行设备的绑定）到新事件
        copyStrategy(event.getId(), splitEventId, EventStrategyEnum.BEHAVIOR_STRATEGY);
        copyStrategy(event.getId(), splitEventId, EventStrategyEnum.CONTENT_STRATEGY);
        copyStrategy(event.getId(), splitEventId, EventStrategyEnum.RISK_STRATEGY);
        copyTopicsToNewTablesForSplit(event.getId(), splitEventId, executedDeviceIds);

        recomputeSplitEventQuantity(splitEvent, dto);
        log.info("执行中事件编辑拆分: origEventId={}, splitEventId={}, oldTotal={}, executed={}, remaining={}",
                event.getId(), splitEventId, plan.oldTotal(), alreadyExecuted, plan.remainingCount());
        return splitEvent;
    }

    /** 编辑未重新提交设备列表时，把原事件绑定里「未执行」的设备转移给拆分事件（已执行设备绑定保留在原事件）。 */
    private void transferUnexecutedBindings(Long origEventId, Long splitEventId, Set<Long> executedDeviceIds) {
        List<DispatchEventDevice> origBindings = dispatchEventDeviceRepository.getService().list(
                new LambdaQueryWrapper<DispatchEventDevice>().eq(DispatchEventDevice::getEventId, origEventId));
        List<DispatchEventDevice> unexecuted = origBindings.stream()
                .filter(b -> b.getDeviceId() != null && !executedDeviceIds.contains(b.getDeviceId()))
                .collect(Collectors.toList());
        if (CollUtil.isEmpty(unexecuted)) {
            return;
        }
        dispatchEventDeviceRepository.getService().remove(
                new LambdaQueryWrapper<DispatchEventDevice>()
                        .eq(DispatchEventDevice::getEventId, origEventId)
                        .in(DispatchEventDevice::getDeviceId,
                                unexecuted.stream().map(DispatchEventDevice::getDeviceId).collect(Collectors.toList())));
        unexecuted.forEach(b -> b.setId(null));
        unexecuted.forEach(b -> b.setEventId(splitEventId));
        dispatchEventDeviceRepository.getService().saveBatch(unexecuted);
    }

    /**
     * 拆分事件有自己的起止时间且话题已复制到新表：按拆分后的时间 + 现存话题重算 topicContentQuantity 并入库。
     * 失败只记日志（拆分主流程已完成）。
     */
    private void recomputeSplitEventQuantity(DispatchEvent splitEvent, DispatchEventUpdateDTO dto) {
        Long splitEventId = splitEvent.getId();
        try {
            Integer splitDensity = dto.getInteractionIntimacy();
            if (splitDensity == null) {
                splitDensity = readContentStrategyInteractionIntimacy(splitEventId);
            }
            List<Map<String, Object>> splitTopics = dto.getTopics();
            if (splitTopics == null) {
                splitTopics = loadTopicsAsMaps(splitEventId);
            }
            ContentRhythmEnum splitRhythm = resolveContentRhythmForDensity(splitEvent.getTaskData(), dto.getEntryRhythm());
            recomputeTopicContentQuantity(splitEvent, splitDensity, splitTopics, splitRhythm, "splitEvent");
            dispatchEventRepository.getService().updateById(splitEvent);
            log.info("splitEvent: topicContentQuantity 已重算并入库, splitEventId={}, json={}",
                    splitEventId, splitEvent.getTopicContentQuantity());
        } catch (Exception ex) {
            log.warn("splitEvent: 重算 topicContentQuantity 失败, splitEventId={}", splitEventId, ex);
        }
    }

    /** 事件实体字段差异：名称 → （非拆分）时间/脚本/设备数 → taskData → 赛道。拆分时配置变更全部落到拆分事件。 */
    private void applyEventFieldEdits(DispatchEvent event, DispatchEventUpdateDTO dto, boolean eventSplit) {
        EventEditPlanner.applyName(event, dto);
        if (!eventSplit) {
            // 霸屏：startTime 一律拨到 NOW，endTime 按原周期平移，未开始/暂停置为已开始
            if (Boolean.TRUE.equals(dto.getIsScreenDominance())) {
                EventEditPlanner.applyScreenDominanceTimeShift(event, LocalDateTime.now());
            } else {
                EventEditPlanner.applyScheduleTimes(event, dto);
            }
            EventEditPlanner.applyProgramAndDeviceCount(event, dto);
        }
        if (dto.getTaskData() != null) {
            DispatchProject project = dispatchProjectRepository.getService().getById(event.getProjectId());
            event.setTaskData(EventEditValidator.cleanTaskData(dto.getTaskData(),
                    project != null ? project.getTargetUrl() : null));
        }
        if (StrUtil.isNotBlank(dto.getTrack())) {
            event.setTrack(dto.getTrack());
        }
    }

    /**
     * 重算 event.topicContentQuantity（updateEvent / batchUpdateEvent 共用）：
     * density / topics 优先取本次 DTO，缺省时分别从内容策略 / 现存话题表兜底。失败只记日志。
     */
    private void recomputeQuantityOnEdit(DispatchEvent event, Integer dtoDensity,
                                         List<Map<String, Object>> dtoTopics, EntryRhythmEnum entryRhythm,
                                         String caller) {
        try {
            Integer density = dtoDensity != null ? dtoDensity : readContentStrategyInteractionIntimacy(event.getId());
            List<Map<String, Object>> topics = dtoTopics != null ? dtoTopics : loadTopicsAsMaps(event.getId());
            ContentRhythmEnum rhythm = resolveContentRhythmForDensity(event.getTaskData(), entryRhythm);
            String contentQtyBefore = event.getTopicContentQuantity();
            recomputeTopicContentQuantity(event, density, topics, rhythm, caller);
            if (event.getTopicContentQuantity() != null
                    && !event.getTopicContentQuantity().equals(contentQtyBefore)) {
                log.info("{}: topicContentQuantity 已重算, eventId={}, before={}, after={}",
                        caller, event.getId(), contentQtyBefore, event.getTopicContentQuantity());
            }
        } catch (Exception ex) {
            log.warn("{}: 重算 topicContentQuantity 失败, eventId={}", caller, event.getId(), ex);
        }
    }

    /**
     * 行为 / 内容 / 风控三类策略的增量合并写入（updateEvent 与 batchUpdateEvent 共用）。
     *
     * @param emptyTopicsOverwrite true=updateEvent 语义（topics 非 null 即覆盖）；false=batch 语义（topics 非空才覆盖）
     */
    private void applyStrategyPatches(Long eventId, DispatchEventUpdateDTO dto, boolean emptyTopicsOverwrite) {
        if (EventEditPlanner.needsBehaviorUpdate(dto)) {
            Map<String, Object> bs = loadOrCreateStrategy(eventId, EventStrategyEnum.BEHAVIOR_STRATEGY);
            EventEditPlanner.applyBehaviorPatch(bs, dto);
            saveOrUpdateStrategy(eventId, EventStrategyEnum.BEHAVIOR_STRATEGY, bs);
        }
        if (EventEditPlanner.needsContentUpdate(dto, emptyTopicsOverwrite)) {
            Map<String, Object> cs = loadOrCreateStrategy(eventId, EventStrategyEnum.CONTENT_STRATEGY);
            EventEditPlanner.applyContentPatch(cs, dto, emptyTopicsOverwrite);
            saveOrUpdateStrategy(eventId, EventStrategyEnum.CONTENT_STRATEGY, cs);
        }
        if (EventEditPlanner.needsRiskUpdate(dto)) {
            Map<String, Object> rs = loadOrCreateStrategy(eventId, EventStrategyEnum.RISK_STRATEGY);
            EventEditPlanner.applyRiskPatch(rs, dto);
            saveOrUpdateStrategy(eventId, EventStrategyEnum.RISK_STRATEGY, rs);
        }
    }

    /** 设备绑定重建：拆分场景原事件仅保留已执行设备、拆分事件绑定未执行设备；普通场景清空后重建。 */
    private void rebindEventDevices(DispatchEvent event, DispatchEventUpdateDTO dto, DispatchEvent splitEvent,
                                    Set<Long> executedDeviceIds, long targetEventId) {
        if (dto.getDevices() == null) {
            return;
        }
        if (splitEvent != null) {
            Long splitEventId = splitEvent.getId();
            List<DeviceInfoVO> unexecutedDevices = dto.getDevices().stream()
                    .filter(d -> d.getDeviceId() != null && !executedDeviceIds.contains(Long.valueOf(d.getDeviceId())))
                    .toList();
            if (CollUtil.isNotEmpty(unexecutedDevices)) {
                dispatchEventDeviceRepository.getService().remove(
                        new LambdaQueryWrapper<DispatchEventDevice>()
                                .eq(DispatchEventDevice::getEventId, event.getId())
                                .in(DispatchEventDevice::getDeviceId,
                                        unexecutedDevices.stream().map(DeviceInfoVO::getDeviceId).map(Long::valueOf)
                                                .collect(Collectors.toList())));
            }
            dispatchEventDeviceRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchEventDevice>().eq(DispatchEventDevice::getEventId, splitEventId));
            if (CollUtil.isNotEmpty(unexecutedDevices)) {
                saveEventDeviceBindings(splitEventId, event.getProjectId(), unexecutedDevices);
            }
            updateBehaviorStrategyTotalDevices(splitEventId, unexecutedDevices.size());
        } else {
            dispatchEventDeviceRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchEventDevice>().eq(DispatchEventDevice::getEventId, targetEventId));
            if (CollUtil.isNotEmpty(dto.getDevices())) {
                saveEventDeviceBindings(targetEventId, event.getProjectId(), dto.getDevices());
            }
            updateBehaviorStrategyTotalDevices(targetEventId, dto.getDevices().size());
        }
    }

    /** 时间相关 job 副作用：拖到已过去的时间 → 立即执行（跳过 cron 更新）；否则有 job 则更新 cron。 */
    private void applyJobChangesAfterEdit(DispatchEvent event, DispatchEventUpdateDTO dto, boolean eventSplit) {
        if (dto.getStartTime() == null) {
            return;
        }
        if (dto.getStartTime().isBefore(LocalDateTime.now())
                && event.getEventStatus() == ProjectEventStatusEnum.NOT_STARTED) {
            if (!eventSplit) {
                event.setStartTime(dto.getStartTime());
                dispatchEventRepository.getService().updateById(event);
                eventSideEffects.executeNow(event.getId());
            }
        } else if (event.getJobId() != null) {
            // B3：cron 与库里 startTime 用同一个值（startTime 变更时库里是 dto+2 分钟；executeEvent 拒绝「startTime 在未来」的触发，
            // 若 cron 仍按 dto 原时间会在 T 触发即被拒绝并停 Job，事件永不执行）
            eventSideEffects.updateJobCron(event.getJobId(), dto.getEventName(), dto.getEventId(), event.getStartTime());
        }
    }

    @Override
    public String batchUpdateEvent(DispatchEventBatchUpdateDTO dto) {
        if (CollUtil.isEmpty(dto.getEvents())) {
            return null;
        }
        // 先批量查现有事件，过滤掉不需要更新的（不存在 / 终态 / 未开始且已过期），避免与现状态机冲突
        Map<String, DispatchEvent> eventMap = loadEventsById(dto.getEvents());
        EventEditValidator.BatchFilterResult filtered =
                EventEditValidator.filterBatchEvents(dto.getEvents(), eventMap, LocalDateTime.now());
        String skipMessage = filtered.skippedTerminalIds().isEmpty() ? null
                : "已跳过终态事件(已完成/已取消/已失败), eventIds=" + String.join(",", filtered.skippedTerminalIds());
        if (filtered.effective().isEmpty()) {
            log.info("batchUpdateEvent: 过滤后无有效事件, 全部跳过, projectId={}, skippedTerminal={}, skippedExpired={}, terminalIds={}",
                    dto.getProjectId(), filtered.skippedNonNotStarted(), filtered.skippedExpired(),
                    filtered.skippedTerminalIds());
            return skipMessage;
        }
        log.info("batchUpdateEvent: 过滤前={}, 过滤后={}, skippedTerminal={}, skippedExpired={}, projectId={}, terminalIds={}",
                dto.getEvents().size(), filtered.effective().size(), filtered.skippedNonNotStarted(),
                filtered.skippedExpired(), dto.getProjectId(), filtered.skippedTerminalIds());

        // B15：STARTED / PAUSED 事件逐个走 updateEvent（复用其 shrinkAndSplitRunningEvent 等语义，不复制）；
        // NOT_STARTED（含状态为空）事件仍走原批量路径。
        List<DispatchEventUpdateDTO> runningDtos = new ArrayList<>();
        List<DispatchEventUpdateDTO> pendingDtos = new ArrayList<>();
        for (DispatchEventUpdateDTO d : filtered.effective()) {
            ProjectEventStatusEnum st = eventMap.get(d.getEventId()).getEventStatus();
            if (st == ProjectEventStatusEnum.STARTED || st == ProjectEventStatusEnum.PAUSED) {
                runningDtos.add(d);
            } else {
                pendingDtos.add(d);
            }
        }
        dto.setEvents(pendingDtos);
        if (!pendingDtos.isEmpty()) {
            batchUpdateNotStartedEvents(dto, eventMap);
        }
        List<String> failedRunning = new ArrayList<>();
        for (DispatchEventUpdateDTO d : runningDtos) {
            try {
                updateEvent(d);
            } catch (Exception e) {
                failedRunning.add(d.getEventId());
                log.error("batchUpdateEvent: 执行中/暂停事件编辑失败(继续其余), eventId={}", d.getEventId(), e);
            }
        }
        if (!failedRunning.isEmpty()) {
            throw new BusinessException("事件 " + String.join(",", failedRunning) + " 编辑失败，其余事件已处理，请重试");
        }
        return skipMessage;
    }

    /** 批量编辑的原路径：仅处理 NOT_STARTED 事件（dto.events 已过滤）。 */
    private void batchUpdateNotStartedEvents(DispatchEventBatchUpdateDTO dto, Map<String, DispatchEvent> eventMap) {
        // 一次批量一个撤销快照（按项目分组，通常只有一个项目）：必须在任何改动之前取，撤销可回到改前
        pushBatchUndoSnapshots(dto.getEvents(), eventMap);

        BatchEditPlan plan = applyBatchFieldEdits(dto.getEvents(), eventMap);
        if (plan.eventsToUpdate.isEmpty()) {
            return;
        }
        // 行为策略 totalDevices（executeCount）→ 事件实体批量落库 → 各事件策略增量合并
        for (DispatchEventUpdateDTO d : dto.getEvents()) {
            DispatchEvent event = eventMap.get(d.getEventId());
            if (d.getExecuteCount() != null && event != null) {
                updateBehaviorStrategyTotalDevices(event.getId(), d.getExecuteCount());
            }
        }
        dispatchEventRepository.getService().updateBatchById(plan.eventsToUpdate);
        for (DispatchEventUpdateDTO d : dto.getEvents()) {
            DispatchEvent event = eventMap.get(d.getEventId());
            if (event != null) {
                applyStrategyPatches(event.getId(), d, false);
            }
        }
        rebindBatchDevices(plan, eventMap);

        // 话题池与 updateEvent 一致：逐事件同步话题表；任一事件失败 → 带事件 id 抛异常，后续事件不再处理
        //（无事务：此前已处理的事件不回滚；已落库的事件字段对应的旧派发计划仍要清理）
        try {
            syncBatchTopicPools(dto.getEvents(), eventMap);
        } catch (RuntimeException ex) {
            plan.dispatchResetEventIds.forEach(eventSideEffects::resetDispatchPlanIfRegistered);
            throw ex;
        }

        // 影响派发计划的字段变了：清掉旧计划（先于立即执行）
        plan.dispatchResetEventIds.forEach(eventSideEffects::resetDispatchPlanIfRegistered);
        updateBatchJobCrons(plan.xxlJobUpdateEventIds, eventMap);
        log.info("批量编辑事件完成, count={}", dto.getEvents().size());
        executeBatchImmediately(plan.immediateExecuteEventIds, eventMap);

        // 每个项目只推一次 WS
        plan.eventsToUpdate.stream()
                .map(DispatchEvent::getProjectId)
                .filter(Objects::nonNull)
                .distinct()
                .forEach(pid -> eventSideEffects.publishProjectChanged(String.valueOf(pid)));
    }

    /** 批量编辑的撤销快照：每个项目推一个（包含该项目下本次批量涉及的全部事件），栈结构与 updateEvent 相同。 */
    private void pushBatchUndoSnapshots(List<DispatchEventUpdateDTO> dtos, Map<String, DispatchEvent> eventMap) {
        Map<Long, List<DispatchEvent>> byProject = new LinkedHashMap<>();
        for (DispatchEventUpdateDTO d : dtos) {
            DispatchEvent event = eventMap.get(d.getEventId());
            if (event != null) {
                byProject.computeIfAbsent(event.getProjectId(), k -> new ArrayList<>()).add(event);
            }
        }
        byProject.values().forEach(eventSideEffects::pushUndoSnapshot);
    }

    /** 逐事件同步话题表（仅 DTO 带非空 topics 的事件）；失败抛带事件 id 的 BusinessException，后续事件不再处理。 */
    private void syncBatchTopicPools(List<DispatchEventUpdateDTO> dtos, Map<String, DispatchEvent> eventMap) {
        for (DispatchEventUpdateDTO d : dtos) {
            DispatchEvent event = eventMap.get(d.getEventId());
            if (event == null || CollUtil.isEmpty(d.getTopics())) {
                continue;
            }
            // 与 updateEvent 一致：DTO 顶层互动密度同步进每个 topic（放在策略 JSON 写入之后，不改变原 JSON 内容）
            EventEditValidator.syncInteractionIntimacy(d.getInteractionIntimacy(), d.getTopics());
            try {
                applyTopicPoolEdit(event, event.getId(), d.getTopics());
            } catch (Exception ex) {
                log.error("批量编辑话题池同步失败, eventId={}", event.getId(), ex);
                throw new BusinessException("事件 " + event.getId() + " 话题池保存失败，本次批量编辑未完成，请重试");
            }
        }
    }

    /** 批量编辑的收集结果：待落库事件 + 各类后续副作用的事件 ID 集合。 */
    private static final class BatchEditPlan {
        final List<DispatchEvent> eventsToUpdate = new ArrayList<>();
        final Map<Long, List<DeviceInfoVO>> deviceBindingsByEvent = new LinkedHashMap<>();
        final List<Long> rebindEventIds = new ArrayList<>();
        final List<Long> immediateExecuteEventIds = new ArrayList<>();
        final List<Long> xxlJobUpdateEventIds = new ArrayList<>();
        /** 编辑后需要重置派发计划的事件（有序、去重）。 */
        final Set<Long> dispatchResetEventIds = new LinkedHashSet<>();
    }

    /** 按 id 批量查事件（不存在 / 已逻辑删除的不会出现在结果里）。 */
    private Map<String, DispatchEvent> loadEventsById(List<DispatchEventUpdateDTO> dtos) {
        Map<String, DispatchEvent> byId = new HashMap<>();
        List<String> requestedIds = dtos.stream()
                .map(DispatchEventUpdateDTO::getEventId)
                .filter(Objects::nonNull)
                .toList();
        if (CollUtil.isNotEmpty(requestedIds)) {
            List<DispatchEvent> existing = dispatchEventRepository.getService().list(
                    new LambdaQueryWrapper<DispatchEvent>().in(DispatchEvent::getId, requestedIds));
            for (DispatchEvent e : existing) {
                if (e.getId() != null) {
                    byId.putIfAbsent(String.valueOf(e.getId()), e);
                }
            }
        }
        return byId;
    }

    /** 逐个事件应用字段差异（时间 / 名称 / 脚本 / 设备数 / taskData / 赛道）并重算话题内容数量，同时收集后续副作用。 */
    private BatchEditPlan applyBatchFieldEdits(List<DispatchEventUpdateDTO> dtos, Map<String, DispatchEvent> eventMap) {
        BatchEditPlan plan = new BatchEditPlan();
        for (DispatchEventUpdateDTO d : dtos) {
            DispatchEvent event = eventMap.get(d.getEventId());
            if (event == null) {
                continue;   // 批量接口不新建事件（过滤阶段已保证存在）
            }
            DispatchEvent before = EventEditImpact.snapshot(event);
            EventEditPlanner.applyName(event, d);
            if (d.getStartTime() != null) {
                event.setStartTime(d.getStartTime());
                if (d.getStartTime().isBefore(LocalDateTime.now())
                        && event.getEventStatus() == ProjectEventStatusEnum.NOT_STARTED) {
                    plan.immediateExecuteEventIds.add(event.getId());   // 拖到已过去的时间 → 立即执行
                } else if (event.getJobId() != null) {
                    plan.xxlJobUpdateEventIds.add(event.getId());       // 同步更新 XXL-Job cron
                }
            }
            if (d.getEndTime() != null) {
                event.setEndTime(d.getEndTime());
            }
            if (StrUtil.isNotBlank(d.getProgramId())) {
                event.setProgramId(d.getProgramId());
            }
            if (d.getTotalDevices() != null) {
                event.setTotalDevices(d.getTotalDevices());
            }
            if (d.getTaskData() != null) {
                event.setTaskData(EventEditValidator.cleanTaskData(d.getTaskData(), null));
            }
            if (StrUtil.isNotBlank(d.getTrack())) {
                event.setTrack(d.getTrack());
            }
            recomputeQuantityOnEdit(event, d.getInteractionIntimacy(), d.getTopics(), d.getEntryRhythm(),
                    "batchUpdateEvent");
            plan.eventsToUpdate.add(event);
            if (d.getDevices() != null) {
                plan.deviceBindingsByEvent.put(event.getId(), d.getDevices());
                plan.rebindEventIds.add(event.getId());
            }
            if (EventEditImpact.requiresDispatchReset(before, event, d)) {
                plan.dispatchResetEventIds.add(event.getId());
            }
        }
        return plan;
    }

    /** 批量设备重绑：先按 eventId 批量删旧绑定，再逐事件写新绑定并更新行为策略 totalDevices。 */
    private void rebindBatchDevices(BatchEditPlan plan, Map<String, DispatchEvent> eventMap) {
        if (CollUtil.isEmpty(plan.rebindEventIds)) {
            return;
        }
        log.info("第十七个删除标记: 批量更新-清除旧设备绑定 eventIds={}", plan.rebindEventIds);
        dispatchEventDeviceRepository.getService().remove(
                new LambdaQueryWrapper<DispatchEventDevice>().in(DispatchEventDevice::getEventId, plan.rebindEventIds));
        for (Map.Entry<Long, List<DeviceInfoVO>> entry : plan.deviceBindingsByEvent.entrySet()) {
            Long eventId = entry.getKey();
            List<DeviceInfoVO> devices = entry.getValue();
            DispatchEvent event = eventMap.get(String.valueOf(eventId));
            if (event == null) continue;
            if (CollUtil.isNotEmpty(devices)) {
                saveEventDeviceBindings(eventId, event.getProjectId(), devices);
            }
            updateBehaviorStrategyTotalDevices(eventId, devices != null ? devices.size() : 0);
        }
    }

    /** 开始时间变更后同步更新各事件的 XXL-Job cron（单个失败只记日志）。 */
    private void updateBatchJobCrons(List<Long> eventIds, Map<String, DispatchEvent> eventMap) {
        for (Long eventId : eventIds) {
            DispatchEvent event = eventMap.get(String.valueOf(eventId));
            if (event == null || event.getJobId() == null) continue;
            try {
                eventSideEffects.updateJobCron(event.getJobId(), event.getEventName(), eventId, event.getStartTime());
                log.info("XXL-Job已更新, eventId={}, jobId={}", eventId, event.getJobId());
            } catch (Exception e) {
                log.warn("更新XXL-Job失败, eventId={}, jobId={}", eventId, event.getJobId(), e);
            }
        }
    }

    /** 拖到已过去时间的事件立即执行（仅项目执行中）。 */
    private void executeBatchImmediately(List<Long> eventIds, Map<String, DispatchEvent> eventMap) {
        for (Long eventId : eventIds) {
            DispatchEvent evt = eventMap.get(String.valueOf(eventId));
            if (evt == null || evt.getProjectId() == null) {
                continue;
            }
            DispatchProject evtProject = dispatchProjectRepository.getService().getById(evt.getProjectId());
            if (evtProject == null || !ProjectStatusEnum.EXECUTING.equals(evtProject.getProjectStatus())) {
                log.info("项目未处于执行中, 跳过立即执行, eventId={}", eventId);
                continue;
            }
            eventSideEffects.executeNow(eventId);
        }
    }

    @Override
    public List<DispatchEventVO> queryEventList(DispatchEventQueryDTO dto) {
        List<DispatchEvent> events = dispatchEventRepository.getService().list(
                new LambdaQueryWrapper<DispatchEvent>()
                        .eq(DispatchEvent::getProjectId, dto.getProjectId())
                        .orderByDesc(DispatchEvent::getCreateTime));
        if (CollUtil.isEmpty(events)) {
            return List.of();
        }
        EventVoAssembler assembler = new EventVoAssembler(loadEventListContext(events), this::sumTopicContentQuantity);
        Map<Long, String> activeRpa = loadActiveRpaJobIdByEvent(events.stream().map(DispatchEvent::getId).toList());
        Set<Long> fullScreenEvents = loadFullScreenEventIds(events.stream().map(DispatchEvent::getId).toList());
        List<DispatchEventVO> vos = new ArrayList<>(events.size());
        for (DispatchEvent e : events) {
            DispatchEventVO vo = assembler.toVo(e);
            vo.setRapTaskId(activeRpa.get(e.getId()));
            boolean fs = fullScreenEvents.contains(e.getId());
            vo.setScreenDominance(fs);
            vo.setScreenDominanceTopicId(fs ? readScreenDominanceTopicId(e.getId()) : null);
            vos.add(vo);
        }
        return vos;
    }

    /** 霸屏进行中的话题 id 记录（仅展示用，TTL 兜底）。 */
    static final String SCREEN_DOMINANCE_TOPIC_KEY_PREFIX = "dispatch:event:screen-dominance-topic:";

    /** 处于霸屏中的事件 ID：CONTENT_STRATEGY.isFullScreen = true（与 SyncTaskStatusListen.isScreenDominanceActive 同源）。 */
    private Set<Long> loadFullScreenEventIds(List<Long> eventIds) {
        Set<Long> out = new HashSet<>();
        try {
            List<EventStrategy> rows = eventStrategyRepository.getService().list(
                    new LambdaQueryWrapper<EventStrategy>()
                            .in(EventStrategy::getEventId, eventIds)
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.CONTENT_STRATEGY));
            if (rows != null) {
                for (EventStrategy st : rows) {
                    if (st != null && st.getEventId() != null && Boolean.TRUE.equals(st.getIsFullScreen())) {
                        out.add(st.getEventId());
                    }
                }
            }
        } catch (Exception e) {
            log.warn("批量查事件霸屏标记异常, 降级为非霸屏", e);
        }
        return out;
    }

    private String readScreenDominanceTopicId(Long eventId) {
        try {
            Object v = redisTemplate.opsForValue().get(SCREEN_DOMINANCE_TOPIC_KEY_PREFIX + eventId);
            return v == null ? null : String.valueOf(v);
        } catch (Exception e) {
            return null;
        }
    }

    /** 事件 → 最新一条未结束任务的 rpaJobId（一次批量查询）；前端暂停任务（/pauseTask）用。 */
    private Map<Long, String> loadActiveRpaJobIdByEvent(List<Long> eventIds) {
        Map<Long, String> out = new HashMap<>();
        if (CollUtil.isEmpty(eventIds)) {
            return out;
        }
        try {
            List<DispatchJobTask> tasks = dispatchJobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .select(DispatchJobTask::getEventId, DispatchJobTask::getRpaJobId)
                            .in(DispatchJobTask::getEventId, eventIds)
                            .in(DispatchJobTask::getTaskStatus, TaskStatusEnum.BE_EXECUTED,
                                    TaskStatusEnum.IN_EXECUTION, TaskStatusEnum.IN_QUEUE)
                            .isNotNull(DispatchJobTask::getRpaJobId)
                            .orderByDesc(DispatchJobTask::getTriggerTime));
            if (tasks != null) {
                for (DispatchJobTask t : tasks) {
                    if (t.getEventId() != null && StrUtil.isNotBlank(t.getRpaJobId())) {
                        out.putIfAbsent(t.getEventId(), t.getRpaJobId());
                    }
                }
            }
        } catch (Exception e) {
            log.warn("批量查事件 rpaJobId 异常, 降级 rapTaskId=null", e);
        }
        return out;
    }

    /** 事件列表装配所需的全部批量查询（程序表单 / 策略 / 话题主键 / 设备绑定 / 账号名 / 任务计数）。 */
    private EventVoAssembler.Context loadEventListContext(List<DispatchEvent> events) {
        List<Long> eventIds = events.stream().map(DispatchEvent::getId).toList();

        Map<String, String> programAppIdMap = new HashMap<>();
        Map<String, String> programNameMap = new HashMap<>();
        Map<String, MobileTaskCategory> programCategoryMap = new HashMap<>();
        loadProgramForms(events, programAppIdMap, programNameMap, programCategoryMap);

        Map<Long, Map<String, Object>> behaviorMap = new HashMap<>();
        Map<Long, Map<String, Object>> contentMap = new HashMap<>();
        Map<Long, Map<String, Object>> riskMap = new HashMap<>();
        groupStrategiesByType(eventIds, behaviorMap, contentMap, riskMap);

        List<DispatchEventDevice> allBindings = dispatchEventDeviceRepository.getService().list(
                new LambdaQueryWrapper<DispatchEventDevice>().in(DispatchEventDevice::getEventId, eventIds));
        Map<Long, List<DispatchEventDevice>> deviceMap = allBindings.stream()
                .collect(Collectors.groupingBy(DispatchEventDevice::getEventId));

        List<DispatchJobTask> allTasks = dispatchJobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>().in(DispatchJobTask::getEventId, eventIds));
        // 统计口径：排除「-离场」任务；失败 = FAIL/CANCEL/TIMEOUT（对齐 SyncTaskStatusListen#toTaskStatusEnum）
        Map<Long, Long> executedMap = countTasksByEvent(allTasks, t -> true);
        Map<Long, Long> successCountMap = countTasksByEvent(allTasks, t -> TaskStatusEnum.SUCCESS.equals(t.getTaskStatus()));
        Map<Long, Long> failureCountMap = countTasksByEvent(allTasks, t -> TaskStatusEnum.FAIL.equals(t.getTaskStatus())
                || TaskStatusEnum.CANCEL.equals(t.getTaskStatus())
                || TaskStatusEnum.TIMEOUT.equals(t.getTaskStatus()));

        return new EventVoAssembler.Context(programAppIdMap, programNameMap, programCategoryMap,
                behaviorMap, contentMap, riskMap, loadTopicBizIdToPk(eventIds), deviceMap,
                loadDeviceAccountNames(allBindings), executedMap, successCountMap, failureCountMap);
    }

    /** 通过 programId 批量查 DynamicForm，取 appId / 程序名 / 任务类别。 */
    private void loadProgramForms(List<DispatchEvent> events, Map<String, String> appIdMap,
                                  Map<String, String> nameMap, Map<String, MobileTaskCategory> categoryMap) {
        List<String> programIds = events.stream()
                .map(DispatchEvent::getProgramId)
                .filter(StrUtil::isNotBlank)
                .distinct()
                .toList();
        if (CollUtil.isEmpty(programIds)) {
            return;
        }
        List<DynamicForm> forms = dynamicFormService.list(
                new LambdaQueryWrapper<DynamicForm>()
                        .in(DynamicForm::getId, programIds)
                        .isNotNull(DynamicForm::getApplicationManagementId));
        for (DynamicForm form : forms) {
            String formId = String.valueOf(form.getId());
            appIdMap.put(formId, form.getApplicationManagementId());
            nameMap.put(formId, form.getProgramName());
            if (form.getProgramCategory() != null) {
                categoryMap.put(formId, form.getProgramCategory());
            }
        }
    }

    /** 批量查策略并按类型分到三个 eventId → content 映射。 */
    private void groupStrategiesByType(List<Long> eventIds, Map<Long, Map<String, Object>> behaviorMap,
                                       Map<Long, Map<String, Object>> contentMap,
                                       Map<Long, Map<String, Object>> riskMap) {
        List<EventStrategy> strategies = eventStrategyRepository.list(
                new LambdaQueryWrapper<EventStrategy>().in(EventStrategy::getEventId, eventIds));
        for (EventStrategy es : strategies) {
            if (es.getStrategyType() == EventStrategyEnum.BEHAVIOR_STRATEGY) {
                behaviorMap.put(es.getEventId(), es.getContent());
            } else if (es.getStrategyType() == EventStrategyEnum.CONTENT_STRATEGY) {
                contentMap.put(es.getEventId(), es.getContent());
            } else if (es.getStrategyType() == EventStrategyEnum.RISK_STRATEGY) {
                riskMap.put(es.getEventId(), es.getContent());
            }
        }
    }

    /** 新表话题主键索引：{@code eventId:业务 topicId → social_dispatch_topic.id}，供把 topics[].id 覆盖为主键。 */
    private Map<String, Long> loadTopicBizIdToPk(List<Long> eventIds) {
        Map<String, Long> topicBizIdToPk = new HashMap<>();
        List<DispatchTopic> topicsAcrossEvents = dispatchTopicRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopic>().in(DispatchTopic::getEventId, eventIds));
        if (CollUtil.isNotEmpty(topicsAcrossEvents)) {
            for (DispatchTopic t : topicsAcrossEvents) {
                topicBizIdToPk.put(String.valueOf(t.getEventId()) + ":" + t.getTopicId(), t.getId());
            }
            log.debug("queryEventList: 新表话题命中数={}, events={}", topicsAcrossEvents.size(), eventIds.size());
        } else {
            log.warn("queryEventList: 新表 social_dispatch_topic 无数据, eventIds={}（请确认已运行迁移 DDL）", eventIds);
        }
        return topicBizIdToPk;
    }

    /** 设备 → 账号名（同设备多账号取第一个）。 */
    private Map<String, String> loadDeviceAccountNames(List<DispatchEventDevice> allBindings) {
        List<String> allDeviceIds = allBindings.stream()
                .map(d -> String.valueOf(d.getDeviceId()))
                .filter(d -> !"null".equals(d))
                .distinct()
                .toList();
        Map<String, String> deviceAccountMap = new HashMap<>();
        if (CollUtil.isNotEmpty(allDeviceIds)) {
            List<Account> accounts = accountRepository.list(
                    new LambdaQueryWrapper<Account>()
                            .in(Account::getDeviceId, allDeviceIds)
                            .isNotNull(Account::getAppAccount));
            for (Account acc : accounts) {
                deviceAccountMap.putIfAbsent(acc.getDeviceId(), acc.getAppAccount());
            }
        }
        return deviceAccountMap;
    }

    /** 按事件统计任务数（排除「-离场」任务）。 */
    private static Map<Long, Long> countTasksByEvent(List<DispatchJobTask> tasks,
                                                     java.util.function.Predicate<DispatchJobTask> filter) {
        return tasks.stream()
                .filter(t -> t.getTaskName() == null || !t.getTaskName().endsWith(DispatchConstants.EXIT_TASK_NAME_SUFFIX))
                .filter(filter)
                .collect(Collectors.groupingBy(DispatchJobTask::getEventId, Collectors.counting()));
    }

    /**
     * 撤回最近一次操作：弹出 undo 栈顶快照并应用；应用前先抓取「当前状态」作为反向快照压入 redo 栈。
     * <ul>
     *     <li>快照里的事件仍存在（编辑后的事件）→ 就地恢复配置（不新建事件，避免重复），策略 / 设备绑定 / 话题表整体回滚；</li>
     *     <li>事件已不存在（删除 / 一键清空）→ 重建事件并建 Job（NOT_STARTED：项目 EXECUTING 则按 startTime 创建并启动，否则 stop 状态待 start）；</li>
     *     <li>旧格式快照（无话题表数据 / 无 eventsMap 的 batch=true）仍可读，缺失的子表保持不动；</li>
     *     <li>失败时快照放回栈顶（不丢）。</li>
     * </ul>
     */
    @Override
    public boolean revokeEvent(String projectId) {
        String json = dispatchCacheRepository.popUndo(projectId);
        if (json == null) {
            return false;
        }
        try {
            Map<String, Object> inverse = applySnapshot(projectId, json);
            if (inverse != null) {
                dispatchCacheRepository.pushRedo(projectId, objectMapper.writeValueAsString(inverse));
            }
            return true;
        } catch (Exception e) {
            log.error("撤回事件失败", e);
            dispatchCacheRepository.pushUndo(projectId, json);
            throw new BusinessException("撤回事件失败");
        }
    }

    /**
     * 重做：弹出 redo 栈顶并应用，反向快照压回 undo 栈（不清 redo 的其余项）。
     * 失败时 redo 项放回、undo 栈不动。
     */
    @Override
    public boolean redoEvent(String projectId) {
        String json = dispatchCacheRepository.popRedo(projectId);
        if (json == null) {
            return false;
        }
        try {
            Map<String, Object> inverse = applySnapshot(projectId, json);
            if (inverse != null) {
                dispatchCacheRepository.pushUndo(projectId, objectMapper.writeValueAsString(inverse));
            }
            return true;
        } catch (Exception e) {
            log.error("重做事件失败", e);
            dispatchCacheRepository.pushRedo(projectId, json);
            throw new BusinessException("重做事件失败");
        }
    }

    /**
     * 应用一个快照（撤销 / 重做共用）并返回其反向快照（应用前抓取的现状 + 需要删除的新建事件 id）。
     * 反向快照格式 = 普通快照（batch=false + eventsMap）+ 可选 deleteEventIds。
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> applySnapshot(String projectId, String json) throws Exception {
        Map<String, Object> wrapper = objectMapper.readValue(json, Map.class);
        Map<String, Map<String, Object>> entries = normalizeSnapshotEntries(wrapper);
        List<Object> deleteIds = wrapper.get("deleteEventIds") instanceof List<?> l ? (List<Object>) l : List.of();

        Map<String, Object> inverseEntries = new LinkedHashMap<>();
        List<Long> inverseDelete = new ArrayList<>();

        // 1) 先清理需要删除的事件（抓取现状作为反向快照，供再次恢复）
        for (Object idObj : deleteIds) {
            Long id = parseLongSilent(String.valueOf(idObj));
            DispatchEvent cur = id == null ? null : dispatchEventRepository.getService().getById(id);
            if (cur == null) {
                continue;
            }
            inverseEntries.put(String.valueOf(cur.getId()), eventSideEffects.captureEntry(cur));
            deleteEventFully(cur, "撤销/重做");
        }

        // 2) 恢复 / 重建
        if (entries.isEmpty() && deleteIds.isEmpty()) {
            log.warn("撤回快照中无事件数据, projectId={}", projectId);
            return null;
        }
        for (Map.Entry<String, Map<String, Object>> en : entries.entrySet()) {
            Map<String, Object> snap = en.getValue();
            DispatchEvent src = objectMapper.readValue((String) snap.get("eventData"), DispatchEvent.class);
            DispatchEvent current = src.getId() == null ? null : dispatchEventRepository.getService().getById(src.getId());
            if (current != null) {
                inverseEntries.put(String.valueOf(current.getId()), eventSideEffects.captureEntry(current));
                restoreEventInPlace(current, src, snap);
            } else {
                DispatchEvent created = recreateEventFromSnapshot(src, snap);
                inverseDelete.add(created.getId());
            }
        }
        eventSideEffects.publishProjectChanged(projectId);

        if (inverseEntries.isEmpty() && inverseDelete.isEmpty()) {
            return null;
        }
        Map<String, Object> inverse = new LinkedHashMap<>();
        inverse.put("batch", false);
        inverse.put("eventsMap", inverseEntries);
        if (!inverseDelete.isEmpty()) {
            inverse.put("deleteEventIds", inverseDelete);
        }
        return inverse;
    }

    /** 兼容旧格式：batch=true（eventsData + strategiesMapData + deviceBindingsMapData）转成统一条目；新旧 batch=false 直接取 eventsMap。 */
    @SuppressWarnings("unchecked")
    private Map<String, Map<String, Object>> normalizeSnapshotEntries(Map<String, Object> wrapper) throws Exception {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        if (Boolean.TRUE.equals(wrapper.get("batch"))) {
            String eventsData = (String) wrapper.get("eventsData");
            if (StrUtil.isBlank(eventsData)) {
                return out;
            }
            List<Map<String, Object>> events = objectMapper.readValue(eventsData, List.class);
            Map<String, Object> strategiesMap = readTreeMap((String) wrapper.get("strategiesMapData"));
            Map<String, Object> bindingsMap = readTreeMap((String) wrapper.get("deviceBindingsMapData"));
            for (Map<String, Object> ev : events) {
                String id = String.valueOf(ev.get("id"));
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("eventId", ev.get("id"));
                entry.put("eventData", objectMapper.writeValueAsString(ev));
                if (strategiesMap.get(id) != null) {
                    entry.put("strategiesData", objectMapper.writeValueAsString(strategiesMap.get(id)));
                }
                if (bindingsMap.get(id) != null) {
                    entry.put("deviceBindingsData", objectMapper.writeValueAsString(bindingsMap.get(id)));
                }
                out.put(id, entry);
            }
            return out;
        }
        Object eventsMap = wrapper.get("eventsMap");
        if (eventsMap instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (e.getValue() instanceof Map<?, ?> v) {
                    out.put(String.valueOf(e.getKey()), (Map<String, Object>) v);
                }
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> readTreeMap(String json) throws Exception {
        return StrUtil.isBlank(json) ? new HashMap<>() : objectMapper.readValue(json, Map.class);
    }

    private <T> List<T> readSnapshotList(Map<String, Object> snap, String key, Class<T> type) throws Exception {
        String data = (String) snap.get(key);
        if (StrUtil.isBlank(data)) {
            return null;
        }
        return objectMapper.readValue(data, objectMapper.getTypeFactory().constructCollectionType(List.class, type));
    }

    private static void resetForInsert(cn.callfans.commons.core.domain.BaseProfile bean) {
        bean.setDeleted(false);
        bean.setVersion(0);
        bean.setCreateTime(LocalDateTime.now());
        bean.setUpdateTime(LocalDateTime.now());
    }

    /**
     * 就地恢复：事件仍存在（编辑后的状态）→ 只回滚配置字段（名称/时间/脚本/taskData/轨道/设备数/话题数量），
     * 保留运行时字段（状态 / jobId / failReason）；策略、设备绑定、话题表按快照整体替换（旧格式快照缺失的子表不动）。
     */
    private void restoreEventInPlace(DispatchEvent current, DispatchEvent src, Map<String, Object> snap) throws Exception {
        Long eventId = current.getId();
        current.setEventName(src.getEventName());
        current.setEventTitle(src.getEventTitle());
        LocalDateTime oldStart = current.getStartTime();
        current.setStartTime(src.getStartTime());
        current.setEndTime(src.getEndTime());
        current.setProgramId(src.getProgramId());
        current.setTaskData(src.getTaskData());
        current.setTrack(src.getTrack());
        current.setTotalDevices(src.getTotalDevices());
        current.setTopicContentQuantity(src.getTopicContentQuantity());
        dispatchEventRepository.getService().updateById(current);

        List<EventStrategy> strategies = readSnapshotList(snap, "strategiesData", EventStrategy.class);
        if (strategies != null) {
            eventStrategyRepository.getService().remove(
                    new LambdaQueryWrapper<EventStrategy>().eq(EventStrategy::getEventId, eventId));
            if (!strategies.isEmpty()) {
                for (EventStrategy s : strategies) {
                    s.setId(null);
                    resetForInsert(s);
                    s.setEventId(eventId);
                }
                eventStrategyRepository.getService().saveBatch(strategies);
            }
        }
        List<DispatchEventDevice> bindings = readSnapshotList(snap, "deviceBindingsData", DispatchEventDevice.class);
        if (bindings != null) {
            dispatchEventDeviceRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchEventDevice>().eq(DispatchEventDevice::getEventId, eventId));
            if (!bindings.isEmpty()) {
                for (DispatchEventDevice b : bindings) {
                    b.setId(null);
                    resetForInsert(b);
                    b.setEventId(eventId);
                }
                dispatchEventDeviceRepository.getService().saveBatch(bindings);
            }
        }
        restoreTopicTables(eventId, snap);

        // Job：未开始事件开始时间变了 → 更新 cron；没有 Job → 重建
        if (ProjectEventStatusEnum.NOT_STARTED == current.getEventStatus() && current.getStartTime() != null) {
            if (current.getJobId() != null) {
                if (!current.getStartTime().equals(oldStart)) {
                    try {
                        eventSideEffects.updateJobCron(current.getJobId(), current.getEventName(),
                                current.getId(), current.getStartTime());
                    } catch (Exception e) {
                        log.warn("撤回: 更新Job cron失败, eventId={}", current.getId(), e);
                    }
                }
            } else {
                rebuildJobForRestoredEvent(current);
            }
        }
        eventSideEffects.resetDispatchPlanIfRegistered(eventId);
        log.info("事件已就地恢复, eventId={}", eventId);
    }

    /** 事件已被删除：按快照重建事件 / 策略 / 设备绑定 / 话题表，并为 NOT_STARTED 事件重建 Job。 */
    private DispatchEvent recreateEventFromSnapshot(DispatchEvent src, Map<String, Object> snap) throws Exception {
        DispatchEvent newEvent = buildNewEvent(src);
        dispatchEventRepository.getService().save(newEvent);
        Long newId = newEvent.getId();

        List<EventStrategy> strategies = readSnapshotList(snap, "strategiesData", EventStrategy.class);
        if (CollUtil.isNotEmpty(strategies)) {
            for (EventStrategy s : strategies) {
                s.setId(null);
                resetForInsert(s);
                s.setEventId(newId);
            }
            eventStrategyRepository.getService().saveBatch(strategies);
        }
        List<DispatchEventDevice> bindings = readSnapshotList(snap, "deviceBindingsData", DispatchEventDevice.class);
        if (CollUtil.isNotEmpty(bindings)) {
            for (DispatchEventDevice b : bindings) {
                b.setId(null);
                resetForInsert(b);
                b.setEventId(newId);
            }
            dispatchEventDeviceRepository.getService().saveBatch(bindings);
        }
        restoreTopicTables(newId, snap);
        rebuildJobForRestoredEvent(newEvent);
        log.info("事件已按快照重建, oldEventId={}, newEventId={}", src.getId(), newId);
        return newEvent;
    }

    /** 话题表恢复：快照含 topicsData 才处理（旧格式不动）；先清后建，话题设备关联按旧主键映射到新主键。 */
    private void restoreTopicTables(Long eventId, Map<String, Object> snap) throws Exception {
        List<DispatchTopic> topics = readSnapshotList(snap, "topicsData", DispatchTopic.class);
        if (topics == null) {
            return;
        }
        List<DispatchTopicDevice> topicDevices = readSnapshotList(snap, "topicDevicesData", DispatchTopicDevice.class);
        removeTopicRowsByEventIds(List.of(eventId));
        Map<Long, Long> pkMap = new HashMap<>();
        for (DispatchTopic t : topics) {
            Long oldPk = t.getId();
            t.setId(null);
            resetForInsert(t);
            t.setEventId(eventId);
            dispatchTopicRepository.getService().save(t);
            if (oldPk != null) {
                pkMap.put(oldPk, t.getId());
            }
        }
        if (CollUtil.isNotEmpty(topicDevices)) {
            for (DispatchTopicDevice d : topicDevices) {
                d.setTopicPkId(pkMap.getOrDefault(d.getTopicPkId(), d.getTopicPkId()));
                d.setId(null);
                resetForInsert(d);
                d.setEventId(eventId);
            }
            dispatchTopicDeviceRepository.getService().saveBatch(topicDevices);
        }
    }

    /**
     * 为恢复的 NOT_STARTED 事件新建 Job：项目 EXECUTING → 按 startTime 创建并启动；否则 stop 状态（项目 start 时启动）。
     * 失败只记日志（start 时 startPendingEventJobs 会按 startTime 重建）。
     */
    private void rebuildJobForRestoredEvent(DispatchEvent event) {
        if (event.getEventStatus() != ProjectEventStatusEnum.NOT_STARTED || event.getStartTime() == null) {
            return;
        }
        try {
            DispatchProject project = event.getProjectId() == null ? null
                    : dispatchProjectRepository.getService().getById(event.getProjectId());
            boolean executing = project != null && ProjectStatusEnum.EXECUTING == project.getProjectStatus();
            eventSideEffects.registerJob(event, event.getEventName(), event.getStartTime(), executing);
        } catch (Exception e) {
            log.error("恢复事件重建XXL-Job失败, eventId={}", event.getId(), e);
        }
    }

    /** 撤销/重做用：完整删除一个事件（收尾 + 事件 + 策略 + 设备绑定 + 话题表），不写撤销快照。 */
    private void deleteEventFully(DispatchEvent event, String reason) {
        cleanupEventBeforeDelete(event, reason);
        dispatchEventRepository.getService().removeById(event);
        eventStrategyRepository.getService().remove(
                new LambdaQueryWrapper<EventStrategy>().eq(EventStrategy::getEventId, event.getId()));
        dispatchEventDeviceRepository.getService().remove(
                new LambdaQueryWrapper<DispatchEventDevice>().eq(DispatchEventDevice::getEventId, event.getId()));
        removeTopicRowsByEventIds(List.of(event.getId()));
    }

    private DispatchEvent buildNewEvent(DispatchEvent source) {
        DispatchEvent ne = new DispatchEvent();
        ne.setProjectId(source.getProjectId());
        ne.setEventName(source.getEventName());
        ne.setEventStatus(source.getEventStatus());
        ne.setEventTitle(source.getEventTitle());
        ne.setStartTime(source.getStartTime());
        ne.setEndTime(source.getEndTime());
        ne.setProgramId(source.getProgramId());
        ne.setTrack(source.getTrack());
        ne.setTriggerType(source.getTriggerType());
        ne.setTotalDevices(source.getTotalDevices());
        // ★ 移除 tagId 字段：与 addEvent 一致
        if (source.getTaskData() != null) {
            Map<String, Object> cleanTaskData = new HashMap<>(source.getTaskData());
            cleanTaskData.remove("tagId");
            ne.setTaskData(cleanTaskData);
        }
        ne.setJobId(null);
        return ne;
    }

    private void recreateXxlJob(DispatchEvent event, LocalDateTime cronTime) {
        if (cronTime == null) return;
        try {
            JobInfo jobInfo = eventSideEffects.buildCronJob(event.getEventName(), event.getId(), cronTime, null);
            ReturnT<String> result = callfansJobService.add(jobInfo);
            if (result.getCode() == ReturnT.SUCCESS_CODE) {
                int newJobId = Integer.parseInt(result.getContent());
                dispatchEventRepository.getService().update(
                        new LambdaUpdateWrapper<DispatchEvent>()
                                .eq(DispatchEvent::getId, event.getId())
                                .set(DispatchEvent::getJobId, newJobId));
                callfansJobService.start(newJobId);
            }
        } catch (Exception e) {
            log.error("重建XXL-Job失败, eventId={}", event.getId(), e);
        }
    }

    @Override
    public ProjectTimeVO queryProjectTime(String projectId) {
        DispatchProject project = dispatchProjectRepository.getById(projectId);
        if (ObjectUtil.isEmpty(project)) {
            throw new BusinessException("项目不存在");
        }

        long totalExecutedSeconds = project.getExecutedSeconds() != null ? project.getExecutedSeconds() : 0L;
        LocalDateTime since = dispatchCacheRepository.getLastActive(project.getId());
        if (since != null) {
            long sessionSeconds = Duration.between(since, LocalDateTime.now()).getSeconds();
            totalExecutedSeconds += Math.max(sessionSeconds, 0);
        }

        double executedHours = totalExecutedSeconds / 3600.0;

        long remainingMinutes = 0;
        if (project.getEndTime() != null) {
            if (ProjectStatusEnum.FINISHED == project.getProjectStatus()) {
                remainingMinutes = 0;
            } else if (LocalDateTime.now().isAfter(project.getEndTime())) {
                remainingMinutes = 0;
            } else {
                remainingMinutes = Duration.between(LocalDateTime.now(), project.getEndTime()).toMinutes();
            }
        }

        ProjectTimeVO vo = new ProjectTimeVO();
        vo.setProjectId(String.valueOf(project.getId()));
        vo.setProjectName(project.getProjectName());
        vo.setStartTime(project.getStartTime());
        vo.setEndTime(project.getEndTime());
        vo.setProjectStatus(project.getProjectStatus() != null ? project.getProjectStatus().name() : null);
        vo.setExecutedHours(Math.round(executedHours * 100.0) / 100.0);
        vo.setRemainingMinutes(remainingMinutes);
        return vo;
    }

    /**
     * 项目开始
     *
     * @param projectId 项目ID
     */
    @Override
    public void start(String projectId) {
        DispatchProject project = dispatchProjectRepository.getById(projectId);
        if (ObjectUtil.isNotEmpty(project)) {
            // B14 状态守卫：仅 CONFIGURING 允许开始；EXECUTING 重复调用幂等返回（不重复入场 / 线索 Job / 重置开始时间）
            ProjectStatusEnum curStatus = project.getProjectStatus();
            if (ProjectStatusEnum.EXECUTING == curStatus) {
                log.info("项目已在执行中, start 幂等返回, projectId={}", projectId);
                return;
            }
            if (ProjectStatusEnum.PAUSED == curStatus) {
                throw new BusinessException(I18nUtils.getMessage("dispatch.project.start.paused.use.continue"));
            }
            if (ProjectStatusEnum.FINISHED == curStatus) {
                throw new BusinessException(I18nUtils.getMessage("dispatch.project.start.finished"));
            }
            // 直播间专属能力（目标链接校验 / 水位监控 / 入场脚本 / 线索转化）仅直播间运营业务启用，
            // 口碑维护等其他业务不参与上述逻辑
            boolean liveRoomLike = project.getBusiness() != null && project.getBusiness().isLiveRoomLike();
            if (liveRoomLike && StrUtil.isBlank(project.getTargetUrl())) {
                throw new BusinessException(I18nUtils.getMessage("dispatch.project.target.url.required"));
            }
            project.setProjectStatus(ProjectStatusEnum.EXECUTING);
            project.setExecutionStartTime(LocalDateTime.now());
            if (project.getExecutedSeconds() == null) {
                project.setExecutedSeconds(0L);
            }

            // 用户提前点击"开始"（当前时间早于设定的开始时间）：把开始时间拉到当前时间
            if (project.getStartTime() != null
                    && LocalDateTime.now().isBefore(project.getStartTime())) {
                project.setStartTime(LocalDateTime.now());
            }

            dispatchProjectRepository.getService().updateById(project);
            dispatchCacheRepository.setLastActive(project.getId(), LocalDateTime.now());
            if (liveRoomLike) {
                waterLevelTaskManager.startMonitoring(project.getId());

                // 项目开始：立即触发一次直播间入场脚本（不校验水位时间戳，直接派单）
                liveRoomViewerMonitorJob.triggerImmediately(project.getId());

                // 项目开始：注册并启动直播线索转化 XXL-Job（每项目独立）
                clueConvertJobLifecycleManager.startClueJob(project.getId());
            }

            // 项目开始：范围内未执行的事件开启Job任务
            startPendingEventJobs(projectId);
        }
    }

    /**
     * 项目开始时，将时间范围内且未执行（NOT_STARTED）的事件的Job启动。
     * 已在 addEvent 时创建但被 stop 的 Job 直接启动；无 Job 的按事件开始时间重建。
     * <p>
     * 注意：开始时间在未来的事件同样要启动 Job。addEvent 创建事件时项目尚未开始，
     * Job 会被 stop；若此处跳过未来事件，Job 将一直处于停止状态，到点不会触发，
     * 表现为「项目已在执行中，但事件到点不执行、状态不更新」。
     */
    private void startPendingEventJobs(String projectId) {
        LocalDateTime now = LocalDateTime.now();
        List<DispatchEvent> pendingEvents = dispatchEventRepository.list(
                new LambdaQueryWrapper<DispatchEvent>()
                        .eq(DispatchEvent::getProjectId, projectId)
                        .eq(DispatchEvent::getEventStatus, ProjectEventStatusEnum.NOT_STARTED));
        if (CollUtil.isEmpty(pendingEvents)) {
            return;
        }
        for (DispatchEvent event : pendingEvents) {
            if (event.getStartTime() == null) {
                continue;
            }
            // 已过结束时间的事件无法再执行
            if (event.getEndTime() != null && event.getEndTime().isBefore(now)) {
                log.warn("项目开始跳过已过期事件, eventId={}, endTime={}", event.getId(), event.getEndTime());
                continue;
            }
            // B1：开始时间在未来的事件也要启动 Job（CONFIGURING 期间新增的事件 Job 以 stop 状态创建），到点由 cron 触发；
            // 开始时间已到的维持原行为（启动 Job / 无 Job 则重建）。
            try {
                if (event.getJobId() != null) {
                    callfansJobService.start(event.getJobId());
                    log.info("项目开始，未执行事件Job已启动: projectId={}, eventId={}, jobId={}, startTime={}",
                            projectId, event.getId(), event.getJobId(), event.getStartTime());
                } else {
                    recreateXxlJob(event, event.getStartTime());
                    log.info("项目开始，未执行事件新建Job: projectId={}, eventId={}, startTime={}",
                            projectId, event.getId(), event.getStartTime());
                }
                // 开始时间已到但状态仍为未开始：cron 的触发时点已过（cron 无年份段，下次命中要等一年），
                // 直接补执行一次，避免事件永远停留在未开始
                if (!event.getStartTime().isAfter(now)) {
                    DispatchEvent latest = dispatchEventRepository.getById(event.getId());
                    if (latest != null && latest.getEventStatus() == ProjectEventStatusEnum.NOT_STARTED) {
                        eventExecutionService.executeEvent(event.getId(), EventTypeEnum.EVENT);
                        log.info("项目开始，补执行已到开始时间未执行事件: projectId={}, eventId={}, startTime={}",
                                projectId, event.getId(), event.getStartTime());
                    }
                }
            } catch (Exception e) {
                log.error("项目开始启动事件Job异常, projectId={}, eventId={}", projectId, event.getId(), e);
            }
        }
    }

    /**
     * 事件暂停：停止事件下正在执行的任务，暂停XXL-Job调度
     * <p>
     * <b>实际语义与限制（B13）</b>：这不是「冻结 / 原地挂起」。RPA 侧没有挂起能力，暂停 = 取消：
     * 该事件下未结束的任务被 CANCEL 并向 RPA 发取消，手机回到桌面（设备被释放回 IDLE，失败次数达阈值的置 EXCEPTION），
     * 直播间内的设备会按事件离场脚本退出；事件状态置 PAUSED。已取消的任务<b>不会</b>从中断点续跑——
     * 「继续」（{@link #continueEvent}）= 重新建 Job 并重新派发剩余设备，是重新开始而不是恢复。
     *
     * @param eventId 事件ID
     */
    @Override
    public void stopEvent(String eventId) {
        DispatchEvent event = dispatchEventRepository.getById(eventId);
        if (event == null) {
            log.warn("事件不存在, eventId={}", eventId);
            return;
        }

        // 非未开始/执行中的事件无需处理任务和job
        if (ProjectEventStatusEnum.NOT_STARTED != event.getEventStatus()
                && ProjectEventStatusEnum.STARTED != event.getEventStatus()) {
            log.info("事件状态无需暂停处理, eventId={}, status={}", eventId, event.getEventStatus());
            return;
        }

        event.setEventStatus(ProjectEventStatusEnum.PAUSED);
        dispatchEventRepository.getService().updateById(event);

        // 收尾链路（评论记录/任务/RPA/XXL-Job/设备/缓存/离场）与 TerminationEvent、删除、清空共用
        shutdownEventExecution(event, "事件暂停");

        log.info("事件暂停完成: eventId={}", eventId);

        eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(event.getProjectId()), event.getId()));
    }

    /**
     * 事件继续：恢复事件下任务的XXL-Job调度，判断是否过期
     *
     * @param eventId 事件ID
     */
    @Override
    public void continueEvent(String eventId) {
        DispatchEvent event = dispatchEventRepository.getById(eventId);
        if (event == null) {
            log.warn("事件不存在, eventId={}", eventId);
            return;
        }

        // 仅暂停中的事件可继续。R13：其它状态（如已终止 CANCELLED）不再静默 return，改抛业务异常给出明确提示。
        if (ProjectEventStatusEnum.PAUSED != event.getEventStatus()) {
            log.info("事件状态不允许继续, eventId={}, status={}", eventId, event.getEventStatus());
            throw new BusinessException(I18nUtils.getMessage("dispatch.event.continue.status.invalid"));
        }

        // 判断是否过期
        if (event.getEndTime() != null && event.getEndTime().isBefore(LocalDateTime.now())) {
            log.warn("事件已过期，跳过启动调度, eventId={}, endTime={}", eventId, event.getEndTime());
            return;
        }

        // R14：开始时间仍在未来（未到点就被暂停的事件）→ 回置 NOT_STARTED，按原 startTime 恢复 Job，不立即执行
        //（executeEvent 会拒绝 startTime 在未来的事件；与 continueProjectAsync 的未到点处理一致）。
        if (event.getStartTime() != null && event.getStartTime().isAfter(LocalDateTime.now())) {
            event.setEventStatus(ProjectEventStatusEnum.NOT_STARTED);
            dispatchEventRepository.getService().updateById(event);
            restartFutureEventJob(event, String.valueOf(event.getProjectId()));
            log.info("事件继续: 未到点事件回置未开始并按原开始时间恢复Job, eventId={}, startTime={}", eventId, event.getStartTime());
            eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(event.getProjectId()), event.getId()));
            return;
        }

        event.setEventStatus(ProjectEventStatusEnum.STARTED);
        dispatchEventRepository.getService().updateById(event);

        // 移除旧XXL-Job（原cron基于事件startTime，已过期无法触发）
        if (event.getJobId() != null) {
            callfansJobService.remove(event.getJobId());
        }

        // 以当前时间新建XXL-Job（cron≈now，确保将来还能触发执行剩余设备）
        recreateXxlJob(event, LocalDateTime.now());

        // 直接触发执行剩余设备（确保立即执行，即使当前秒级cron已消耗）
        eventExecutionService.executeEvent(event.getId(), EventTypeEnum.EVENT);

        log.info("事件继续完成: eventId={}", eventId);

        eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(event.getProjectId()), event.getId()));
    }

    /**
     * 事件收尾公共链路（stopEvent / TerminationEvent / deleteEvent / clearEvent 共用，B5/B10）：
     * 评论派单记录刷 CANCEL → DispatchJobTask 非终态（含 IN_QUEUE）置 CANCEL → 停 XXL-Job →
     * SystemTask / SystemTaskLog 置 CANCEL → 批量取消 RPA → 设备经 DeviceStatusService 释放 →
     * 清事件设备 Redis 缓存 → 异步触发 LC 离场脚本。<b>不改事件状态、不删 Job</b>（由调用方决定）。
     *
     * @param reason 日志 / RPA 取消原因 / 离场触发原因
     */
    private void shutdownEventExecution(DispatchEvent event, String reason) {
        // 将该事件下所有 SEND/SENT 的评论派单记录刷成 CANCEL，避免评论派单后台表残留待发送/已发送状态
        dispatchCommentRecordStateService.flushEvent(event.getId(), CommentRecordStatusEnum.CANCEL);

        // ★ 与项目终止一致：维护任务状态 = 5步收尾（DispatchJobTask / SystemTask / SystemTaskLog → CANCEL + 批量 cancelRpa）
        //   之前用 for 循环逐条 updateById + 单条 cancelRpaJob，状态范围也只覆盖 IN_EXECUTION/BE_EXECUTED，
        //   漏掉 IN_QUEUE / TIMEOUT，且与项目终止路径模式不一致。这里统一改为：
        //     [1] DispatchJobTask → CANCEL（按 eventId 批量 SQL，覆盖 4 个非终态）
        //     [2] SystemTask → CANCEL（cancelSystemTaskByEvent 已存在）
        //     [3] SystemTaskLog → CANCEL（cancelSystemTaskLogByEvent 已存在）
        //     [4] rpaClient.cancelJob → 按 rpaJobId 限流批量取消（与 terminate 一致）

        // [1] DispatchJobTask → CANCEL（按 eventId 全量批处理 + 同时拿 rpaJobId 给 [4] 用）
        List<String> rpaJobIds = batchCancelDispatchJobTasksByEvent(event.getId());

        // 暂停XXL-Job调度
        if (event.getJobId() != null) {
            callfansJobService.stop(event.getJobId());
        }

        // [2][3] 同步维护 SystemTask / SystemTaskLog（非终态 → CANCEL）
        List<SystemTask> cancelledSystemTasks = cancelSystemTaskByEvent(event.getId());
        List<String> cancelledSystemTaskIds = cancelledSystemTasks.stream()
                .map(SystemTask::getId)
                .filter(Objects::nonNull)
                .toList();
        cancelSystemTaskLogByEvent(event.getId(), cancelledSystemTaskIds);

        // [4] rpaClient.cancelJob —— 按 rpaJobId 集合限流批量取消（fire-and-forget，与项目终止一致）
        if (CollUtil.isNotEmpty(rpaJobIds)) {
            try {
                Semaphore rpaPermits = new Semaphore(
                        Math.min(eventTaskShutdownHelper.getPermitUpperBound(), rpaJobIds.size()));
                eventTaskShutdownHelper.cancelRpaJobsByIdsThrottled(
                        rpaJobIds, rpaPermits, String.valueOf(event.getProjectId()), reason);
                log.info("事件暂停: 批量取消RPA已提交, eventId={}, rpaJobIds={}",
                        event.getId(), rpaJobIds.size());
            } catch (Exception ex) {
                log.warn("事件暂停: 批量取消RPA异常(不阻塞主流程), eventId={}", event.getId(), ex);
            }
        }

        // ★ 设备状态差异化调整（事件级）：
        //   事件暂停时，事件下被分配过任务的设备（之前 ACTIVE/QUEUE 状态）刚被标 CANCEL，
        //   需要按"该设备的 FAIL/TIMEOUT 任务数"重新判定：
        //     failCount >= 5 → EXCEPTION（坏机器标识，下次派单过滤）
        //     failCount <  5 → IDLE（释放回设备池）
        //   EXCEPTION / DISABLED 不动（保留坏机器标识）。
        //   与 pauseProject 区别：只处理事件下的设备（不污染其他事件正在用的 ACTIVE 设备）。
        adjustDevicesOnEventStop(event.getId(), event.getProjectId());

        // ★ 清理事件下设备的 Redis 一级/二级缓存，避免 continueEvent 时残留派发
        //   （参考 pauseProjectAsync#clearProjectTaskCachesFast；项目级会清掉整个项目，
        //   但事件级只能清事件下设备，避免污染其他事件正在用的设备缓存）。
        clearEventTaskCaches(event.getId(), event.getProjectId());

        // ★ P0 修复：事件级 LC 离场 —— 与项目终止（terminateProjectAsync 步骤④.5）保持对称。
        //   原 stopEvent 完全没有触发 LC 离场脚本，导致 SyncTaskStatusListen 的 cancel 回调
        //   未及时到达时，事件下设备"任务被取消"但"没退出直播间"。
        //   现在按以下顺序：
        //     1) 快照 rpaJobId 关联设备 → deviceIds 固化（不依赖 ACTIVE 状态）
        //     2) 等所有 rpaJobId 真终态（最长 30s 超时兜底，避免 RPA 不可达时阻塞）
        //     3) 用固化 deviceIds 调 executeScriptsBatch 发 LC 离场脚本
        //   与 terminate 同链路、triggerType=WATER_LEVEL 让 title 走 "projectName + -离场"。
        try {
            eventExecutionExecutor.execute(() -> {
                try {
                    List<String> rpaBoundedDeviceIds = riskControlExitSupport.snapshotRpaBoundedDeviceIdsByEvent(String.valueOf(event.getId()));
                    riskControlExitSupport.waitRunningRpaTasksToTerminalByEvent(String.valueOf(event.getId()), -1L, -1L);
                    riskControlExitSupport.triggerExitScriptByDeviceIds(event.getProjectId(), rpaBoundedDeviceIds, reason);
                } catch (Exception ex) {
                    log.error("事件暂停: 异步触发LC离场脚本异常, eventId={}", event.getId(), ex);
                }
            });
        } catch (Exception e) {
            log.warn("事件暂停: 提交LC离场脚本任务异常, eventId={}", event.getId(), e);
        }
    }

    /**
     * 事件终止：停止所有任务和job调度，状态设为已结束
     *
     * @param eventId 事件ID
     */
    @Override
    public void TerminationEvent(String eventId) {
        DispatchEvent event = dispatchEventRepository.getById(eventId);
        if (event == null) {
            log.warn("事件不存在, eventId={}", eventId);
            return;
        }

        // B10 状态守卫：已结束事件幂等返回，不改写终态
        if (isEventTerminal(event.getEventStatus())) {
            log.info("事件已是终态, 终止幂等返回, eventId={}, status={}", eventId, event.getEventStatus());
            return;
        }

        event.setEventStatus(ProjectEventStatusEnum.CANCELLED);
        dispatchEventRepository.getService().updateById(event);

        // 与 stopEvent 同一收尾链路：评论记录 CANCEL / 任务（含 IN_QUEUE）CANCEL / 停 Job / RPA 取消 / 设备释放 / 缓存 / 离场脚本
        shutdownEventExecution(event, "事件终止");
        eventSideEffects.cancelContentSchedule(event.getId());

        log.info("事件终止完成: eventId={}", eventId);

        eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(event.getProjectId()), event.getId()));
    }

    private static boolean isEventTerminal(ProjectEventStatusEnum status) {
        return ProjectEventStatusEnum.FINISHED == status
                || ProjectEventStatusEnum.CANCELLED == status
                || ProjectEventStatusEnum.FAILED == status;
    }

    /**
     * 紧急终止令牌 TTL：作为"已终止"标记，缓存层/任务扫描层可通过 GET 这个 key + setnx 实现幂等。
     * 同时用于本项目事件撤销栈、活跃时间键等。
     */
    private static final String TERMINATE_TOKEN_KEY = "dispatch:project:terminate:token:";
    /**
     * 紧急终止令牌默认保留 24 小时（足够后台清理全部跑完 + 兜底）
     */
    private static final Duration TERMINATE_TOKEN_TTL = Duration.ofHours(24);
    /**
     * 批量更新 / 分页大小（DB updateBatchById 单批过大会触发大事务，这里人工切分）
     */
    private static final int BATCH_SIZE = 500;
    /**
     * 紧急终止时 RPC（XXL-Job / RPA）异步并发上限（避免瞬时风暴）
     */
    private static final int TERMINATE_RPC_PERMITS = 50;
    /**
     * RPC 单条超时（毫秒）
     */
    private static final long TERMINATE_RPC_TIMEOUT_MS = 3_000L;
    // 注：TERMINATE_WAIT_RPA_MAX_MS / TERMINATE_WAIT_RPA_POLL_MS 已下沉到
    // RiskControlExitSupport，本类不再保留。

    /**
     * 项目紧急终止（高性能版）
     * <p>
     * 接口内部只做最少的工作（轻量同步段）：
     * <ol>
     *     <li>项目状态置为 FINISHED，累计已执行时间</li>
     *     <li>写入 {@code dispatch:project:terminate:token:{projectId}}（TTL 24h）作为终止标记，供异步清理幂等 & 任务扫描层主动跳过</li>
     *     <li>立即返回成功</li>
     * </ol>
     * <p>
     * 重清理工作（事件状态、DispatchJobTask、SystemTask、RPA / XXL-Job 调用、缓存清理、WS 推送、水位 / 入场监控停止）
     * 全部由 {@link #terminateProjectAsync(String, List)} 在 {@code eventExecutionExecutor} 中后台异步执行：
     * <ul>
     *     <li>DB 写入使用分页批处理，每批 {@value #BATCH_SIZE} 条，避免大事务</li>
     *     <li>RPC（XXL-Job.stop / RpaClient.cancelJob）使用信号量（{@value #TERMINATE_RPC_PERMITS}）限流，单条带 {@value #TERMINATE_RPC_TIMEOUT_MS}ms 超时；不再等待全部完成（fire-and-forget）</li>
     *     <li>Redis 缓存清理用 SCAN 替代 KEYS，避免阻塞 Redis 主线程</li>
     *     <li>WS 推送合并一次性 publish（{@link DispatchEventChangedEvent}），不再每事件一条</li>
     * </ul>
     * 这保证 500-5000 事件 / 200-1000 设备规模下，接口 P95 在百毫秒内完成。
     *
     * @param projectId 项目ID
     */
    @Override
    public void terminate(String projectId) {
        // ============ 同步段：只做最低限度的工作，保证接口秒返 ============
        // ★ 同步段异常必须外抛：LiveRoomOverCountdownJob 依赖"抛异常 = 终止失败 → 保留 key 下次重试"
        //   （先 terminate 再 DEL 顺序）。如果这里吞掉异常，Job 会误判成功然后 DEL key，导致
        //   项目状态未变 + key 已清 → 永远卡 EXECUTING。每个子步骤包独立 try-catch，
        //   收集第一个失败原因在最后统一抛出去。
        Exception syncFailure = null;
        DispatchProject project = null;
        try {
            project = dispatchProjectRepository.getById(projectId);
        } catch (Exception e) {
            log.error("紧急终止: 查询项目异常, projectId={}", projectId, e);
            syncFailure = e;
        }
        if (project != null) {
            // ★ 修复：拆开 accumulateExecutedTime 与 projectStatus 更新，并用条件 UPDATE 替代 updateById。
            //   BaseProfile.@Version 乐观锁 + ProjectAutoTerminateJob.persistRunningTime 也用 updateById，
            //   两个 Job 都是 @Scheduled(cron = "0 * * * * ?") 整点触发，getById 后可能被 persistRunningTime
            //   先 updateById(version+1) → terminate.updateById 带 WHERE version=旧值 影响 0 行。
            //   旧代码在 catch 块设置 syncFailure 但不 rethrow，后续会抛 RuntimeException → 异步段不执行。
            //   实际场景下更隐蔽：累积 executedSeconds 单独执行（带 version）、projectStatus 用条件 UPDATE（不带 version），
            //   即使 version 被其他 Job 改过，projectStatus 仍然能成功改成 FINISHED，
            //   不会再出现"任务离场都跑了但 projectStatus 没改"的诡异状态。
            try {
                accumulateExecutedTime(project);
                dispatchProjectRepository.getService().updateById(project);
            } catch (Exception e) {
                // executedSeconds 累积失败不影响终止主语义（最多丢失这一段运行时长）
                log.warn("紧急终止: 累积执行时间异常, projectId={}", projectId, e);
            }
            try {
                // ★ 修复：必须用 LambdaUpdateWrapper + getMapper().update(...)，不能用 LambdaUpdateChainWrapper。
                //   LambdaUpdateChainWrapper 的 getSqlSet() 方法（MP 3.5.5 LambdaUpdateChainWrapper.java:63）
                //   直接抛 MybatisPlusException("can not use this method for 'getSqlSet'")，
                //   MyBatis 在解析 BaseMapper.update 的 ${ew.sqlSet} OGNL 表达式时会触发该方法，
                //   导致整个 update 失败。LambdaUpdateChainWrapper 设计上只支持
                //   "LambdaUpdateChainWrapper.set(...).update()" 的链式调用，不能直接喂给 BaseMapper.update。
                //   改用 LambdaUpdateWrapper (实现 Wrapper<T>)，其 getSqlSet() 正常返回 SQL 片段，
                //   且 BaseMapper.update(wrapper) 不传 entity，@Version 乐观锁不参与比对
                //   (MP 乐观锁只在 update(entity, wrapper) 重载生效)，return int。
                int statusUpdated = dispatchProjectRepository.getMapper().update(
                        new LambdaUpdateWrapper<DispatchProject>()
                                .eq(DispatchProject::getId, projectId)
                                .set(DispatchProject::getProjectStatus, ProjectStatusEnum.FINISHED)
                                // R22：记录实际终止时间，水位图据此封顶（不再延伸到当前分钟）
                                .set(DispatchProject::getActualEndTime, LocalDateTime.now()));
                if (statusUpdated == 0) {
                    log.warn("紧急终止: 项目状态更新影响 0 行, projectId={}", projectId);
                }
            } catch (Exception e) {
                log.error("紧急终止: 更新项目状态异常, projectId={}", projectId, e);
                if (syncFailure == null) syncFailure = e;
            }
            // 将该项目下所有 SEND/SENT 的评论派单记录刷成 CANCEL
            // flushProject 内部已有 try-catch 返回 false 不抛，再包一层冗余兜底（防上游实现变化）
            try {
                dispatchCommentRecordStateService.flushProject(project.getId(), CommentRecordStatusEnum.CANCEL);
            } catch (Exception ex) {
                log.warn("紧急终止: 刷评论派单状态异常, projectId={}", projectId, ex);
                // 评论派单状态变更失败不影响主终止语义，记录但不中断
            }

            // ★ 设备 IDLE + DispatchJobTask CANCEL 全部走异步段（terminateProjectAsync 步骤 5 / 步骤 2）。
            //   同步段之前有这两段（20fcf0f9 / 6b9ec29d 两个 commit 加的），但实际跑下来发现
            //   同步段 idleUpdated 的设备数与异步段重试时的状态有时机错位（同步段在异步段
            //   "等 RPA 真终态"和"触发 LC 离场脚本"前就把设备 IDLE 了，导致离场脚本查不到
            //   ACTIVE 设备直接跳过），前端仍然看到"活动中"。
            //   现在改回异步段统一处理：步骤 2 先 DispatchJobTask CANCEL（前端立即看到 IDLE），
            //   步骤 4.5 走完 LC 离场脚本，最后步骤 5 设备 IDLE —— 顺序与原设计一致。
        }

        // ★ R5：离场设备快照必须在「取消任务 / resetProjectToIdle」之前、在同步段取。
        //   异步段才取时，设备可能已被 RPA 回调或 resetProjectToIdle 置 IDLE，快照为空 → 终止后不触发 LC 离场。
        List<String> exitDeviceSnapshot = null;
        if (project != null) {
            try {
                exitDeviceSnapshot = riskControlExitSupport.snapshotRpaBoundedDeviceIds(projectId);
                // R19：RC 入场成功的设备已释放回 IDLE（不在 ACTIVE 快照里）但仍在直播间，终止时一并离场
                if (rcReservedDeviceRegistry != null) {
                    Set<String> rcReserved = rcReservedDeviceRegistry.reservedIds(Long.valueOf(projectId));
                    if (!rcReserved.isEmpty()) {
                        Set<String> merged = new LinkedHashSet<>(exitDeviceSnapshot != null ? exitDeviceSnapshot : List.of());
                        merged.addAll(rcReserved);
                        exitDeviceSnapshot = new ArrayList<>(merged);
                    }
                }
                log.info("紧急终止: 同步段离场设备快照, projectId={}, devices={}",
                        projectId, exitDeviceSnapshot == null ? 0 : exitDeviceSnapshot.size());
            } catch (Exception e) {
                log.warn("紧急终止: 同步段取离场设备快照异常, 回落异步段取快照, projectId={}", projectId, e);
            }
        }
        final List<String> exitSnapshotFinal = exitDeviceSnapshot;

        // 终止令牌：异步清理幂等 + 跨服务的"已终止"标记（不影响主终止）
        try {
            redisTemplate.opsForValue().set(
                    TERMINATE_TOKEN_KEY + projectId,
                    LocalDateTime.now().toString(),
                    TERMINATE_TOKEN_TTL);
        } catch (Exception e) {
            log.warn("紧急终止: 写终止令牌异常, projectId={}", projectId, e);
        }

        // ★ 关键步骤任一失败 → 外抛，由 LiveRoomOverCountdownJob 判定"终止失败 → 保留 key → 下次重试"
        if (syncFailure != null) {
            throw new RuntimeException("紧急终止同步段失败, projectId=" + projectId, syncFailure);
        }

        // ============ 异步段：丢到线程池后台跑 ============
        eventExecutionExecutor.execute(() -> {
            try {
                terminateProjectAsync(projectId, exitSnapshotFinal);
            } catch (Exception e) {
                log.error("紧急终止: 异步清理任务异常, projectId={}", projectId, e);
            }
        });
    }

    /**
     * 紧急终止的异步清理主体（被 terminate 提交到 eventExecutionExecutor 执行）。
     * 这里承担全部"重活"，与同步段解耦，便于单独做监控/告警。
     */
    private void terminateProjectAsync(String projectId, List<String> exitDeviceSnapshot) {
        // 查询项目下所有事件（一次性取出，后续分场景使用）
        List<DispatchEvent> events = dispatchEventRepository.list(
                new LambdaQueryWrapper<DispatchEvent>().eq(DispatchEvent::getProjectId, projectId));
        List<Long> eventIds = CollUtil.isNotEmpty(events)
                ? events.stream().map(DispatchEvent::getId).toList()
                : List.of();

        // 1) 并行：关闭 XXL-Job + 取消 RPA（不再 join，全部 fire-and-forget）
        shutdownJobsAndCancelRpaAsync(projectId, events, eventIds);

        // 2) 事件状态批量置 CANCELLED（分页批处理）
        //    ★ 修复：仅对"未执行完成"的事件置 CANCELLED —— 跳过已经处于终态（FINISHED/FAILED/CANCELLED）
        //      的事件。这些事件已经走完一轮生命周期，把它们重新置 CANCELLED 会污染历史记录
        //      （原本 FINISHED 会被改写成 CANCELLED，破坏已完成事件的状态语义）。
        //      用户原话："执行过的是不需要取消了"。
        //      活跃态（NOT_STARTED/STARTED/PAUSED）的事件 → 置 CANCELLED。
        if (CollUtil.isNotEmpty(events)) {
            List<DispatchEvent> activeEvents = events.stream()
                    .filter(e -> e.getEventStatus() == ProjectEventStatusEnum.NOT_STARTED
                            || e.getEventStatus() == ProjectEventStatusEnum.STARTED
                            || e.getEventStatus() == ProjectEventStatusEnum.PAUSED)
                    .toList();
            int skippedTerminal = events.size() - activeEvents.size();
            if (skippedTerminal > 0) {
                log.info("紧急终止: 跳过已终态事件不置CANCELLED, projectId={}, 跳过={}, 实际置CANCELLED={}",
                        projectId, skippedTerminal, activeEvents.size());
            }
            if (CollUtil.isNotEmpty(activeEvents)) {
                eventTaskShutdownHelper.batchUpdateEventStatus(
                        activeEvents, ProjectEventStatusEnum.CANCELLED, "紧急终止");
            }
        }

        // 3) 4 步收尾的步骤 2~4（统一调用，DB 三表状态一致）：
        //    - 步骤 1（RPA cancel）已在上面 shutdownJobsAndCancelRpaAsync 异步执行（共享 XXL-Job 信号量）
        //    - 步骤 2: DispatchJobTask → CANCEL
        //    - 步骤 3: SystemTask → CANCEL
        //    - 步骤 4: SystemTaskLog → CANCEL
        cancelAllExecutingTaskChainDbOnly(projectId, "紧急终止");

        // 4) 缓存清理：优先队列 / 一级缓存 / 二级缓存（SCAN 替代 KEYS）
        clearProjectTaskCachesFast(projectId);

        // 4.5) 项目终止离场：先快照 rpaJobId 关联设备 → 等 RPA 真终态 → 触发 LC 离场脚本
        //       —— 与水位离场复用 executeScriptsBatch；不阻塞后续步骤、不改自身状态，
        //       设备置 IDLE 仍由下一步统一处理。
        //       ★ 修复（原 waitRunningRpaTasksToTerminal + triggerExitScriptForActiveDevicesOnTerminate）：
        //         a) cancelJob 与离场脚本都是 fire-and-forget，离场脚本会被发到
        //            "还在跑原任务"的设备上挤占设备执行槽位导致离场失败 —— 现在
        //            waitRunningRpaTasksToTerminal 轮询 RpaClient.getTasks 等所有 rpaJobId
        //            关联任务真正进入终态后再触发离场脚本。
        //         b) triggerExitScriptForActiveDevicesOnTerminate 内部按 account_status=ACTIVE
        //            筛选设备，但等 RPA 真终态期间 SyncTaskStatusListen 已把 ACTIVE 设备
        //            改写成 IDLE/EXCEPTION，离场时查不到 ACTIVE → 直接跳过。
        //            现在改成：在等 RPA 之前先按 rpaJobId 关联的 dispatch_job_task 快照设备
        //            ID 列表（不依赖 device_pool.account_status），deviceIds 固化后传入。
        try {
            eventExecutionExecutor.execute(() -> {
                try {
                    // ★ R5：优先用同步段（取消任务 / 重置 IDLE 之前）固化的快照；仅同步段取失败(null)才回落到此处现取
                    List<String> rpaBoundedDeviceIds = exitDeviceSnapshot != null
                            ? exitDeviceSnapshot
                            : riskControlExitSupport.snapshotRpaBoundedDeviceIds(projectId);
                    // 再等 rpaJobId 真终态
                    riskControlExitSupport.waitRunningRpaTasksToTerminal(projectId);
                    // 用固化 deviceIds 触发 LC 离场
                    Long pidLong;
                    try {
                        pidLong = Long.parseLong(projectId);
                    } catch (NumberFormatException nfe) {
                        pidLong = null;
                    }
                    riskControlExitSupport.triggerExitScriptByDeviceIds(pidLong, rpaBoundedDeviceIds, "紧急终止");
                } catch (Exception ex) {
                    log.error("紧急终止: 异步触发LC离场脚本异常, projectId={}", projectId, ex);
                }
            });
        } catch (Exception e) {
            log.warn("紧急终止: 提交LC离场脚本任务异常, projectId={}", projectId, e);
        }

        // 5) ACTIVE / QUEUE 设备重置为空闲，EXCEPTION / DISABLED 保留（UPDATE 单条 SQL 即可，不分页）
        //   ★ 修复：包 try-catch 保护。这段之前裸 update 抛异常会直接中断整个异步段后续步骤
        //   （事件撤回栈 / 水位监控 / WS 推送 / 项目生命周期事件），设备永远停在 ACTIVE 状态。
        //   现在失败仅记日志，不中断后续清理。
        //   ★ 走 getMapper().update(LambdaUpdateWrapper) 而不是 getService().update(...)：
        //   - 不传 entity → MP 不会自动加 version 字段到 WHERE，@Version 乐观锁不参与比对
        //   - 返回 int 受影响行数，便于日志判断"是否真的改了行"
        //   - 避免 LambdaUpdateChainWrapper 的 getSqlSet 抛 MybatisPlusException 坑
        try {
            // 统一入口：项目下 ACTIVE / QUEUE 设备 → IDLE（一次 SQL）；EXCEPTION、DISABLED 都保留
            // （与取消、暂停流程一致；原先 EXCEPTION 也会被刷成 IDLE，P2C 前连 DISABLED 也会）。
            boolean idleUpdated = deviceStatusService.resetProjectToIdle(Long.valueOf(projectId));
            log.info("紧急终止异步段: 设备 ACTIVE/QUEUE → IDLE（EXCEPTION/DISABLED 保留）, projectId={}, 有行被改={}",
                    projectId, idleUpdated);
        } catch (Exception e) {
            log.warn("紧急终止异步段: 设备 IDLE 异常, projectId={}", projectId, e);
        }

        // R19：项目终止 → 清空 RC 入场保留标记
        try {
            if (rcReservedDeviceRegistry != null) {
                rcReservedDeviceRegistry.releaseAll(Long.valueOf(projectId));
            }
        } catch (Exception e) {
            log.warn("紧急终止异步段: 清空RC入场保留标记异常, projectId={}", projectId, e);
        }

        // 6) 事件撤回栈 + 项目活跃时间（精准 DEL，避免 KEYS）
        dispatchCacheRepository.clearUndo(projectId);
        dispatchCacheRepository.clearLastActive(projectId);
        // ★ 线索转化相关 Redis 数据（CLUE_CONVERT / CLUE_CONVERT_ONLINE_USER /
        //   CLUE_CONVERT_LIVE_COMMENT）项目终止时保留，不清理 —— 供后续复盘 / 导出。
        // ★ 线索持久化表 social_clue_record —— DB 行也保留，不清理。
        // 水位峰值：项目级前缀 SCAN 批量删
        scanDeleteByPrefix(RedisKeyUtils.WATER_LEVEL_PEAK + projectId);
        // 优先队列：项目级前缀 SCAN 批量删
        scanDeleteByPrefix(RedisKeyUtils.LOCK_KEY + projectId);

        // ★ 内容策略相关缓存（事件维度，按 eventId 前缀 SCAN 批量删）
        //   - dispatch:topic:used:{eventId}:* — 各话题已用行号 Set（霸屏派单 + 节奏派单共用）
        //   - dispatch:event:screen-dominance:{eventId} — 霸屏派单任务 Set
        //   项目终止意味着这些事件的策略不再执行，留着只会污染下一轮内容选择。
        if (CollUtil.isNotEmpty(events)) {
            for (DispatchEvent ev : events) {
                Long eid = ev.getId();
                if (eid == null) continue;
                scanDeleteByPrefix("dispatch:topic:used:" + eid + ":");
                redisTemplate.delete("dispatch:event:screen-dominance:" + eid);
            }
        }

        // 7) 停止水位监控（同步进行；本身是内存 Map 操作，开销极低）
        try {
            waterLevelTaskManager.stopMonitoring(Long.parseLong(projectId));
        } catch (Exception e) {
            log.warn("终止时停止水位监控异常, projectId={}", projectId, e);
        }
        // 终止直播间人数监控 Job
        try {
            liveRoomViewerMonitorJob.stopMonitoring(Long.parseLong(projectId));
        } catch (Exception e) {
            log.warn("终止时停止直播间人数监控异常, projectId={}", projectId, e);
        }
        // 终止线索转化 Job：stop + remove + 清空 clueConvertJobId（与 monitorJobId 同形态）
        try {
            clueConvertJobLifecycleManager.removeClueJob(Long.parseLong(projectId));
        } catch (Exception e) {
            log.warn("终止时停止线索转化 Job 异常, projectId={}", projectId, e);
        }

        // 8) WS 推送：合并一次性发送（避免每事件一条）
        eventPublisher.publishEvent(
                new DispatchEventChangedEvent(String.valueOf(projectId), null));

        // 9) 项目级别"已结束"事件
        eventPublisher.publishEvent(new ProjectLifecycleEvent(projectId, ProjectLifecycleEvent.Type.FINISHED));

        log.info("紧急终止异步清理完成, projectId={}, events={}", projectId, events.size());
    }

    // 注：以下 5 个方法（triggerExitScriptByDeviceIds / snapshotRpaBoundedDeviceIds /
    // snapshotRpaBoundedDeviceIdsByEvent / waitRunningRpaTasksToTerminal(ByEvent)）已下沉到
    // RiskControlExitSupport，本类不再保留。调用方（stopEvent / terminateProjectAsync /
    // pauseEventForRiskControl）改为注入 RiskControlExitSupport。

    /**
     * 并行：关闭/暂停 XXL-Job + 取消 RPA（全部 fire-and-forget，不再 join 全部）
     */
    private void shutdownJobsAndCancelRpaAsync(String projectId, List<DispatchEvent> events, List<Long> eventIds) {
        if (CollUtil.isEmpty(events)) {
            return;
        }
        // 限流：终止场景 XXL-Job 与 RPA 共享一个信号量
        Semaphore rpcPermits = new Semaphore(Math.min(TERMINATE_RPC_PERMITS, events.size()));

        // 6.1) XXL-Job：每个事件一次 stop（带超时）
        List<CompletableFuture<Void>> jobFutures = eventTaskShutdownHelper.stopXxlJobsThrottled(events, rpcPermits, projectId, "紧急终止");

        // 6.2) RPA：仅查 IN_EXECUTION 的 DispatchJobTask，逐个 rpaClient.cancelJob
        List<CompletableFuture<Void>> rpaFutures = List.of();
        if (CollUtil.isNotEmpty(eventIds)) {
            List<DispatchJobTask> runningJobTasks = dispatchJobTaskRepository.list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .in(DispatchJobTask::getEventId, eventIds)
                            .in(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION));
            rpaFutures = eventTaskShutdownHelper.cancelRpaJobsThrottled(runningJobTasks, rpcPermits, projectId, "紧急终止");
        }

        // 这里不再 join 全部（关键性能点）；fire-and-forget 让任务在后台自然结束
        if (log.isDebugEnabled()) {
            log.debug("紧急终止: 已提交关闭Job={}个/cancelRpa={}个, projectId={}",
                    jobFutures.size(), rpaFutures.size(), projectId);
        }
    }

    /**
     * DispatchJobTask 与 SystemTask 同步（按 projectId 全量同步）。
     * <p>
     * 紧急终止时调度任务表（dispatch_job_task）的状态必须与 SystemTask 保持一致，
     * 否则会出现：SystemTask 已 CANCEL，但 DispatchJobTask 仍 IN_EXECUTION，
     * 导致前端展示不一致，且后续扫描任务时还可能"复活"。
     * <p>
     * 处理范围：按 {@code projectId} 过滤的项目下所有非"事实终态"任务
     * （{@link TaskStatusEnum#BE_EXECUTED}、{@link TaskStatusEnum#IN_EXECUTION}、
     * {@link TaskStatusEnum#IN_QUEUE}、{@link TaskStatusEnum#TIMEOUT}）→ {@link TaskStatusEnum#CANCEL}。
     * 已 SUCCESS / FAIL / CANCEL 的不动（事实已完成/已取消，重写会丢失事实）。
     * <p>
     * 任务级的全字段同步、记录实际取消原因：
     * <ul>
     *     <li>{@code taskStatus = CANCEL}</li>
     *     <li>{@code finishTime = now}</li>
     *     <li>使用 {@code UPDATE ... WHERE project_id = ?} 一条 SQL 即可，
     *         带分页游标避免事件量极大（万级 project task）时大事务</li>
     * </ul>
     *
     * @param projectId 项目ID
     */
    private void batchCancelDispatchJobTasksByProject(String projectId) {
        if (StrUtil.isBlank(projectId)) {
            return;
        }
        // 任务表的 projectId 直接通过 entity 字段过滤，避免 join events
        // 由于 projectId 是字符串项目 ID（dispatch_job_task.project_id 类型 BigInt，但这里传 String），
        // 此处尝试 Long 解析；解析失败则用 String 一致性场景单独处理。
        Long pid;
        try {
            pid = Long.parseLong(projectId);
        } catch (NumberFormatException nfe) {
            // 退而求其次，按 entity 的 projectId 字段直接 EQ
            pid = null;
        }

        // 用分页方式拉取 ID，避免单次 SELECT 拉极多行；按 ID 升序保持稳定
        List<Long> ids = new ArrayList<>();
        int loopLimit = 50; // ≈ 50 * BATCH_SIZE = 25000 行
        int loop = 0;
        while (loop++ < loopLimit) {
            LambdaQueryWrapper<DispatchJobTask> qw = new LambdaQueryWrapper<DispatchJobTask>()
                    .select(DispatchJobTask::getId)
                    .in(DispatchJobTask::getTaskStatus,
                            TaskStatusEnum.BE_EXECUTED,
                            TaskStatusEnum.IN_EXECUTION,
                            TaskStatusEnum.IN_QUEUE,
                            TaskStatusEnum.TIMEOUT)
                    .orderByAsc(DispatchJobTask::getId)
                    .last("LIMIT " + BATCH_SIZE);
            if (pid != null) {
                qw.eq(DispatchJobTask::getProjectId, pid);
            } else {
                qw.eq(DispatchJobTask::getProjectId, Long.valueOf(projectId));
            }
            List<DispatchJobTask> page = dispatchJobTaskRepository.getService().list(qw);
            if (CollUtil.isEmpty(page)) {
                break;
            }
            page.forEach(t -> ids.add(t.getId()));
            if (page.size() < BATCH_SIZE) {
                break;
            }
        }

        if (ids.isEmpty()) {
            return;
        }

        LocalDateTime now = LocalDateTime.now();
        // 按 BATCH_SIZE 分页 UPDATE（仅更新必要字段，避免大事务）—— 走门面 batchCancelByIds 记日志
        for (int i = 0; i < ids.size(); i += BATCH_SIZE) {
            int end = Math.min(i + BATCH_SIZE, ids.size());
            List<Long> chunk = ids.subList(i, end);
            try {
                jobTaskWriter.batchCancelByIds(chunk, now);
            } catch (Exception ex) {
                log.warn("紧急终止: DispatchJobTask批量同步CANCEL异常, range=[{},{})", i, end, ex);
            }
        }
        log.info("紧急终止: DispatchJobTask与SystemTask同步完成, projectId={}, count={}",
                projectId, ids.size());
    }

    /**
     * DispatchJobTask 批量取消（按 eventId 全量同步，非终态 → CANCEL）。
     * <p>
     * 与 {@link #batchCancelDispatchJobTasksByProject} 对称，限定到指定事件下。
     * 用于 {@link #stopEvent} 事件级暂停路径。
     * <p>
     * 状态范围（与项目终止一致）：{@code BE_EXECUTED} / {@code IN_EXECUTION} /
     * {@code IN_QUEUE} / {@code TIMEOUT} → {@code CANCEL}。
     * 已 SUCCESS / FAIL / CANCEL 的不动（事实已完成/已取消，重写会丢失事实）。
     *
     * @param eventId 事件ID
     * @return 本次取消的 DispatchJobTask 对应的 rpaJobId 集合（去重 + 过滤空），用于批量取消 RPA
     */
    private List<String> batchCancelDispatchJobTasksByEvent(Long eventId) {
        return batchCancelDispatchJobTasksByEvent(eventId, null);
    }

    /** onlyDeviceIds 非空时只取消这些设备的任务（移出任务用）；null = 整个事件。 */
    private List<String> batchCancelDispatchJobTasksByEvent(Long eventId, Collection<Long> onlyDeviceIds) {
        if (eventId == null) {
            return List.of();
        }
        // 一次 SELECT 同时拿 id + rpaJobId，避免两轮查询
        List<Long> ids = new ArrayList<>();
        List<String> rpaJobIds = new ArrayList<>();
        int loopLimit = 50;
        int loop = 0;
        while (loop++ < loopLimit) {
            LambdaQueryWrapper<DispatchJobTask> qw = new LambdaQueryWrapper<DispatchJobTask>()
                    .select(DispatchJobTask::getId, DispatchJobTask::getRpaJobId)
                    .eq(DispatchJobTask::getEventId, eventId)
                    .in(CollUtil.isNotEmpty(onlyDeviceIds), DispatchJobTask::getDeviceId, onlyDeviceIds)
                    .in(DispatchJobTask::getTaskStatus,
                            TaskStatusEnum.BE_EXECUTED,
                            TaskStatusEnum.IN_EXECUTION,
                            TaskStatusEnum.IN_QUEUE,
                            TaskStatusEnum.TIMEOUT)
                    .orderByAsc(DispatchJobTask::getId)
                    .last("LIMIT " + BATCH_SIZE);
            List<DispatchJobTask> page = dispatchJobTaskRepository.getService().list(qw);
            if (CollUtil.isEmpty(page)) {
                break;
            }
            for (DispatchJobTask t : page) {
                ids.add(t.getId());
                if (StrUtil.isNotBlank(t.getRpaJobId())) {
                    rpaJobIds.add(t.getRpaJobId());
                }
            }
            if (page.size() < BATCH_SIZE) {
                break;
            }
        }
        if (ids.isEmpty()) {
            return List.of();
        }

        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < ids.size(); i += BATCH_SIZE) {
            int end = Math.min(i + BATCH_SIZE, ids.size());
            List<Long> chunk = ids.subList(i, end);
            try {
                jobTaskWriter.batchCancelByIds(chunk, now);
            } catch (Exception ex) {
                log.warn("事件暂停: DispatchJobTask批量同步CANCEL异常, range=[{},{})", i, end, ex);
            }
        }
        log.info("事件暂停: DispatchJobTask批量取消完成, eventId={}, count={}",
                eventId, ids.size());
        return rpaJobIds.stream().distinct().toList();
    }

    /**
     * SystemTask 批量取消（按 projectId 全量同步，非终态 → CANCEL）。
     * <p>
     * 直接按 {@code project_id} 查 SystemTask 的非终态记录（IN_EXECUTION / IN_QUEUE / BE_EXECUTED），
     * 批量置 CANCEL，并返回本次拉到的 SystemTask 列表（ID 给 SystemTaskLog、rpaJobId 给 RPA 取消）。
     *
     * @param projectId 项目ID
     * @return 本次拉到的 SystemTask 列表（用前先判空；不修改实体字段，仅作只读传递）
     */
    private List<SystemTask> cancelSystemTaskByProjectBatched(String projectId) {
        if (StrUtil.isBlank(projectId)) {
            return List.of();
        }
        try {
            // 1) 按 projectId + 状态查（小批量分页，避免一次 SELECT 极多行）
            List<SystemTask> pageAll = new ArrayList<>();
            int loopLimit = 50;
            int loop = 0;
            while (loop++ < loopLimit) {
                List<SystemTask> page = systemTaskRepository.getService().list(
                        new LambdaQueryWrapper<SystemTask>()
                                .eq(SystemTask::getProjectId, projectId)
                                .in(SystemTask::getTaskStatus,
                                        TaskStatusEnum.IN_EXECUTION,
                                        TaskStatusEnum.IN_QUEUE,
                                        TaskStatusEnum.BE_EXECUTED)
                                .last("LIMIT " + BATCH_SIZE));
                if (CollUtil.isEmpty(page)) {
                    break;
                }
                pageAll.addAll(page);
                if (page.size() < BATCH_SIZE) {
                    break;
                }
            }
            if (pageAll.isEmpty()) {
                return List.of();
            }
            // 2) 按 BATCH_SIZE 写更新
            List<String> ids = pageAll.stream().map(SystemTask::getId).toList();
            for (int i = 0; i < ids.size(); i += BATCH_SIZE) {
                int end = Math.min(i + BATCH_SIZE, ids.size());
                List<String> chunk = ids.subList(i, end);
                systemTaskRepository.getService().update(new LambdaUpdateWrapper<SystemTask>()
                        .in(SystemTask::getId, chunk)
                        .set(SystemTask::getTaskStatus, TaskStatusEnum.CANCEL));
            }
            log.info("4步收尾[3/4] SystemTask批量取消完成, projectId={}, cancelledSystemTask={}",
                    projectId, ids.size());
            return pageAll;
        } catch (Exception e) {
            log.error("4步收尾[3/4] SystemTask批量取消异常, projectId={}", projectId, e);
            return List.of();
        }
    }

    /**
     * SystemTask 事件级取消（IN_EXECUTION / IN_QUEUE / BE_EXECUTED → CANCEL）
     * <p>
     * 与 {@link #cancelSystemTaskByProjectBatched} 对称，但限定到指定事件下。
     * 用于 {@link #stopEvent} 事件级暂停路径。
     *
     * @param eventId 事件ID
     * @return 本次拉到的 SystemTask 列表（用前先判空；不修改实体字段，仅作只读传递）
     */
    private List<SystemTask> cancelSystemTaskByEvent(Long eventId) {
        return cancelSystemTaskByEvent(eventId, null);
    }

    /** onlyDeviceIds 非空时只取消这些设备的系统任务。 */
    private List<SystemTask> cancelSystemTaskByEvent(Long eventId, Collection<String> onlyDeviceIds) {
        if (eventId == null) {
            return List.of();
        }
        try {
            List<SystemTask> pageAll = new ArrayList<>();
            int loopLimit = 50;
            int loop = 0;
            while (loop++ < loopLimit) {
                List<SystemTask> page = systemTaskRepository.getService().list(
                        new LambdaQueryWrapper<SystemTask>()
                                .eq(SystemTask::getEventId, eventId)
                                .in(CollUtil.isNotEmpty(onlyDeviceIds), SystemTask::getDeviceId, onlyDeviceIds)
                                .in(SystemTask::getTaskStatus,
                                        TaskStatusEnum.IN_EXECUTION,
                                        TaskStatusEnum.IN_QUEUE,
                                        TaskStatusEnum.BE_EXECUTED)
                                .last("LIMIT " + BATCH_SIZE));
                if (CollUtil.isEmpty(page)) {
                    break;
                }
                pageAll.addAll(page);
                if (page.size() < BATCH_SIZE) {
                    break;
                }
            }
            if (pageAll.isEmpty()) {
                return List.of();
            }
            List<String> ids = pageAll.stream().map(SystemTask::getId).toList();
            for (int i = 0; i < ids.size(); i += BATCH_SIZE) {
                int end = Math.min(i + BATCH_SIZE, ids.size());
                List<String> chunk = ids.subList(i, end);
                systemTaskRepository.getService().update(new LambdaUpdateWrapper<SystemTask>()
                        .in(SystemTask::getId, chunk)
                        .set(SystemTask::getTaskStatus, TaskStatusEnum.CANCEL));
            }
            log.info("事件暂停: SystemTask批量取消完成, eventId={}, count={}", eventId, ids.size());
            return pageAll;
        } catch (Exception e) {
            log.error("事件暂停: SystemTask批量取消异常, eventId={}", eventId, e);
            return List.of();
        }
    }

    /**
     * SystemTaskLog 批量取消（按 systemTaskId 集合 → CANCEL）。
     * <p>
     * 与 {@link #cancelSystemTaskByProjectBatched} / {@link #batchCancelDispatchJobTasksByProject} 并列，
     * 保证三张任务表（DispatchJobTask / SystemTask / SystemTaskLog）状态一致。
     * 链路：projectId → SystemTask（按 project_id 直接查）→ SystemTaskLog（按 system_task_id IN systemTaskIds）。
     *
     * @param systemTaskIds 联动上层取到的 SystemTask 主键 ID 列表（仅非终态）
     */
    private void cancelSystemTaskLogByProjectBatched(List<String> systemTaskIds) {
        if (CollUtil.isEmpty(systemTaskIds)) {
            return;
        }
        try {
            int successChunks = 0;
            for (int i = 0; i < systemTaskIds.size(); i += BATCH_SIZE) {
                int end = Math.min(i + BATCH_SIZE, systemTaskIds.size());
                List<String> chunk = systemTaskIds.subList(i, end);
                // ★ IService.update(entity, wrapper) 返回 boolean（成功/失败），不计行数
                boolean ok = systemTaskLogService.update(
                        null,
                        new LambdaUpdateWrapper<SystemTaskLog>()
                                .in(SystemTaskLog::getSystemTaskId, chunk)
                                .in(SystemTaskLog::getTaskStatus,
                                        TaskStatusEnum.IN_EXECUTION,
                                        TaskStatusEnum.IN_QUEUE,
                                        TaskStatusEnum.BE_EXECUTED)
                                .set(SystemTaskLog::getTaskStatus, TaskStatusEnum.CANCEL)
                                .set(SystemTaskLog::getEndTime, LocalDateTime.now()));
                if (ok) {
                    successChunks++;
                }
            }
            log.info("4步收尾[4/4] SystemTaskLog批量取消完成, systemTaskIds={}, successChunks={}",
                    systemTaskIds.size(), successChunks);
        } catch (Exception e) {
            log.error("4步收尾[4/4] SystemTaskLog批量取消异常, systemTaskIds={}", systemTaskIds.size(), e);
        }
    }

    /**
     * SystemTaskLog 事件级取消（按 systemTaskId 集合 → CANCEL）。
     * <p>
     * 用于 {@link #stopEvent} 事件级暂停路径，与 {@link #cancelSystemTaskByEvent} 配套。
     * <p>
     * <b>不再走 SystemTask.eventId 过滤</b>：{@code social_system_task.event_id} 在 DB 无物理列。
     * 由调用方先 {@link #cancelSystemTaskByEvent} 取到 systemTaskIds 后传入。
     *
     * @param eventId       事件ID（仅用于日志辨识）
     * @param systemTaskIds 联动上层取到的 SystemTask 主键 ID 列表
     */
    private void cancelSystemTaskLogByEvent(Long eventId, List<String> systemTaskIds) {
        if (CollUtil.isEmpty(systemTaskIds)) {
            return;
        }
        try {
            int total = 0;
            for (int i = 0; i < systemTaskIds.size(); i += BATCH_SIZE) {
                int end = Math.min(i + BATCH_SIZE, systemTaskIds.size());
                List<String> chunk = systemTaskIds.subList(i, end);
                int updated = systemTaskLogService.getBaseMapper().update(
                        null,
                        new LambdaUpdateWrapper<SystemTaskLog>()
                                .in(SystemTaskLog::getSystemTaskId, chunk)
                                .in(SystemTaskLog::getTaskStatus,
                                        TaskStatusEnum.IN_EXECUTION,
                                        TaskStatusEnum.IN_QUEUE,
                                        TaskStatusEnum.BE_EXECUTED)
                                .set(SystemTaskLog::getTaskStatus, TaskStatusEnum.CANCEL)
                                .set(SystemTaskLog::getEndTime, LocalDateTime.now()));
                total += updated;
            }
            log.info("事件暂停: SystemTaskLog批量取消完成, eventId={}, matchedSystemTask={}, cancelledLog={}",
                    eventId, systemTaskIds.size(), total);
        } catch (Exception e) {
            log.error("事件暂停: SystemTaskLog批量取消异常, eventId={}", eventId, e);
        }
    }

    /**
     * 统一执行"项目下所有"3 张任务表 + RPA 的同步 CANCEL 流程（步骤 2~5）。
     * <p>
     * <b>5 步全流程（核心契约）</b>：
     * <ol>
     *     <li>{@code XXL-Job.stop} —— 停调度，由 {@link #terminateProjectAsync} / {@link #pauseProjectAsync} 在入口侧调用</li>
     *     <li>{@code DispatchJobTask → CANCEL} —— 调度任务表标记取消（中间态 → CANCEL）</li>
     *     <li>{@code SystemTask → CANCEL} —— 任务主表标记取消（按 projectId 直接查，返回含 rpaJobId 的实体列表）</li>
     *     <li>{@code SystemTaskLog → CANCEL} —— 任务日志表标记取消（按主表 ID 集合查）</li>
     *     <li>{@code rpaClient.cancelJob} —— 按主表拿到的 rpaJobId 批量取消 RPA 任务（fire-and-forget）</li>
     * </ol>
     * <p>
     * 本方法封装步骤 2~5 的批量 DB 更新 + RPC 调用，确保三张任务表与 RPA 状态一致。
     * 设计动机：原代码 3 个入口（{@code stopEvent} / {@code pauseProjectAsync} / {@code terminateProjectAsync}）
     * 都各自手写 4 步、容易漏改某张表；统一收口到本方法 + 步骤 1 由入口自管，避免"项目终止后
     * SystemTask 已 CANCEL 但 SystemTaskLog 还停在 IN_EXECUTION"或"RPA 还在跑"这类不一致。
     * <p>
     * 异常隔离：每步独立 try/catch，单步失败不阻塞后续步骤。
     * <p>
     * <b>核心数据链路</b>：
     * <pre>
     *   projectId ── WHERE project_id=? ──▶ SystemTask (含 rpaJobId)
     *      ├─ SystemTask.id 集合 ▶▶▶ SystemTaskLog
     *      └─ SystemTask.rpaJobId 集合 ▶▶▶ rpaClient.cancelJob
     * </pre>
     *
     * @param projectId 项目ID（用于 SQL 过滤 + 日志）
     * @param scene     场景名（用于日志辨识："紧急终止"/"暂停"/"事件级"）
     */
    private void cancelAllExecutingTaskChainDbOnly(String projectId, String scene) {
        if (StrUtil.isBlank(projectId)) {
            return;
        }

        // ★ 步骤 2：DispatchJobTask → CANCEL（按 projectId 全量批处理）
        try {
            batchCancelDispatchJobTasksByProject(projectId);
            log.info("{}: 5步收尾[2/5] DispatchJobTask 已置 CANCEL, projectId={}", scene, projectId);
        } catch (Exception ex) {
            log.warn("{}: 5步收尾[2/5] DispatchJobTask 异常(继续执行步骤 3/4/5), projectId={}", scene, projectId, ex);
        }

        // ★ 步骤 3：SystemTask → CANCEL（按 projectId 直接查主表，把执行中的取消）
        //   返回本次实际拉到的 SystemTask（含 rpaJobId），用于步骤 4（SystemTaskLog）和步骤 5（RPA 取消）
        List<SystemTask> cancelledSystemTasks = List.of();
        try {
            cancelledSystemTasks = cancelSystemTaskByProjectBatched(projectId);
            log.info("{}: 5步收尾[3/5] SystemTask 已置 CANCEL, projectId={}, count={}",
                    scene, projectId, cancelledSystemTasks.size());
        } catch (Exception ex) {
            log.warn("{}: 5步收尾[3/5] SystemTask 异常(继续执行步骤 4/5), projectId={}", scene, projectId, ex);
        }

        // ★ 步骤 4：SystemTaskLog → CANCEL（按主表 ID 集合查子表，全部取消）
        List<String> cancelledSystemTaskIds = cancelledSystemTasks.stream()
                .map(SystemTask::getId)
                .filter(Objects::nonNull)
                .toList();
        try {
            cancelSystemTaskLogByProjectBatched(cancelledSystemTaskIds);
            log.info("{}: 5步收尾[4/5] SystemTaskLog 已置 CANCEL, projectId={}, count={}",
                    scene, projectId, cancelledSystemTaskIds.size());
        } catch (Exception ex) {
            log.warn("{}: 5步收尾[4/5] SystemTaskLog 异常(继续执行步骤 5), projectId={}", scene, projectId, ex);
        }

        // ★ 步骤 5：rpaClient.cancelJob —— 按主表拿到的 rpaJobId 批量取消 RPA 任务（fire-and-forget）
        List<String> rpaJobIds = cancelledSystemTasks.stream()
                .map(SystemTask::getRpaJobId)
                .filter(StrUtil::isNotBlank)
                .distinct()
                .toList();
        if (CollUtil.isNotEmpty(rpaJobIds)) {
            try {
                cancelRpaByJobIds(rpaJobIds, projectId, scene);
                log.info("{}: 5步收尾[5/5] RPA cancelJob 已提交, projectId={}, rpaJobIds={}",
                        scene, projectId, rpaJobIds.size());
            } catch (Exception ex) {
                log.warn("{}: 5步收尾[5/5] RPA cancelJob 异常(不阻塞主流程), projectId={}", scene, projectId, ex);
            }
        } else {
            log.info("{}: 5步收尾[5/5] 无 rpaJobId 可取消, projectId={}", scene, projectId);
        }
    }

    /**
     * 按 rpaJobId 集合同步触发 rpaClient.cancelJob（fire-and-forget，单条超时）。
     * <p>
     * 与 {@link EventTaskShutdownHelper#cancelRpaJobsThrottled}（按 DispatchJobTask 列表）
     * 不同：本方法直接按 rpaJobId 字符串列表调用，无需构造 DispatchJobTask 占位对象。
     * <p>
     * 限流策略：复用入口传入的 permit 信号量（如有），否则用专用 {@code rpaPermits}。
     * 单条超时：{@link EventTaskShutdownHelper#}（3 秒）。
     */
    private void cancelRpaByJobIds(List<String> rpaJobIds, String projectId, String scene) {
        if (CollUtil.isEmpty(rpaJobIds)) {
            return;
        }
        Semaphore localPermits = new Semaphore(Math.min(eventTaskShutdownHelper.getPermitUpperBound(), rpaJobIds.size()));
        List<CompletableFuture<Void>> futures = eventTaskShutdownHelper.cancelRpaJobsByIdsThrottled(
                rpaJobIds, localPermits, projectId, scene);
        // 不 join（fire-and-forget），仅用于触发执行；调用方只关心是否已提交
        if (log.isDebugEnabled()) {
            log.debug("{}: 提交 RPA cancel 任务数={}, projectId={}", scene, futures.size(), projectId);
        }
    }

    /**
     * 缓存清理（高性能版）：
     * <ol>
     *     <li>优先队列（{@code redis:pending:msg:lock:{projectId}*}）：交给 {@link #scanDeleteByPrefix(String)}</li>
     *     <li>一级缓存 {@code task/{deviceIp}}：按设备 IP 精准 DEL（O(1) 每条）</li>
     *     <li>二级缓存 {@code toDoTask/{deviceIp}}：按设备 IP 精准 DEL（O(1) 每条）</li>
     * </ol>
     * 完全去掉 {@code redisTemplate.keys(...)}，避免阻塞 Redis 主线程。
     *
     * @param projectId 项目ID
     */
    private void clearProjectTaskCachesFast(String projectId) {
        long startMs = System.currentTimeMillis();
        try {
            // 一级 + 二级缓存：取项目下所有设备的 IP（一次性查询，复用）
            List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, projectId)
                            .select(DispatchDevicePool::getDeviceIp));
            Set<String> pureIps = CollUtil.isNotEmpty(pools)
                    ? pools.stream()
                    .map(DispatchDevicePool::getDeviceIp)
                    .filter(StrUtil::isNotBlank)
                    .map(ip -> ip.contains(":") ? ip.split(":")[0] : ip)
                    .collect(Collectors.toSet())
                    : Set.of();

            if (CollUtil.isNotEmpty(pureIps)) {
                // 一次组批：task/* 与 toDoTask/* 一起删
                List<String> keys = new ArrayList<>(pureIps.size() * 2);
                for (String ip : pureIps) {
                    keys.add("task/" + ip);
                    keys.add("toDoTask/" + ip);
                }
                // redisTemplate.delete(Collection) 底层会用 pipeline/UNLINK，避免单条 RTT
                Long deleted = redisTemplate.delete(keys);
                log.debug("紧急终止: 清除一级/二级缓存完成, projectId={}, 设备数={}, 删除键数={}",
                        projectId, pureIps.size(), deleted);
            }
        } catch (Exception e) {
            log.error("紧急终止: 清除缓存异常, projectId={}", projectId, e);
        }
        log.info("紧急终止: 缓存清理耗时={}ms, projectId={}",
                System.currentTimeMillis() - startMs, projectId);
    }

    /**
     * 用 SCAN 替代 KEYS 按前缀批量删除 Redis 键（生产环境禁用 KEYS）。
     * <p>
     * KEYS 命令会一次性扫描整个 keyspace，阻塞 Redis 主线程；SCAN 用游标分批、非阻塞。
     * 命中后通过 {@code UNLINK} 异步删除，避免大 key 删除时阻塞。
     */
    private void scanDeleteByPrefix(String prefix) {
        if (StrUtil.isBlank(prefix)) {
            return;
        }
        ScanOptions options = ScanOptions.scanOptions().match(prefix + "*").count(200).build();
        try (Cursor<String> cursor = redisTemplate.scan(options)) {
            List<String> batch = new ArrayList<>(256);
            while (cursor.hasNext()) {
                batch.add(cursor.next());
                if (batch.size() >= 200) {
                    redisTemplate.delete(batch);
                    batch.clear();
                }
            }
            if (!batch.isEmpty()) {
                redisTemplate.delete(batch);
            }
        } catch (Exception e) {
            log.error("紧急终止: SCAN删除前缀键异常, prefix={}", prefix, e);
        }
    }

    /**
     * 刷新运行次数
     *
     * @param dto 项目刷新运行次数
     */
    @Override
    public String refreshRunCount(ProjectRefreshDTO dto) {
        if (dto == null || StrUtil.isBlank(dto.getProjectId())) return "";

        Long pid = Long.parseLong(dto.getProjectId());

        LambdaQueryWrapper<DispatchJobTask> query = new LambdaQueryWrapper<DispatchJobTask>()
                .eq(DispatchJobTask::getProjectId, pid);
        if (StrUtil.isNotBlank(dto.getDeviceId())) {
            query.eq(DispatchJobTask::getDeviceId, dto.getDeviceId());
        }

        List<DispatchJobTask> tasks = dispatchJobTaskRepository.getService().list(query);
        if (CollUtil.isEmpty(tasks)) return "";

        Map<Long, Long> deviceCountMap = tasks.stream()
                .filter(t -> t.getDeviceId() != null)
                .collect(Collectors.groupingBy(DispatchJobTask::getDeviceId, Collectors.counting()));

        // B17：一次 IN 查询取出项目下这些设备的池行（原实现每设备一次 getOne）
        Map<String, DispatchDevicePool> poolByDeviceId = new HashMap<>();
        List<String> deviceIdStrs = deviceCountMap.keySet().stream().map(String::valueOf).collect(Collectors.toList());
        for (int from = 0; from < deviceIdStrs.size(); from += BATCH_SIZE) {
            List<String> chunk = deviceIdStrs.subList(from, Math.min(from + BATCH_SIZE, deviceIdStrs.size()));
            List<DispatchDevicePool> rows = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, pid)
                            .in(DispatchDevicePool::getDeviceId, chunk));
            if (rows != null) {
                for (DispatchDevicePool row : rows) {
                    poolByDeviceId.putIfAbsent(row.getDeviceId(), row);
                }
            }
        }

        int totalCount = 0;
        for (Map.Entry<Long, Long> entry : deviceCountMap.entrySet()) {
            DispatchDevicePool pool = poolByDeviceId.get(String.valueOf(entry.getKey()));
            if (pool != null) {
                int count = entry.getValue().intValue();
                pool.setOperationNum(count);
                dispatchDevicePoolRepository.getService().updateById(pool);
                totalCount += count;
            }
        }
        return String.valueOf(totalCount);
    }

    /**
     * 获取待命池设备
     *
     * @param dto 项目
     * @return 设备列表
     */
    @Override
    public Page<DevicePoolVO> getDevicePool(ProjectDeviceQueryDTO dto) {
        return devicePoolQueryService.getDevicePool(dto);
    }

    @Override
    public Page<DevicePoolVO> queryDevicePoolByEvent(ProjectDeviceByEventQueryDTO dto) {
        return devicePoolQueryService.queryDevicePoolByEvent(dto);
    }

    @Override
    public DeviceStatusNumVO getDeviceStatusNum(ProjectDeviceQueryDTO dto) {
        return devicePoolQueryService.getDeviceStatusNum(dto);
    }

    /**
     * 查询项目配置字段 —— 仅两层纯树形结构。
     * <p>
     * 仅返回根节点(parentId == null);子项通过 {@link ProjectConfigVO#getExtensionField()}
     * 挂在对应父 VO 下,顺序沿用 sortNum 升序。showFlag=0 的项被过滤。
     *
     * @param projectId 项目ID
     * @return 根节点列表(纯树形)
     */
    @Override
    public List<ProjectConfigVO> queryProjectConfig(String projectId) {
        DispatchProject project = dispatchProjectRepository.getById(projectId);
        if (project == null || project.getBusiness() == null) {
            return Collections.emptyList();
        }

        List<DispatchDashboardMetricConfig> configs = dispatchDashboardMetricConfigRepository.getService().list(
                new LambdaQueryWrapper<DispatchDashboardMetricConfig>()
                        .eq(DispatchDashboardMetricConfig::getProjectType, project.getBusiness().name())
                        .orderByAsc(DispatchDashboardMetricConfig::getSortNum));

        // 全量转 VO,用于按 id 索引
        List<ProjectConfigVO> allVos = configs.stream().map(config -> {
            ProjectConfigVO vo = new ProjectConfigVO();
            vo.setId(String.valueOf(config.getId()));
            vo.setProjectType(config.getProjectType());
            vo.setFieldCode(config.getFieldCode());
            vo.setFieldName(config.getFieldName());
            vo.setUnit(config.getUnit());
            vo.setShowFlag(config.getShowFlag());
            vo.setSortNum(config.getSortNum());
            vo.setColor(config.getColor());
            if (project.getBusiness().isLiveRoomLike() && "target_water_level".equals(config.getFieldCode())) {
                vo.setIsWater(true);
            }
            return vo;
        }).toList();

        // 仅两层:parentId 非空的子项按父 id 分组;根节点(parentId == null)进入返回值
        List<ProjectConfigVO> roots = new java.util.ArrayList<>();
        java.util.Map<String, List<ProjectConfigVO>> childrenByParentId = new java.util.HashMap<>();
        for (int i = 0; i < configs.size(); i++) {
            DispatchDashboardMetricConfig cfg = configs.get(i);
            ProjectConfigVO vo = allVos.get(i);
            if (cfg.getParentId() == null || cfg.getParentId() == 0) {
                roots.add(vo);
            } else {
                childrenByParentId
                        .computeIfAbsent(String.valueOf(cfg.getParentId()), k -> new java.util.ArrayList<>())
                        .add(vo);
            }
        }

        // 根的 extensionField 铺上子项列表(沿用 configs.sortNum 顺序)
        for (ProjectConfigVO root : roots) {
            List<ProjectConfigVO> children = childrenByParentId.get(root.getId());
            if (children != null && !children.isEmpty()) {
                root.setExtensionField(children);
            }
        }
        return roots;
    }

    @Override
    public List<ProjectPageVO> queryList(ProjectListDTO dto) {
        LambdaQueryWrapper<DispatchProject> query = new LambdaQueryWrapper<>();
        if (dto != null && StrUtil.isNotBlank(dto.getProjectName())) {
            query.like(DispatchProject::getProjectName, dto.getProjectName());
        }
        query.orderByDesc(DispatchProject::getCreateTime);
        List<DispatchProject> projects = dispatchProjectRepository.getService().list(query);
        return projects.stream().map(project -> {
            return ProjectPageVO.builder()
                    .projectId(String.valueOf(project.getId()))
                    .projectName(project.getProjectName())
                    .business(project.getBusiness())
                    .businessName(project.getBusiness() != null ? I18nUtils.getMessage(project.getBusiness().getContent()) : null)
                    .appId(project.getAppId())
                    .appName(project.getAppName())
                    .targetUrl(project.getTargetUrl())
                    .startTime(project.getStartTime())
                    .endTime(project.getEndTime())
                    .priority(project.getPriority())
                    .priorityName(project.getPriority() != null ? I18nUtils.getMessage(project.getPriority().getContent()) : null)
                    .projectStatus(project.getProjectStatus())
                    .projectStatusName(project.getProjectStatus() != null ? I18nUtils.getMessage(project.getProjectStatus().getContent()) : null)
                    .deviceScope(project.getDeviceScope())
                    .anchorId(project.getAnchorId())
                    .anchorName(project.getAnchorName())
                    .audienceListCapture(project.getAudienceListCapture())
                    .commentUserCapture(project.getCommentUserCapture())
                    .autoStart(Boolean.TRUE.equals(project.getAutoStart()))
                    .build();
        }).toList();
    }

    @Override
    public DataStatisticsVO dataStatistics(String projectId) {
        DataStatisticsVO vo = new DataStatisticsVO();
        if (StrUtil.isBlank(projectId)) {
            return vo;
        }
        Long pid = Long.parseLong(projectId);

        DispatchProject project = dispatchProjectRepository.getById(pid);
        if (project == null || project.getBusiness() == null) {
            return vo;
        }

        long activeDevices = dispatchDevicePoolRepository.getService().count(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, pid)
                        .eq(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.ACTIVE));

        LocalDateTime now = LocalDateTime.now();
        // 吞吐（B11）：最近 THROUGHPUT_WINDOW_MINUTES 分钟内完成（SUCCESS）的任务数 / 分钟数（滚动口径），
        // 不再用「累计操作数 / 自计划开始以来的分钟数」。
        long recentCompleted = dispatchJobTaskRepository.getService().count(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, pid)
                        .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.SUCCESS)
                        .ge(DispatchJobTask::getFinishTime, now.minusMinutes(THROUGHPUT_WINDOW_MINUTES)));

        long successCount = dispatchJobTaskRepository.getService().count(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, pid)
                        .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.SUCCESS));
        // 失败 = FAIL + TIMEOUT；失败率分母排除 CANCEL（与事件终态判定同口径，见 EventFinalStatusPolicy）
        long failCount = dispatchJobTaskRepository.getService().count(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, pid)
                        .in(DispatchJobTask::getTaskStatus, TaskStatusEnum.FAIL, TaskStatusEnum.TIMEOUT));
        // 线索转化成功数（B11）：本项目 CLUE 类（直播线索转化脚本）任务中成功的条数。
        // 来源：ClueConvertDispatchJob 派发的任务在 social_dispatch_job_task.program_category=CLUE 落库；
        // 历史/无类目任务不计（program_category 为 NULL），没有可靠来源时就是 0，不造数。
        long leadConversion = dispatchJobTaskRepository.getService().count(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, pid)
                        .eq(DispatchJobTask::getProgramCategory, MobileTaskCategory.CLUE)
                        .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.SUCCESS));

        // 当前生效水位阈值:从子表阶梯点 time_point <= NOW() 找最大的那条
        // 项目表 social_dispatch_project 没有 waterLevel 字段(已废弃),按阶梯子表动态查
        // R12：没有已生效阶梯时回落到最近的未来阶梯（待生效目标），并单独返回 nextWaterLevelTarget/nextWaterLevelTime
        Integer currentTargetWaterLevel = waterLevelConfigPersistenceService.getDisplayTargetWaterLevel(pid, now);
        WaterLevelConfigPersistenceService.NextStep nextStep =
                waterLevelConfigPersistenceService.getNextWaterLevelStep(pid, now);
        if (nextStep != null) {
            vo.setNextWaterLevelTarget(nextStep.waterLevel());
            vo.setNextWaterLevelTime(nextStep.time().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        }

        List<DispatchDashboardMetricConfig> configs = dispatchDashboardMetricConfigRepository.getService().list(
                new LambdaQueryWrapper<DispatchDashboardMetricConfig>()
                        .eq(DispatchDashboardMetricConfig::getProjectType, project.getBusiness().name())
                        .eq(DispatchDashboardMetricConfig::getShowFlag, 1)
                        .orderByAsc(DispatchDashboardMetricConfig::getSortNum));

        List<MetricItemVO> metrics = new ArrayList<>();
        for (DispatchDashboardMetricConfig config : configs) {
            MetricItemVO item = new MetricItemVO();
            item.setFieldCode(config.getFieldCode());
            item.setFieldName(config.getFieldName());
            item.setUnit(config.getUnit());
            item.setValue(computeMetricValue(config.getFieldCode(), new DashboardStats(activeDevices,
                    recentCompleted, successCount, failCount, leadConversion, currentTargetWaterLevel)));
            metrics.add(item);
        }
        vo.setMetrics(metrics);
        return vo;
    }

    /** 吞吐滚动窗口（分钟）。 */
    static final int THROUGHPUT_WINDOW_MINUTES = 5;

    /** 看板指标原始计数。fail = FAIL + TIMEOUT；leadConversion = CLUE 类任务成功数。 */
    record DashboardStats(long activeDevices, long recentCompleted, long success, long fail,
                          long leadConversion, Integer waterLevel) {
    }

    static Object computeMetricValue(String fieldCode, DashboardStats s) {
        return switch (fieldCode) {
            case "active_devices" -> s.activeDevices();
            case "throughput" -> Math.round(s.recentCompleted() * 10.0 / THROUGHPUT_WINDOW_MINUTES) / 10.0;
            case "water_level" -> {
                // 当前水位 = activeDevices(实时设备数);目标水位 = 阶梯子表当前生效 waterLevel
                int currentLevel = (int) s.activeDevices();
                int targetLevel = s.waterLevel() != null ? s.waterLevel() : 0;
                yield currentLevel + "/" + targetLevel;
            }
            case "interactions" -> s.success();
            case "lead_conversion" -> s.leadConversion();
            case "failure_rate" -> {
                double rate = EventFinalStatusPolicy.failureRate(s.success(), s.fail(), 0);
                if (s.success() + s.fail() == 0) yield "0%";
                yield String.format("%.2f%%", rate * 100);
            }
            default -> 0;
        };
    }

    @Override
    public void updateWaterLevel(DispatchWaterLevelUpdateDTO dto) {
        if (dto == null || StrUtil.isBlank(dto.getProjectId())) {
            return;
        }
        // 单值 DTO 兼容入口：包装成单阶梯点后调 saveSteps，语义等价于"立即生效的水位阶梯"。
        // 详见 WaterLevelConfigPersistenceService.saveConfig(DispatchWaterLevelUpdateDTO) javadoc。
        waterLevelConfigPersistenceService.saveConfig(dto);
    }

    @Override
    public void addWaterLevelSteps(DispatchWaterLevelStepsUpdateDTO dto) {
        // 阶梯批量入口：完全替换语义。
        waterLevelConfigPersistenceService.saveSteps(dto);
    }

    @Override
    public void removeWaterLevelStep(DispatchWaterLevelStepDelDTO dto) {
        if (dto == null || dto.getId() == null) {
            return;
        }
        waterLevelConfigPersistenceService.removeStep(dto.getId());
    }

    @Override
    public void unbind(DispatchUnbindDTO dto) {
        if (dto == null || StrUtil.isBlank(dto.getEventId()) || StrUtil.isBlank(dto.getDeviceId())) {
            return;
        }
        Long eventId = Long.parseLong(dto.getEventId());
        Long deviceId = Long.parseLong(dto.getDeviceId());

        log.info("第十八个删除标记: 删除指定设备与事件的绑定 eventId={}, deviceId={}", eventId, deviceId);
        dispatchEventDeviceRepository.getService().remove(
                new LambdaQueryWrapper<DispatchEventDevice>()
                        .eq(DispatchEventDevice::getEventId, eventId)
                        .eq(DispatchEventDevice::getDeviceId, deviceId));

        // 维护事件的设备数量
        long remaining = dispatchEventDeviceRepository.getService().count(
                new LambdaQueryWrapper<DispatchEventDevice>()
                        .eq(DispatchEventDevice::getEventId, eventId));
        dispatchEventRepository.getService().update(
                new LambdaUpdateWrapper<DispatchEvent>()
                        .eq(DispatchEvent::getId, eventId)
                        .set(DispatchEvent::getTotalDevices, (int) remaining));

    }

    /**
     * 暂停项目
     * <p>
     * 接口内部只做最少的工作（轻量同步段）：
     * <ol>
     *     <li>项目状态置为 PAUSED，累计已执行时间</li>
     *     <li>立即返回成功</li>
     * </ol>
     * 异步段（{@link #pauseProjectAsync}）：
     * <ul>
     *     <li>非终态事件 → PAUSED（分页批处理）</li>
     *     <li>DispatchJobTask IN_EXECUTION → 并行取消 RPA（fire-and-forget + 独立限流 + 3s 超时）</li>
     *     <li>DispatchJobTask BE_EXECUTED → CANCEL（与 {@link #terminate(String)} 对齐：pause 不留待执行态，避免后续 continue 双调度）</li>
     *     <li>XXL-Job.stop 每个事件（fire-and-forget + 独立限流 + 3s 超时）</li>
     *     <li>SystemTask 同步取消（避免 system_task 表遗留 IN_EXECUTION）</li>
     *     <li>设备池状态<b>差异化</b>调整（{@link #adjustDeviceStatusOnPause}）：
     *         EXCEPTION 不动；ACTIVE 按本项目 FAIL/TIMEOUT 任务数决定 →EXCEPTION / →IDLE；
     *         IDLE/QUEUE/DISABLED 不动</li>
     *     <li>停 waterLevel / liveRoomEntry 监控</li>
     *     <li>合并 WS 推送</li>
     * </ul>
     *
     * <p>
     * <b>实际语义与限制（B13）</b>：与 {@link #stopEvent} 一致，暂停 = 取消，不是冻结。RPA 侧无挂起能力，
     * 执行中的任务被取消、手机回桌面，项目「继续」= 重新派发（未到点事件重新启动 Job，已开始事件重建 Job 并立即派发剩余设备），
     * 不会从被取消任务的中断点接着跑。
     *
     * @param dto 暂停项目参数
     */
    @Override
    public void pauseProject(ProjectDelOrQueryDTO dto) {
        if (dto == null || StrUtil.isBlank(dto.getProjectId())) {
            return;
        }
        DispatchProject project = dispatchProjectRepository.getById(dto.getProjectId());
        if (ObjectUtil.isEmpty(project)) {
            return;
        }
        accumulateExecutedTime(project);
        project.setProjectStatus(ProjectStatusEnum.PAUSED);
        dispatchProjectRepository.getService().updateById(project);

        // 将该项目下所有 SEND/SENT 的评论派单记录刷成 CANCEL，避免评论派单后台表残留待发送/已发送状态
        dispatchCommentRecordStateService.flushProject(project.getId(), CommentRecordStatusEnum.CANCEL);

        final String projectId = String.valueOf(project.getId());
        // ============ 异步段：丢到线程池后台跑 ============
        eventExecutionExecutor.execute(() -> {
            try {
                pauseProjectAsync(projectId);
            } catch (Exception e) {
                log.error("项目暂停: 异步清理任务异常, projectId={}", projectId, e);
            }
        });
    }

    /**
     * 暂停项目的异步清理主体。
     */
    private void pauseProjectAsync(String projectId) {
        Long pid = Long.parseLong(projectId);
        // 查询非终态事件
        List<DispatchEvent> events = dispatchEventRepository.list(
                new LambdaQueryWrapper<DispatchEvent>()
                        .eq(DispatchEvent::getProjectId, pid)
                        .notIn(DispatchEvent::getEventStatus,
                                ProjectEventStatusEnum.FINISHED,
                                ProjectEventStatusEnum.FAILED,
                                ProjectEventStatusEnum.CANCELLED));

        // 1) 停止 XXL-Job（fire-and-forget + 限流 + 超时）
        Semaphore jobPermits = new Semaphore(Math.min(TERMINATE_RPC_PERMITS,
                CollUtil.isEmpty(events) ? 1 : events.size()));
        List<CompletableFuture<Void>> jobFutures = eventTaskShutdownHelper.stopXxlJobsThrottled(events, jobPermits, projectId, "暂停");

        // 2) 事件状态 → PAUSED（分页批处理）
        eventTaskShutdownHelper.batchUpdateEventStatus(events, ProjectEventStatusEnum.PAUSED, "暂停");

        // 3) 5 步收尾（统一调用，DB 三表 + RPA 状态一致）：
        //    - 步骤 1（XXL-Job stop）已在上面 jobFutures 异步执行
        //    - 步骤 2: DispatchJobTask → CANCEL
        //    - 步骤 3: SystemTask → CANCEL
        //    - 步骤 4: SystemTaskLog → CANCEL
        //    - 步骤 5: rpaClient.cancelJob —— 按主表 rpaJobId 取消（取代旧的 IN_EXECUTION 过滤，避免漏触）
        cancelAllExecutingTaskChainDbOnly(projectId, "暂停");

        // 5) 设备状态差异化调整（不再粗暴全量重置 IDLE）：
        //    a) EXCEPTION  → 不动（保留异常标识，等运维手动恢复）
        //    b) ACTIVE/QUEUE → 按该设备本项目的 FAIL/TIMEOUT 任务数决定：
        //                      failCount >= 5 → EXCEPTION（坏机器标识，便于下次派单过滤）
        //                      failCount <  5 → IDLE（释放回设备池，等 continueProjectAsync 复用）
        //    c) 其他状态（IDLE/DISABLED）→ 不动
        //   设计动机：原来"全量重置 IDLE"导致：
        //     - EXCEPTION 被错误清除 → 下次派单又派到坏设备
        //     - UI 设备池闪烁（ACTIVE 突然全变 IDLE）
        //     - "继续"时徒增 RPC 重新激活
        //   ★ 改造：把 QUEUE（队列里、toDoTask 缓存未到 rpa）也按失败次数处理，
        //     任务派发链路完整：调度表任务维护 → 任务表维护 → 设备状态维护。
        adjustDeviceStatusOnPause(pid);

        // 5.5) ★ 清理 Redis 缓存：取消的设备也要清掉一级(task/)和二级(toDoTask/)缓存，
        //       避免下次 continueProject 时残留派发
        clearProjectTaskCachesFast(projectId);

        // 6) 停水位监控（内纯内存操作，开销极低）
        try {
            waterLevelTaskManager.stopMonitoring(pid);
        } catch (Exception e) {
            log.warn("暂停时停止水位监控异常, projectId={}", projectId, e);
        }
        // 暂停直播间人数监控 Job（与项目生命周期绑定）
        try {
            liveRoomViewerMonitorJob.pauseMonitoring(pid);
        } catch (Exception e) {
            log.warn("暂停时停止直播间人数监控异常, projectId={}", projectId, e);
        }
        // 暂停线索转化 Job（与项目生命周期绑定）
        try {
            clueConvertJobLifecycleManager.pauseClueJob(pid);
        } catch (Exception e) {
            log.warn("暂停时停止线索转化 Job 异常, projectId={}", projectId, e);
        }

        // 7) 合并 WS 推送：项目级，避免 5000 次 publishEvent
        eventPublisher.publishEvent(
                new DispatchEventChangedEvent(projectId, null));

        log.info("项目暂停异步清理完成, projectId={}, events={}, jobCalls={}, rpaCalls={}",
                projectId, CollUtil.isEmpty(events) ? 0 : events.size(),
                jobFutures.size());
    }

    /**
     * 暂停时差异化调整设备池状态：仅对 ACTIVE / QUEUE 设备按本项目 FAIL/TIMEOUT 任务数判定；
     * EXCEPTION / IDLE / DISABLED 不动。
     * <p>
     * 阈值与现有 {@code SystemTaskLogServiceImpl#cancelSystemTaskLog} 保持一致（{@code failCount >= 5}）。
     * <p>
     * ★ 修改：原本只处理 ACTIVE，现加入 QUEUE 状态设备（任务入队等待中的设备）。
     * 队列里的设备（{@code toDoTask} 缓存未到 rpa）也需要按失败次数决定最终状态。
     */
    private void adjustDeviceStatusOnPause(Long pid) {
        try {
            List<DispatchDevicePool> activeOrQueuePools = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, pid)
                            .in(DispatchDevicePool::getAccountStatus,
                                    ProjectAccountStatusEnum.ACTIVE,
                                    ProjectAccountStatusEnum.QUEUE));
            if (CollUtil.isEmpty(activeOrQueuePools)) {
                log.info("暂停: 项目下无 ACTIVE/QUEUE 设备, 跳过差异化调整, projectId={}", pid);
                return;
            }
            int exceptioned = 0, idled = 0;
            java.util.Map<String, Long> failCountByDevice = new java.util.LinkedHashMap<>();
            for (DispatchDevicePool pool : activeOrQueuePools) {
                if (pool.getDeviceId() == null) continue;
                long failCount = dispatchJobTaskRepository.getService().count(
                        new LambdaQueryWrapper<DispatchJobTask>()
                                .eq(DispatchJobTask::getProjectId, pid)
                                .eq(DispatchJobTask::getDeviceId, Long.valueOf(pool.getDeviceId()))
                                .and(w -> w.eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.FAIL)
                                        .or().eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.TIMEOUT)));
                failCountByDevice.put(pool.getDeviceId(), failCount);
                if (DeviceStatusService.targetByFailCount(failCount) == ProjectAccountStatusEnum.EXCEPTION) exceptioned++;
                else idled++;
            }
            // 仅 ACTIVE/QUEUE 行被改（乐观条件，两条 SQL）
            deviceStatusService.settleBatch(pid, failCountByDevice, true, null);
            log.info("暂停: ACTIVE/QUEUE 设备差异化调整完成, projectId={}, processed={}, →EXCEPTION={}, →IDLE={}",
                    pid, activeOrQueuePools.size(), exceptioned, idled);
        } catch (Exception e) {
            log.warn("暂停: 设备差异化调整异常, projectId={}", pid, e);
        }
    }

    /**
     * 事件暂停时差异化调整设备池状态：仅处理事件下的设备（避免污染其他事件占用的 ACTIVE 设备）。
     * <p>
     * 设备来源：
     * <ul>
     *   <li>事件下 IN_EXECUTION / BE_EXECUTED 任务的设备（刚被标 CANCEL）</li>
     *   <li>事件绑定设备表（{@code social_dispatch_event_device}）</li>
     * </ul>
     * 阈值与 {@link #adjustDeviceStatusOnPause} 一致：{@code failCount >= 5 → EXCEPTION}。
     * <p>
     * EXCEPTION / DISABLED 不动（保留坏机器标识）；IDLE 也不动（本来就是空闲的）。
     */
    private void adjustDevicesOnEventStop(Long eventId, Long projectId) {
        adjustDevicesOnEventStop(eventId, projectId, null);
    }

    /** onlyDeviceIds 非空时只处理这些设备（移出任务）。 */
    private void adjustDevicesOnEventStop(Long eventId, Long projectId, Set<String> onlyDeviceIds) {
        if (eventId == null || projectId == null) return;
        try {
            // 收集事件下的设备：1) 任务里的设备 2) 事件绑定设备表
            Set<String> deviceIds = new HashSet<>();
            List<DispatchJobTask> tasks = dispatchJobTaskRepository.list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, projectId)
                            .eq(DispatchJobTask::getEventId, eventId));
            for (DispatchJobTask t : tasks) {
                if (t.getDeviceId() != null) deviceIds.add(String.valueOf(t.getDeviceId()));
            }
            List<DispatchEventDevice> bindings = dispatchEventDeviceRepository.list(
                    new LambdaQueryWrapper<DispatchEventDevice>()
                            .eq(DispatchEventDevice::getProjectId, projectId)
                            .eq(DispatchEventDevice::getEventId, eventId));
            for (DispatchEventDevice d : bindings) {
                if (d.getDeviceId() != null) deviceIds.add(String.valueOf(d.getDeviceId()));
            }
            if (onlyDeviceIds != null) {
                deviceIds.retainAll(onlyDeviceIds);
            }
            if (deviceIds.isEmpty()) {
                log.info("事件暂停: 无设备需要调整, eventId={}", eventId);
                return;
            }

            // 只对 ACTIVE / QUEUE 状态的设备做调整（其他状态保留）
            List<DispatchDevicePool> pools = dispatchDevicePoolRepository.list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, projectId)
                            .in(DispatchDevicePool::getDeviceId, deviceIds)
                            .in(DispatchDevicePool::getAccountStatus,
                                    ProjectAccountStatusEnum.ACTIVE,
                                    ProjectAccountStatusEnum.QUEUE));
            if (CollUtil.isEmpty(pools)) {
                log.info("事件暂停: 设备均非 ACTIVE/QUEUE 状态, 跳过, eventId={}, deviceIds={}",
                        eventId, deviceIds.size());
                return;
            }

            int exceptioned = 0, idled = 0;
            java.util.Map<String, Long> failCountByDevice = new java.util.LinkedHashMap<>();
            for (DispatchDevicePool pool : pools) {
                if (pool.getDeviceId() == null) continue;
                long failCount = dispatchJobTaskRepository.getService().count(
                        new LambdaQueryWrapper<DispatchJobTask>()
                                .eq(DispatchJobTask::getProjectId, projectId)
                                .eq(DispatchJobTask::getDeviceId, Long.valueOf(pool.getDeviceId()))
                                .and(w -> w.eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.FAIL)
                                        .or().eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.TIMEOUT)));
                failCountByDevice.put(pool.getDeviceId(), failCount);
                if (DeviceStatusService.targetByFailCount(failCount) == ProjectAccountStatusEnum.EXCEPTION) exceptioned++;
                else idled++;
            }
            // 仅 ACTIVE/QUEUE 行被改（乐观条件，两条 SQL）
            deviceStatusService.settleBatch(projectId, failCountByDevice, true, eventId);
            log.info("事件暂停: 设备差异化调整完成, eventId={}, processed={}, →EXCEPTION={}, →IDLE={}",
                    eventId, pools.size(), exceptioned, idled);
        } catch (Exception e) {
            log.warn("事件暂停: 设备差异化调整异常, eventId={}", eventId, e);
        }
    }

    /**
     * 清理事件下设备的 Redis 一级（{@code task/{deviceIp}}）/二级（{@code toDoTask/{deviceIp}}）缓存。
     * <p>
     * 用途：{@link #stopEvent} 事件暂停时，事件下已 CANCEL 的任务可能仍残留在 Redis 队列，
     * 不清会导致后续 {@code continueEvent} 触发到过期任务或重放。
     * <p>
     * 与 {@link #clearProjectTaskCachesFast}（项目级，按 project_id 全量）的区别：
     * 本方法只清"事件下的设备"，避免影响同项目其他事件正在用的设备缓存。
     * 设备来源：
     * <ol>
     *     <li>事件下 IN_EXECUTION/BE_EXECUTED 任务里的设备（刚被标 CANCEL）</li>
     *     <li>事件绑定设备表（{@code social_dispatch_event_device}）</li>
     * </ol>
     *
     * @param eventId   事件 ID
     * @param projectId 项目 ID（用于回查设备 IP）
     */
    private void clearEventTaskCaches(Long eventId, Long projectId) {
        clearEventTaskCaches(eventId, projectId, null);
    }

    /** onlyDeviceIds 非空时只清这些设备的缓存（移出任务）。 */
    private void clearEventTaskCaches(Long eventId, Long projectId, Set<String> onlyDeviceIds) {
        if (eventId == null || projectId == null) {
            return;
        }
        long startMs = System.currentTimeMillis();
        try {
            Set<String> deviceIds = new HashSet<>();
            List<DispatchJobTask> tasks = dispatchJobTaskRepository.list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, projectId)
                            .eq(DispatchJobTask::getEventId, eventId));
            for (DispatchJobTask t : tasks) {
                if (t.getDeviceId() != null) deviceIds.add(String.valueOf(t.getDeviceId()));
            }
            List<DispatchEventDevice> bindings = dispatchEventDeviceRepository.list(
                    new LambdaQueryWrapper<DispatchEventDevice>()
                            .eq(DispatchEventDevice::getProjectId, projectId)
                            .eq(DispatchEventDevice::getEventId, eventId));
            for (DispatchEventDevice d : bindings) {
                if (d.getDeviceId() != null) deviceIds.add(String.valueOf(d.getDeviceId()));
            }
            if (onlyDeviceIds != null) {
                deviceIds.retainAll(onlyDeviceIds);
            }
            if (deviceIds.isEmpty()) {
                log.info("事件暂停: 无设备缓存可清, eventId={}", eventId);
                return;
            }

            List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, projectId)
                            .in(DispatchDevicePool::getDeviceId, deviceIds)
                            .select(DispatchDevicePool::getDeviceIp));
            Set<String> pureIps = pools.stream()
                    .map(DispatchDevicePool::getDeviceIp)
                    .filter(StrUtil::isNotBlank)
                    .map(ip -> ip.contains(":") ? ip.split(":")[0] : ip)
                    .collect(Collectors.toSet());
            if (pureIps.isEmpty()) {
                log.info("事件暂停: 设备未配置 IP, 无缓存可清, eventId={}, deviceIds={}",
                        eventId, deviceIds.size());
                return;
            }

            List<String> keys = new ArrayList<>(pureIps.size() * 2);
            for (String ip : pureIps) {
                keys.add("task/" + ip);
                keys.add("toDoTask/" + ip);
            }
            Long deleted = redisTemplate.delete(keys);
            log.info("事件暂停: 缓存清理完成, eventId={}, 设备数={}, 删除键数={}",
                    eventId, pureIps.size(), deleted);
        } catch (Exception e) {
            log.warn("事件暂停: 缓存清理异常, eventId={}", eventId, e);
        }
        log.info("事件暂停: 缓存清理耗时={}ms, eventId={}", System.currentTimeMillis() - startMs, eventId);
    }

    /**
     * 项目继续（高性能版）
     * <p>
     * 同步段：项目状态校验 + 状态 → EXECUTING + 写真最后活跃时间，立即返回。
     * 异步段（{@link #continueProjectAsync}）：遍历 PAUSED 事件，按状态机分类重新启用：
     * <ul>
     *     <li>endTime &lt; now → 跳过（过期）</li>
     *     <li>NOT_STARTED 且 jobId 存在 → 直接 start（与 addEvent 起脚点一致：addEvent 已创建并 stop 过 job）</li>
     *     <li>NOT_STARTED 且 jobId 为空 → create  （这是同个目量下较少出现的场景）</li>
     *     <li>PAUSED / STARTED → remove 旧 job + recreateXxlJob(now) + executeEvent （保证马上能调度剩余设备）</li>
     * </ul>
     *
     * @param projectId 项目ID
     */
    @Override
    public void continueProject(String projectId) {
        if (StrUtil.isBlank(projectId)) {
            throw new BusinessException("projectId 不能为空");
        }
        DispatchProject project = dispatchProjectRepository.getById(projectId);
        if (ObjectUtil.isEmpty(project)) {
            throw new BusinessException("项目不存在");
        }

        // 状态守卫：只允许 PAUSED 继续（其它状态不改状态、不重复调度）
        if (project.getProjectStatus() != ProjectStatusEnum.PAUSED) {
            log.warn("项目非暂停状态，禁止继续, projectId={}, status={}", projectId, project.getProjectStatus());
            throw new BusinessException(I18nUtils.getMessage("dispatch.project.continue.status.invalid"));
        }

        // 项目级 endTime 校验：过期项目直接拒绝（不改状态、不调度）
        LocalDateTime now = LocalDateTime.now();
        if (project.getEndTime() != null && project.getEndTime().isBefore(now)) {
            log.warn("项目已过期，禁止继续, projectId={}, endTime={}", projectId, project.getEndTime());
            throw new BusinessException("项目已过期，无法继续");
        }

        project.setProjectStatus(ProjectStatusEnum.EXECUTING);
        dispatchProjectRepository.getService().updateById(project);

        // 项目最后活跃时间，供 ProjectAutoTerminateJob 增量累积运行秒数使用
        dispatchCacheRepository.setLastActive(project.getId(), now);

        // ============ 异步段：丢到线程池后台跑 ============
        eventExecutionExecutor.execute(() -> {
            try {
                continueProjectAsync(String.valueOf(project.getId()), now);
            } catch (Exception e) {
                log.error("项目继续: 异步处理异常, projectId={}", projectId, e);
            }
        });
    }

    /**
     * 项目继续的异步主体：按状态机分类启动事件 Job + 合并 WS 推送。
     */
    private void continueProjectAsync(String projectId, LocalDateTime now) {
        Long pid = Long.parseLong(projectId);

        // 恢复直播间人数监控 Job（与项目生命周期绑定）
        try {
            liveRoomViewerMonitorJob.resumeMonitoring(pid);
        } catch (Exception e) {
            log.warn("项目继续: 恢复直播间人数监控异常, projectId={}", projectId, e);
        }
        // 恢复水位监控（与项目生命周期绑定）
        // ★ 与 pauseProjectAsync 中的 stopMonitoring 对称：
        //   暂停时内存 Map 里的 ScheduledFuture 被移除，开启后必须重新注册，否则水位监控永久失效。
        //   startMonitoring 内部有 tasks.containsKey 幂等检查，重复调用安全。
        try {
            waterLevelTaskManager.startMonitoring(pid);
        } catch (Exception e) {
            log.warn("项目继续: 恢复水位监控异常, projectId={}", projectId, e);
        }
        // 恢复线索转化 Job（与项目生命周期绑定）
        try {
            clueConvertJobLifecycleManager.resumeClueJob(pid);
        } catch (Exception e) {
            log.warn("项目继续: 恢复线索转化 Job 异常, projectId={}", projectId, e);
        }

        // 查所有非终态事件，仅需 PAUSED / NOT_STARTED / STARTED 三种
        List<DispatchEvent> pendingEvents = dispatchEventRepository.list(
                new LambdaQueryWrapper<DispatchEvent>()
                        .eq(DispatchEvent::getProjectId, pid)
                        .notIn(DispatchEvent::getEventStatus,
                                ProjectEventStatusEnum.FINISHED,
                                ProjectEventStatusEnum.FAILED,
                                ProjectEventStatusEnum.CANCELLED));

        if (CollUtil.isEmpty(pendingEvents)) {
            // 合并 WS 推送后返回
            eventPublisher.publishEvent(new DispatchEventChangedEvent(projectId, null));
            log.info("项目继续: 无待启用事件, projectId={}", projectId);
            return;
        }

        // RPC 限流：START/RECREATE XXL-Job 远高于一般接口，避免瞬时风暴
        Semaphore rpcPermits = new Semaphore(Math.min(TERMINATE_RPC_PERMITS, pendingEvents.size()));

        for (DispatchEvent event : pendingEvents) {
            // 过期事件：跳过（状态保持 PAUSED，不千予调度）
            if (event.getEndTime() != null && event.getEndTime().isBefore(now)) {
                log.warn("项目继续跳过已过期事件, eventId={}, endTime={}", event.getId(), event.getEndTime());
                continue;
            }

            // 事件尚未到开始时间：不立即派单，仅把状态回置为 NOT_STARTED，由 XXL-Job 在 cron 到点时自动调度。
            // B2：暂停时该事件的 Job 已被 stop，这里必须重新 start（Job 缺失则按 startTime 重建），否则到点永不触发。
            if (event.getStartTime() != null && event.getStartTime().isAfter(now)) {
                if (event.getEventStatus() != ProjectEventStatusEnum.NOT_STARTED) {
                    event.setEventStatus(ProjectEventStatusEnum.NOT_STARTED);
                    try {
                        dispatchEventRepository.getService().updateById(event);
                    } catch (Exception ex) {
                        log.warn("项目继续: 事件状态回置NOT_STARTED异常, eventId={}", event.getId(), ex);
                    }
                }
                restartFutureEventJob(event, projectId);
                log.info("项目继续: 事件尚未到开始时间, 跳过立即派单, projectId={}, eventId={}, startTime={}",
                        projectId, event.getId(), event.getStartTime());
                continue;
            }

            if (!rpcPermits.tryAcquire()) {
                continue;
            }
            try {
                DispatchEvent finalEvent = event;
                CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                    try {
                        continueSingleEventRobust(finalEvent, projectId, now);
                    } catch (Exception e) {
                        log.error("项目继续处理事件异常, eventId={}", finalEvent.getId(), e);
                    }
                }, eventExecutionExecutor);
                try {
                    future.get(TERMINATE_RPC_TIMEOUT_MS * 2L, TimeUnit.MILLISECONDS);
                } catch (TimeoutException te) {
                    log.warn("项目继续: 单事件超时, eventId={}", event.getId());
                } catch (ExecutionException | InterruptedException e) {
                    throw new RuntimeException(e);
                }
            } finally {
                rpcPermits.release();
            }
        }

        // 合并 WS 推送：项目级，一次
        eventPublisher.publishEvent(new DispatchEventChangedEvent(projectId, null));
        log.info("项目继续异步完成, projectId={}, events={}", projectId, pendingEvents.size());
    }

    /**
     * 项目继续：单事件状态机分类处理（带健壮性补全）。
     * <p>
     * 状态机决策表（project=EXECUTING，event=PAUSED/NOT_STARTED/STARTED）：
     * <ul>
     *     <li>endTime &lt; now → 跳过（已在 continueProjectAsync 里前置过滤）</li>
     *     <li>status=NOT_STARTED 且 jobId != null → {@code start(jobId)}
     *         （addEvent 中创建 stop 过，暂停后仍保留 jobId）</li>
     *     <li>status=NOT_STARTED 且 jobId == null 且 startTime != null →
     *         {@code recreateXxlJob(event, startTime)}</li>
     *     <li>status=NOT_STARTED 且 jobId == null 且 startTime == null →
     *         默给默认值 now，走 recreateXxlJob(event, now)</li>
     *     <li>status=STARTED / PAUSED → remove 旧 jobId + recreate(now) + executeEvent （立刻调度剩余设备）</li>
     * </ul>
     */
    private void continueSingleEventRobust(DispatchEvent event, String projectId, LocalDateTime now) {
        ProjectEventStatusEnum status = event.getEventStatus();
        Integer oldJobId = event.getJobId();

        if (ProjectEventStatusEnum.NOT_STARTED == status) {
            // 未开始：优先启动旧 job（addEvent 路径）；无 job 才重建
            // 前提：addEvent 时 scheduleConf === CronUtils.toCronExpression(event.startTime)，
            //   pauseProjectAsync 不变更 scheduleConf；CallfansJobService 无读 API，
            //   这里信任上述不变量直接 start()。若 startTime > now 由入口过滤保证不会被触发。
            if (oldJobId != null) {
                try {
                    callfansJobService.start(oldJobId);
                    log.info("项目继续: NOT_STARTED 事件Job启动, projectId={}, eventId={}, jobId={}",
                            projectId, event.getId(), oldJobId);
                } catch (Exception ex) {
                    log.warn("项目继续: NOT_STARTED 事件Job启动失败, 转为重建, projectId={}, eventId={}, jobId={}",
                            projectId, event.getId(), oldJobId, ex);
                    removeJobQuietly(oldJobId);
                    LocalDateTime cron = event.getStartTime() != null ? event.getStartTime() : now;
                    recreateXxlJob(event, cron);
                }
            } else {
                if (event.getStartTime() == null) {
                    log.warn("项目继续: NOT_STARTED 事件无startTime无jobId, 无法重建cron, 跳过, eventId={}", event.getId());
                    return;
                }
                recreateXxlJob(event, event.getStartTime());
                log.info("项目继续: NOT_STARTED 事件新建Job, projectId={}, eventId={}, startTime={}",
                        projectId, event.getId(), event.getStartTime());
            }
            return;
        }

        // PAUSED / STARTED：remove oldJobId + 重建 + 立即执行
        removeJobQuietly(oldJobId);

        // 状态：STARTED。如果原本是 PAUSED，走该分支会被覆盖为 STARTED；这次是合理的（被恢复）
        event.setEventStatus(ProjectEventStatusEnum.STARTED);
        try {
            dispatchEventRepository.getService().updateById(event);
        } catch (Exception ex) {
            log.warn("项目继续: 事件状态置STARTED异常, eventId={}", event.getId(), ex);
        }

        recreateXxlJob(event, now);
        try {
            eventExecutionService.executeEvent(event.getId(), EventTypeEnum.EVENT);
            log.info("项目继续: 恢复事件为执行中, projectId={}, eventId={}", projectId, event.getId());
        } catch (Exception ex) {
            log.error("项目继续: executeEvent 异常, eventId={}", event.getId(), ex);
        }
    }

    /** 未到点事件的 Job 恢复：有 jobId → start（失败则 remove 后按 startTime 重建）；无 jobId → 按 startTime 重建。 */
    private void restartFutureEventJob(DispatchEvent event, String projectId) {
        Integer jobId = event.getJobId();
        if (jobId != null) {
            try {
                callfansJobService.start(jobId);
                log.info("项目继续: 未到点事件Job已重新启动, projectId={}, eventId={}, jobId={}", projectId, event.getId(), jobId);
                return;
            } catch (Exception ex) {
                log.warn("项目继续: 未到点事件Job启动失败, 转为重建, projectId={}, eventId={}, jobId={}",
                        projectId, event.getId(), jobId, ex);
                removeJobQuietly(jobId);
            }
        }
        recreateXxlJob(event, event.getStartTime());
    }

    /**
     * 安全 remove XXL-Job（先生效与否不影响后续 recreateXxlJob）
     */
    private void removeJobQuietly(Integer jobId) {
        if (jobId == null) {
            return;
        }
        try {
            callfansJobService.remove(jobId);
        } catch (Exception e) {
            log.warn("移除 XXL-Job 异常, jobId={}", jobId, e);
        }
    }

    /**
     * 清空项目事件
     *
     * @param projectId 项目ID
     */
    @Override
    public void clearEvent(String projectId) {
        List<DispatchEvent> events = dispatchEventRepository.getService().list(
                new LambdaQueryWrapper<DispatchEvent>()
                        .eq(DispatchEvent::getProjectId, projectId));
        if (CollUtil.isEmpty(events)) {
            return;
        }

        // B5：对每个事件执行完整收尾（单个失败不影响其余，汇总记录）
        List<Long> failedEventIds = new ArrayList<>();
        for (DispatchEvent event : events) {
            try {
                cleanupEventBeforeDelete(event, "一键清空");
            } catch (Exception e) {
                failedEventIds.add(event.getId());
                log.error("一键清空: 事件收尾失败(继续其余), eventId={}", event.getId(), e);
            }
        }
        if (!failedEventIds.isEmpty()) {
            log.warn("一键清空: 部分事件收尾失败, projectId={}, failed={}/{}, eventIds={}",
                    projectId, failedEventIds.size(), events.size(), failedEventIds);
        }

        eventSideEffects.pushUndoSnapshot(events);

        List<Long> eventIds = events.stream().map(DispatchEvent::getId).toList();
        log.info("第十九个删除标记: 一键清空-删除所有事件 projectId={}, eventIds={}", projectId, eventIds);
        dispatchEventRepository.getService().removeBatchByIds(events);
        log.info("第二十个删除标记: 一键清空-删除事件策略 eventIds={}", eventIds);
        eventStrategyRepository.getService().remove(
                new LambdaQueryWrapper<EventStrategy>().in(EventStrategy::getEventId, eventIds));
        log.info("第二十一个删除标记: 一键清空-删除事件设备绑定 eventIds={}", eventIds);
        dispatchEventDeviceRepository.getService().remove(
                new LambdaQueryWrapper<DispatchEventDevice>().in(DispatchEventDevice::getEventId, eventIds));
        removeTopicRowsByEventIds(eventIds);

        log.info("一键清空事件完成, projectId={}, count={}", projectId, events.size());

        eventPublisher.publishEvent(new DispatchEventChangedEvent(projectId));
    }

    /**
     * 屏幕霸屏：根据事件下话题绑定的设备立即派单（不走节奏）。
     * <p>
     * 设备选取逻辑：聚合所有 topic.deviceId 非空的设备 → 只对这些设备派单（按话题内容 fire）。
     * 强绑设备数 = N → 立即派 N 个 device 的 dispatch_content。
     *
     * @param dto 事件ID
     */
    @Override
    public void screenDominance(DispatchEventDelDTO dto) {
        if (StrUtil.isBlank(dto.getEventId())) {
            return;
        }

        // ★ 幂等保护：同一 eventId + topicId 在 30 秒内只派一次，防止前端双击 / 状态机重试
        //    重复触发导致同事件多次派单（数据上变成 4 台设备 × 2 = 8 条任务）。
        String fireKey = dto.getEventId() + "|" + (dto.getTopicId() == null ? "" : dto.getTopicId());
        long now = System.currentTimeMillis();
        Long lastFire = screenDominanceFires.get(fireKey);
        if (lastFire != null && (now - lastFire) < SCREEN_DOMINANCE_IDEMPOTENCY_WINDOW_MS) {
            log.warn("霸屏派单被幂等拦截, eventId={}, topicId={}, 距上次触发 {}ms",
                    dto.getEventId(), dto.getTopicId(), now - lastFire);
            return;
        }
        screenDominanceFires.put(fireKey, now);

        DispatchEvent dispatchEvent = dispatchEventRepository.getById(dto.getEventId());
        if (ObjectUtil.isEmpty(dispatchEvent)) {
            return;
        }

        // 事件已 FINISHED / FAILED / CANCELLED 时直接跳过，避免对已死事件重复派单。
        ProjectEventStatusEnum currentStatus = dispatchEvent.getEventStatus();
        if (currentStatus == ProjectEventStatusEnum.FINISHED
                || currentStatus == ProjectEventStatusEnum.FAILED
                || currentStatus == ProjectEventStatusEnum.CANCELLED) {
            log.warn("霸屏开始: 事件已结束, 跳过派单, eventId={}, status={}",
                    dispatchEvent.getId(), currentStatus);
            return;
        }

        // ★ 关键顺序：先在原始 event 上算好派单次数，再去改 event。
        //    用户原话："在修改事件前计算这个执行次数，然后传给内容执行"——
        //    periodMinutes = (endTime - startTime) / 60 用的是 DB 原始时间，
        //    如果先改了 startTime 再算，diff 可能<=0 fallback 到 10，导致多发。
        //    算完拿到 precomputedFires 后，下一步才允许改 event.startTime / status。
        Integer precomputedFires = computeScreenDominanceFires(dispatchEvent, dto.getTopicId());
        if (precomputedFires == null || precomputedFires <= 0) {
            log.warn("霸屏派单: 派单次数计算结果<=0, eventId={}, topicId={}",
                    dispatchEvent.getId(), dto.getTopicId());
            return;
        }
        log.info("霸屏开始: 派单次数已计算, eventId={}, topicId={}, fires={}",
                dispatchEvent.getId(), dto.getTopicId(), precomputedFires);

        // 1) 霸屏开始：事件置 STARTED + 时间平移。
        //    时间修改逻辑（startTime=NOW、endTime=原周期平移）已下沉到 updateEvent，
        //    此处构造一个带 isScreenDominance=true 的 DTO 调用 updateEvent，
        //    复用单一路径，避免两处代码漂移。
        //    updateEvent 内部会：
        //      - 把 startTime 拨到 NOW（不论原值在过去还是未来）
        //      - 按原 duration 平移 endTime，保持窗口长度不变
        //      - 把 NOT_STARTED / PAUSED 状态置为 STARTED
        DispatchEventUpdateDTO updateDto = new DispatchEventUpdateDTO();
        updateDto.setEventId(dto.getEventId());
        updateDto.setIsScreenDominance(true);
        updateEvent(updateDto);

        // ★ updateEvent 内部重新加载了 event，修改的是另一个内存对象，
        //   此处必须重新拉一次，让 dispatchEvent 内存中的 startTime/endTime/status
        //   与 DB 同步（平移后的新窗口），否则 runContentStrategyImmediate 用的还是旧时间。
        DispatchEvent refreshedEvent = dispatchEventRepository.getById(dto.getEventId());
        if (ObjectUtil.isNotEmpty(refreshedEvent)) {
            dispatchEvent = refreshedEvent;
        }

        // 2) 标记 CONTENT_STRATEGY. isFullScreen = true
        EventStrategy strategy = eventStrategyRepository.getService().getOne(
                new LambdaQueryWrapper<EventStrategy>()
                        .eq(EventStrategy::getEventId, dispatchEvent.getId())
                        .eq(EventStrategy::getStrategyType, EventStrategyEnum.CONTENT_STRATEGY));
        if (strategy != null) {
            strategy.setIsFullScreen(true);
            eventStrategyRepository.getService().updateById(strategy);
        }
        // 记录正在霸屏的话题 id（仅展示用；用户传入的 topicId，空则不记）
        try {
            if (StrUtil.isNotBlank(dto.getTopicId())) {
                redisTemplate.opsForValue().set(SCREEN_DOMINANCE_TOPIC_KEY_PREFIX + dispatchEvent.getId(),
                        dto.getTopicId(), 24, java.util.concurrent.TimeUnit.HOURS);
            }
        } catch (Exception e) {
            log.warn("记录霸屏话题 id 失败(忽略), eventId={}", dispatchEvent.getId(), e);
        }

        // 3) 立即派单（用预算好的 fires，不再重算）
        //    注意：updateEvent 之后 dispatchEvent 在内存中的 startTime/endTime/status 已被刷新，
        //    runContentStrategyImmediate 用的是已平移后的新窗口，与霸屏语义一致。
        DispatchProject project = dispatchProjectRepository.getById(String.valueOf(dispatchEvent.getProjectId()));
        if (project == null) {
            log.warn("霸屏派单: 项目不存在, projectId={}", dispatchEvent.getProjectId());
            return;
        }
        eventExecutionService.runContentStrategyImmediate(dispatchEvent, project, dto.getTopicId(), precomputedFires);
    }

    /**
     * 在修改事件前计算霸屏本话题的派单次数（用 event 原始的 startTime/endTime）。
     * <p>
     * 公式：{@code fires = floor(density × periodMinutes × topicRatio / 100)}
     * <ul>
     *   <li>{@code density} = {@link DispatchTopic#getInteractionIntimacy()}（每分钟互动次数）</li>
     *   <li>{@code periodMinutes} = (endTime - startTime) / 60（默认 10 分钟兜底）</li>
     *   <li>{@code topicRatio} = {@link DispatchTopic#getTopicRatio()}（百分比 0-100）</li>
     * </ul>
     * 用户原话："social_dispatch_topic根据话题表能拿到话题占比，能拿到互动密度，
     * 根据事件能拿到周期"——
     * 互动密度（{@code interaction_intimacy}）和话题占比（{@code topic_ratio}）都查话题表；
     * 周期从事件的 {@code startTime/endTime} 算。
     * 传 {@code topicId}（{@code social_dispatch_topic.id} 主键字符串）锁定单话题；
     * 传 null/空时按 {@code topicRatio} 最高的话题算。
     */
    private Integer computeScreenDominanceFires(DispatchEvent event, String topicId) {
        if (event == null) return null;
        Long eventId = event.getId();
        List<DispatchTopic> allTopics = dispatchTopicRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopic>().eq(DispatchTopic::getEventId, eventId));
        if (CollUtil.isEmpty(allTopics)) {
            log.warn("霸屏派单[计算fires]: 事件 {} 下无话题", eventId);
            return null;
        }
        // 锁定单话题（按主键匹配，兼容业务 topicId 字符串）
        DispatchTopic lockedTopic = null;
        if (StrUtil.isNotBlank(topicId)) {
            Long pk = parseLongSilent(topicId);
            if (pk != null) {
                lockedTopic = allTopics.stream()
                        .filter(t -> pk.equals(t.getId())).findFirst().orElse(null);
            }
            if (lockedTopic == null) {
                lockedTopic = allTopics.stream()
                        .filter(t -> topicId.equals(t.getTopicId())).findFirst().orElse(null);
            }
        } else {
            lockedTopic = allTopics.stream()
                    .filter(t -> t.getTopicRatio() != null && t.getTopicRatio() > 0)
                    .max(Comparator.comparingInt(DispatchTopic::getTopicRatio))
                    .orElse(null);
        }
        if (lockedTopic == null) {
            log.warn("霸屏派单[计算fires]: 事件 {} 下未找到 topicId={} 的主话题", eventId, topicId);
            return null;
        }
        int ratio = (lockedTopic.getTopicRatio() != null && lockedTopic.getTopicRatio() > 0)
                ? lockedTopic.getTopicRatio() : 0;
        if (ratio <= 0) {
            log.warn("霸屏派单[计算fires]: 主话题 topicRatio<=0, eventId={}, topicId={}",
                    eventId, lockedTopic.getTopicId());
            return null;
        }
        // ★ 互动密度从话题表 interaction_intimacy 取，不是从 event.taskData 取
        int density = (lockedTopic.getInteractionIntimacy() != null && lockedTopic.getInteractionIntimacy() > 0)
                ? lockedTopic.getInteractionIntimacy() : DEFAULT_INTERACTION_DENSITY_INT;
        int periodMinutes = resolveScreenDominancePeriodMinutesForEvent(event);
        int fires = (int) Math.floor((double) density * periodMinutes * ratio / 100.0);
        log.info("霸屏派单[计算fires·修改事件前], eventId={}, 主topicId={}, density={}条/min, period={}min, ratio={}%, fires={}",
                eventId, lockedTopic.getTopicId(), density, periodMinutes, ratio, fires);
        return fires;
    }

    /**
     * 复用 ContentScheduleService 的逻辑：解析事件周期（用 event 原始 startTime/endTime）
     */
    private int resolveScreenDominancePeriodMinutesForEvent(DispatchEvent event) {
        if (event != null && event.getStartTime() != null && event.getEndTime() != null) {
            long sec = Duration.between(event.getStartTime(), event.getEndTime()).getSeconds();
            if (sec > 0) return Math.max(1, (int) (sec / 60));
        }
        return 10;
    }

    private static Long parseLongSilent(String s) {
        if (s == null) return null;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException ignore) {
            return null;
        }
    }

    @Override
    public void cancelScreenDominance(DispatchEventDelDTO dto) {
        // 取消霸屏 = 清理幂等键，让后续可以再次触发同一话题的霸屏
        if (dto != null && StrUtil.isNotBlank(dto.getEventId())) {
            String topic = dto.getTopicId() == null ? "" : dto.getTopicId();
            screenDominanceFires.remove(dto.getEventId() + "|" + topic);
        }
        if (StrUtil.isBlank(dto.getEventId())) {
            return;
        }
        DispatchEvent event = dispatchEventRepository.getById(dto.getEventId());
        if (event == null) {
            log.warn("事件不存在, eventId={}", dto.getEventId());
            return;
        }

        // 停止该事件下所有正在执行的RPA任务
        List<DispatchJobTask> tasks = dispatchJobTaskRepository.list(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getEventId, event.getId())
                        .eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION));
        if (CollUtil.isNotEmpty(tasks)) {
            for (DispatchJobTask task : tasks) {
                eventTaskShutdownHelper.cancelRpaJob(task, "取消霸屏");
            }
        }

        // 重置霸屏状态
        EventStrategy strategy = eventStrategyRepository.getService().getOne(
                new LambdaQueryWrapper<EventStrategy>()
                        .eq(EventStrategy::getEventId, event.getId())
                        .eq(EventStrategy::getStrategyType, EventStrategyEnum.CONTENT_STRATEGY));
        if (strategy != null) {
            strategy.setIsFullScreen(false);
            eventStrategyRepository.getService().updateById(strategy);
            log.info("取消霸屏-重置霸屏状态: eventId={}", event.getId());
        }
        try {
            redisTemplate.delete(SCREEN_DOMINANCE_TOPIC_KEY_PREFIX + event.getId());
        } catch (Exception e) {
            log.warn("取消霸屏-清理霸屏话题记录失败(忽略), eventId={}", event.getId(), e);
        }
    }

    /**
     * 检测标签设备
     *
     * @param dto 参数
     */
    @Override
    public boolean checkLabelDevice(DispatchCheckLabelDTO dto) {
        return devicePoolQueryService.checkLabelDevice(dto);
    }

    @Override
    public List<DevicePoolLabelVO> queryDevicePoolLabel(ProjectDelOrQueryDTO dto) {
        return devicePoolQueryService.queryDevicePoolLabel(dto);
    }

    /**
     * 新增事件的风控策略：请求显式给的键优先；DTO 里 actionFailureRate 为 null、
     * deviceExclusion / abnormalDeviceRecord 为 DTO 默认值 true 时视为「未显式给出」，改取项目默认
     * （无项目默认则保持原有常量默认）。局限：显式传 true 与 DTO 默认 true 无法区分。
     */
    private Map<String, Object> buildRiskStrategyWithProjectDefault(DispatchEventAddDTO dto,
                                                                     Map<String, Object> projectDefault) {
        Map<String, Object> explicit = EventEditPlanner.buildRiskStrategy(dto);
        Object base = projectDefault == null ? null : projectDefault.get(ProjectStrategyPolicy.RISK);
        if (!(base instanceof Map<?, ?> bm) || bm.isEmpty()) {
            return explicit;
        }
        if (dto.getActionFailureRate() == null) {
            explicit.remove("actionFailureRate");
        }
        if (Boolean.TRUE.equals(dto.getDeviceExclusion()) && bm.containsKey("deviceExclusion")) {
            explicit.remove("deviceExclusion");
        }
        if (Boolean.TRUE.equals(dto.getAbnormalDeviceRecord()) && bm.containsKey("abnormalDeviceRecord")) {
            explicit.remove("abnormalDeviceRecord");
        }
        return ProjectStrategyPolicy.overlay(base, explicit, ProjectStrategyPolicy.RISK);
    }

    @Override
    public Map<String, Object> queryProjectStrategy(String projectId) {
        DispatchProject project = requireProject(projectId);
        return ProjectStrategyPolicy.resolveForQuery(
                ProjectStrategyPolicy.parse(project.getDefaultStrategy(), objectMapper));
    }

    @Override
    public void saveProjectStrategy(String projectId, Map<String, Object> strategy) {
        DispatchProject project = requireProject(projectId);
        Map<String, Object> clean = ProjectStrategyPolicy.sanitize(strategy);
        String json;
        try {
            json = objectMapper.writeValueAsString(clean);
        } catch (Exception e) {
            throw new BusinessException("项目默认策略序列化失败: " + e.getMessage());
        }
        DispatchProject patch = new DispatchProject();
        patch.setId(project.getId());
        patch.setDefaultStrategy(json);
        dispatchProjectRepository.getService().updateById(patch);
    }

    private DispatchProject requireProject(String projectId) {
        DispatchProject project = StrUtil.isBlank(projectId) ? null
                : dispatchProjectRepository.getService().getById(projectId);
        if (project == null) {
            throw new BusinessException("项目不存在");
        }
        return project;
    }

    // ====================================================================== 复制项目

    /**
     * 复制项目：基础配置 + 设备池 + 项目级默认策略 + 水位配置 + 时间轴事件（含话题池、设备绑定、三类策略）。
     * <ul>
     *     <li>新项目状态 CONFIGURING；不复制 executionStartTime / executedSeconds / monitor/clue/water JobId 等运行时数据；</li>
     *     <li>autoStart 复制；但源项目 startTime 已过去时置 false（否则新项目会在 1 分钟内被 ProjectAutoStartJob 立即启动一批过期事件）；</li>
     *     <li>设备池：DISABLED 保持，其余一律 IDLE，operationNum 清零；</li>
     *     <li>事件：状态 NOT_STARTED，时间整体平移使「最早事件开始时间 = 新项目 startTime」（项目 startTime 为空则不平移）；
     *         不复制运行统计 / 评论记录 / 任务日志；XXL-Job 以 stop 状态新建（新项目 start() 时由 startPendingEventJobs 启动，
     *         建 Job 失败不影响复制，start 时会按 startTime 重建）；</li>
     *     <li>非事务：任一步失败尽力清理已建的新项目及子数据，再抛 BusinessException。</li>
     * </ul>
     */
    @Override
    public String copyProject(String projectId, String projectName) {
        DispatchProject src = requireProject(projectId);
        String newName = resolveCopyName(src.getProjectName(), projectName);

        DispatchProject copy = new DispatchProject();
        copy.setProjectName(newName);
        copy.setBusiness(src.getBusiness());
        copy.setAppId(src.getAppId());
        copy.setAppName(src.getAppName());
        copy.setTargetUrl(src.getTargetUrl());
        copy.setAnchorId(src.getAnchorId());
        copy.setAnchorName(src.getAnchorName());
        copy.setAudienceListCapture(src.getAudienceListCapture());
        copy.setCommentUserCapture(src.getCommentUserCapture());
        copy.setLiveRoomOverCountdownMinutes(src.getLiveRoomOverCountdownMinutes() != null
                ? src.getLiveRoomOverCountdownMinutes() : 15);
        copy.setStartTime(src.getStartTime());
        copy.setEndTime(src.getEndTime());
        copy.setPriority(src.getPriority());
        copy.setDeviceScope(src.getDeviceScope());
        copy.setDefaultStrategy(src.getDefaultStrategy());
        copy.setProjectStatus(ProjectStatusEnum.CONFIGURING);
        boolean startInPast = src.getStartTime() != null && !src.getStartTime().isAfter(LocalDateTime.now());
        copy.setAutoStart(Boolean.TRUE.equals(src.getAutoStart()) && !startInPast);

        List<Long> newEventIds = new ArrayList<>();
        List<Integer> newJobIds = new ArrayList<>();
        Long newProjectId = null;
        try {
            dispatchProjectRepository.getService().save(copy);
            newProjectId = copy.getId();
            Long srcId = src.getId();

            copyDevicePool(srcId, newProjectId);
            copyWaterLevelConfig(srcId, newProjectId);
            copyEvents(srcId, copy, newEventIds, newJobIds);

            if (copy.getBusiness() != null && copy.getBusiness().isLiveRoomLike()) {
                try {
                    liveRoomViewerMonitorJob.startMonitoring(newProjectId);
                } catch (Exception e) {
                    log.warn("复制项目: 启动直播间人数监控异常, projectId={}", newProjectId, e);
                }
            }
            log.info("复制项目完成: src={}, new={}, events={}", srcId, newProjectId, newEventIds.size());
            return String.valueOf(newProjectId);
        } catch (Exception e) {
            log.error("复制项目失败，尽力清理半成品, src={}, newProjectId={}", projectId, newProjectId, e);
            cleanupFailedCopy(newProjectId, newEventIds, newJobIds);
            if (e instanceof BusinessException be) {
                throw be;
            }
            throw new BusinessException("复制项目失败: " + e.getMessage());
        }
    }

    private String resolveCopyName(String srcName, String requested) {
        if (StrUtil.isNotBlank(requested)) {
            String n = requested.trim();
            if (projectNameExists(n)) {
                throw new BusinessException(I18nUtils.getMessage("dispatch.project.name.duplicate"));
            }
            return n;
        }
        String base = (srcName == null ? "" : srcName) + "-副本";
        String candidate = base;
        for (int i = 2; projectNameExists(candidate) && i < 1000; i++) {
            candidate = base + i;
        }
        return candidate;
    }

    private boolean projectNameExists(String name) {
        return dispatchProjectRepository.getService().count(
                new LambdaQueryWrapper<DispatchProject>().eq(DispatchProject::getProjectName, name)) > 0;
    }

    private void copyDevicePool(Long srcProjectId, Long newProjectId) {
        List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>().eq(DispatchDevicePool::getProjectId, srcProjectId));
        if (CollUtil.isEmpty(pools)) {
            return;
        }
        List<DispatchDevicePool> copies = new ArrayList<>();
        for (DispatchDevicePool p : pools) {
            DispatchDevicePool n = new DispatchDevicePool();
            n.setProjectId(newProjectId);
            n.setDeviceId(p.getDeviceId());
            n.setDeviceIp(p.getDeviceIp());
            n.setAccountId(p.getAccountId());
            n.setAccountName(p.getAccountName());
            n.setAccountStatus(p.getAccountStatus() == ProjectAccountStatusEnum.DISABLED
                    ? ProjectAccountStatusEnum.DISABLED : ProjectAccountStatusEnum.IDLE);
            n.setOperationNum(0);
            copies.add(n);
        }
        dispatchDevicePoolRepository.getService().saveBatch(copies);
    }

    private void copyWaterLevelConfig(Long srcProjectId, Long newProjectId) {
        DispatchWaterLevelConfig cfg = dispatchWaterLevelConfigRepository.getService().getOne(
                new LambdaQueryWrapper<DispatchWaterLevelConfig>()
                        .eq(DispatchWaterLevelConfig::getProjectId, srcProjectId).last("LIMIT 1"));
        if (cfg == null) {
            return;
        }
        DispatchWaterLevelConfig n = new DispatchWaterLevelConfig();
        n.setProjectId(newProjectId);
        n.setSlope(cfg.getSlope());
        n.setProgramId(cfg.getProgramId());
        n.setEntryMode(cfg.getEntryMode());
        n.setPeak(cfg.getPeak());
        dispatchWaterLevelConfigRepository.getService().save(n);
        List<DispatchWaterLevelConfigDet> dets = dispatchWaterLevelConfigDetRepository.getService().list(
                new LambdaQueryWrapper<DispatchWaterLevelConfigDet>()
                        .eq(DispatchWaterLevelConfigDet::getProjectId, srcProjectId));
        if (CollUtil.isEmpty(dets)) {
            return;
        }
        List<DispatchWaterLevelConfigDet> copies = new ArrayList<>();
        for (DispatchWaterLevelConfigDet d : dets) {
            DispatchWaterLevelConfigDet c = new DispatchWaterLevelConfigDet();
            c.setConfigId(n.getId());
            c.setProjectId(newProjectId);
            c.setWaterLevel(d.getWaterLevel());
            c.setTimePoint(d.getTimePoint());
            copies.add(c);
        }
        dispatchWaterLevelConfigDetRepository.getService().saveBatch(copies);
    }

    private void copyEvents(Long srcProjectId, DispatchProject newProject, List<Long> newEventIds, List<Integer> newJobIds) {
        List<DispatchEvent> srcEvents = dispatchEventRepository.getService().list(
                new LambdaQueryWrapper<DispatchEvent>().eq(DispatchEvent::getProjectId, srcProjectId));
        if (CollUtil.isEmpty(srcEvents)) {
            return;
        }
        srcEvents = srcEvents.stream()
                .filter(e -> e.getTriggerType() == null || e.getTriggerType() == EventTypeEnum.EVENT)
                .sorted(java.util.Comparator.comparing(DispatchEvent::getStartTime,
                        java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())))
                .collect(Collectors.toList());
        Duration shift = Duration.ZERO;
        LocalDateTime earliest = srcEvents.stream().map(DispatchEvent::getStartTime)
                .filter(Objects::nonNull).min(java.util.Comparator.naturalOrder()).orElse(null);
        if (earliest != null && newProject.getStartTime() != null) {
            shift = Duration.between(earliest, newProject.getStartTime());
        }
        for (DispatchEvent src : srcEvents) {
            DispatchEvent e = new DispatchEvent();
            e.setProjectId(newProject.getId());
            e.setEventName(src.getEventName());
            e.setEventTitle(src.getEventTitle());
            e.setEventStatus(ProjectEventStatusEnum.NOT_STARTED);
            e.setStartTime(src.getStartTime() == null ? null : src.getStartTime().plus(shift));
            e.setEndTime(src.getEndTime() == null ? null : src.getEndTime().plus(shift));
            e.setProgramId(src.getProgramId());
            e.setTaskData(src.getTaskData() == null ? null : new HashMap<>(src.getTaskData()));
            e.setTrack(src.getTrack());
            e.setTriggerType(src.getTriggerType());
            e.setTotalDevices(src.getTotalDevices());
            e.setTopicContentQuantity(src.getTopicContentQuantity());
            dispatchEventRepository.getService().save(e);
            newEventIds.add(e.getId());

            if (e.getStartTime() != null) {
                try {
                    Integer jobId = eventSideEffects.registerJob(e, e.getEventName(), e.getStartTime(), false);
                    if (jobId != null) {
                        newJobIds.add(jobId);
                    }
                } catch (Exception ex) {
                    log.warn("复制项目: 新事件创建 Job 失败(start 时会重建), eventId={}", e.getId(), ex);
                }
            }
            copyEventChildren(src.getId(), e.getId(), newProject.getId());
        }
    }

    private void copyEventChildren(Long srcEventId, Long newEventId, Long newProjectId) {
        List<EventStrategy> strategies = eventStrategyRepository.getService().list(
                new LambdaQueryWrapper<EventStrategy>().eq(EventStrategy::getEventId, srcEventId));
        if (CollUtil.isNotEmpty(strategies)) {
            for (EventStrategy st : strategies) {
                EventStrategy n = new EventStrategy();
                n.setEventId(newEventId);
                n.setStrategyType(st.getStrategyType());
                n.setContent(st.getContent() == null ? null : new HashMap<>(st.getContent()));
                n.setIsFullScreen(false);
                n.setFailureCount(0);
                eventStrategyRepository.getService().save(n);
            }
        }
        List<DispatchEventDevice> bindings = dispatchEventDeviceRepository.getService().list(
                new LambdaQueryWrapper<DispatchEventDevice>().eq(DispatchEventDevice::getEventId, srcEventId));
        if (CollUtil.isNotEmpty(bindings)) {
            List<DispatchEventDevice> copies = new ArrayList<>();
            for (DispatchEventDevice b : bindings) {
                DispatchEventDevice n = new DispatchEventDevice();
                n.setProjectId(newProjectId);
                n.setEventId(newEventId);
                n.setDeviceId(b.getDeviceId());
                n.setDeviceIp(b.getDeviceIp());
                copies.add(n);
            }
            dispatchEventDeviceRepository.getService().saveBatch(copies);
        }
        List<DispatchTopic> topics = dispatchTopicRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopic>().eq(DispatchTopic::getEventId, srcEventId));
        Map<Long, Long> topicPkMap = new HashMap<>();
        if (CollUtil.isNotEmpty(topics)) {
            for (DispatchTopic t : topics) {
                DispatchTopic n = new DispatchTopic();
                n.setEventId(newEventId);
                n.setTopicId(t.getTopicId());
                n.setTopicName(t.getTopicName());
                n.setWeight(t.getWeight());
                n.setExpansionMode(t.getExpansionMode());
                n.setExpansionCount(t.getExpansionCount());
                n.setContent(t.getContent());
                n.setPresetTopicPoolContent(t.getPresetTopicPoolContent());
                n.setPresetTopicPoolMode(t.getPresetTopicPoolMode());
                n.setInteractionIntimacy(t.getInteractionIntimacy());
                n.setTopicRatio(t.getTopicRatio());
                n.setDeviceType(t.getDeviceType());
                dispatchTopicRepository.getService().save(n);
                if (t.getId() != null) {
                    topicPkMap.put(t.getId(), n.getId());
                }
            }
        }
        List<DispatchTopicDevice> tds = dispatchTopicDeviceRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopicDevice>().eq(DispatchTopicDevice::getEventId, srcEventId));
        if (CollUtil.isNotEmpty(tds)) {
            List<DispatchTopicDevice> copies = new ArrayList<>();
            for (DispatchTopicDevice d : tds) {
                DispatchTopicDevice n = new DispatchTopicDevice();
                n.setTopicPkId(topicPkMap.getOrDefault(d.getTopicPkId(), d.getTopicPkId()));
                n.setTopicId(d.getTopicId());
                n.setEventId(newEventId);
                n.setDeviceId(d.getDeviceId());
                n.setDeviceIp(d.getDeviceIp());
                n.setAccountName(d.getAccountName());
                n.setTagId(d.getTagId());
                copies.add(n);
            }
            dispatchTopicDeviceRepository.getService().saveBatch(copies);
        }
    }

    /** 复制失败的尽力清理：每步独立 try，互不影响。 */
    private void cleanupFailedCopy(Long newProjectId, List<Long> newEventIds, List<Integer> newJobIds) {
        for (Integer jobId : newJobIds) {
            eventSideEffects.removeJob(jobId);
        }
        if (CollUtil.isNotEmpty(newEventIds)) {
            quietly(() -> dispatchTopicDeviceRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchTopicDevice>().in(DispatchTopicDevice::getEventId, newEventIds)));
            quietly(() -> dispatchTopicRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchTopic>().in(DispatchTopic::getEventId, newEventIds)));
            quietly(() -> dispatchEventDeviceRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchEventDevice>().in(DispatchEventDevice::getEventId, newEventIds)));
            quietly(() -> eventStrategyRepository.getService().remove(
                    new LambdaQueryWrapper<EventStrategy>().in(EventStrategy::getEventId, newEventIds)));
            quietly(() -> dispatchEventRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchEvent>().in(DispatchEvent::getId, newEventIds)));
        }
        if (newProjectId != null) {
            quietly(() -> dispatchWaterLevelConfigDetRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchWaterLevelConfigDet>().eq(DispatchWaterLevelConfigDet::getProjectId, newProjectId)));
            quietly(() -> dispatchWaterLevelConfigRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchWaterLevelConfig>().eq(DispatchWaterLevelConfig::getProjectId, newProjectId)));
            quietly(() -> dispatchDevicePoolRepository.getService().remove(
                    new LambdaQueryWrapper<DispatchDevicePool>().eq(DispatchDevicePool::getProjectId, newProjectId)));
            quietly(() -> dispatchProjectRepository.getService().removeById(newProjectId));
        }
    }

    private void quietly(Runnable r) {
        try {
            r.run();
        } catch (Exception e) {
            log.warn("复制项目清理步骤失败(忽略)", e);
        }
    }
}
