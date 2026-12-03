package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.commons.config.DB;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.dispatch.*;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.*;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.service.network.NetworkService;
import cn.callfans.social.api.config.api.vo.dispatch.*;
import cn.callfans.social.api.config.api.vo.network.ProxySplitLinkVO;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 设备池查询服务：从 DispatchCoreServiceImpl 抽取的设备池查询/统计逻辑（queryDevicePool / getDevicePool / queryDevicePoolByEvent / getDeviceStatusNum / checkLabelDevice / queryDevicePoolLabel）。
 */
@Component
@DS(DB.CS)
@Slf4j
public class DevicePoolQueryService {

    /**
     * 健康检查专用线程池 —— 与 ForkJoinPool.commonPool 解耦。
     * <p>
     * 原 parallelStream 走 commonPool，并发度 = availableProcessors - 1（容器 4~8 核时仅 3~7），
     * 且与全 JVM 共享，触发健康检查期间其他业务被抢 slot。
     * <p>
     * 新实现：64 固定线程 + 后台 daemon + 独立队列，足够 1000+ 台设备并发探测，
     * 且不影响 Tomcat / XXL-Job / listener 异步队列。
     */
    private static final int HEALTH_CHECK_POOL_SIZE = Math.max(32,
            Runtime.getRuntime().availableProcessors() * 8);
    private static final AtomicInteger HEALTH_CHECK_THREAD_IDX = new AtomicInteger(0);
    private ExecutorService healthCheckExecutor;

    @PostConstruct
    void initHealthCheckExecutor() {
        this.healthCheckExecutor = Executors.newFixedThreadPool(HEALTH_CHECK_POOL_SIZE,
                new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r,
                                "device-health-check-" + HEALTH_CHECK_THREAD_IDX.incrementAndGet());
                        t.setDaemon(true);
                        return t;
                    }
                });
    }

    @PreDestroy
    void shutdownHealthCheckExecutor() {
        if (healthCheckExecutor != null) {
            healthCheckExecutor.shutdownNow();
        }
    }

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private AccountTagOrgRepository accountTagOrgRepository;

    @Resource
    private AccountSuiteOrgRepository accountSuiteOrgRepository;

    /**
     * 用户-账号绑定关系：用于按登录用户 id 收窄设备池可见范围。
     * 普通用户只能看到自己被分配的账号对应的设备。
     */
    @Resource
    private UserAccountRepository userAccountRepository;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private DispatchEventDeviceRepository dispatchEventDeviceRepository;

    @Resource
    private DispatchEventRepository dispatchEventRepository;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    @Resource
    private MobileSuiteRepository mobileSuiteRepository;

    @Resource
    private MobileSuiteOrgRepository mobileSuiteOrgRepository;

    @Resource
    private SystemTaskRepository systemTaskRepository;

    @Resource
    private NetworkService networkService;

    @Resource
    private DeviceDisableCacheService deviceDisableCacheService;

    @Resource
    private DeviceBusyPolicy deviceBusyPolicy;

    @Resource
    private RcReservedDeviceRegistry rcReservedDeviceRegistry;

    public Page<ProjectDevicePoolVO> queryDevicePool(ProjectDevicePoolQueryDTO dto) {
        // 按数据权限收窄账号范围：管理员（userId = 1L）走 ALL 不收窄，
        // 其它用户按 social_user_account 收窄到本人分配的账号对应的设备。
        // userId 从 SecurityContextHolder 取 —— 不走 DTO，避免外部伪造 userId 越权。
        // 取不到（未登录 / 内部 Job）时按 USER 处理返回空页（防越权）。
        Set<Long> userScopedAccountIds = null;
        Long currentUserId;
        try {
            currentUserId = SecurityUtils.getUserId();
        } catch (Exception ex) {
            currentUserId = null;
        }
        if (!SecurityUtils.isAdmin(currentUserId)) {
            if (currentUserId == null) {
                return new Page<>(dto.getCurrent(), dto.getSize());
            }
            List<UserAccount> userAccounts = userAccountRepository.list(
                    new LambdaQueryWrapper<UserAccount>().eq(UserAccount::getUserId, currentUserId));
            if (CollUtil.isEmpty(userAccounts)) {
                return new Page<>(dto.getCurrent(), dto.getSize());
            }
            Set<Long> scoped = userAccounts.stream()
                    .map(UserAccount::getAccountId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            if (CollUtil.isEmpty(scoped)) {
                return new Page<>(dto.getCurrent(), dto.getSize());
            }
            userScopedAccountIds = scoped;
        }

        // 先查全量 Account（按 appId），condition 不用于 SQL 层过滤（避免与 MobileDevice 层 AND 逻辑冲突）
        LambdaQueryWrapper<Account> query = StrUtil.isNotBlank(dto.getAppId())
                ? new LambdaQueryWrapper<Account>().eq(Account::getAppId, dto.getAppId())
                : new LambdaQueryWrapper<>();
        query.orderByDesc(Account::getId);
        List<Account> allAccounts = accountRepository.list(query);
        if (CollUtil.isEmpty(allAccounts)) {
            return new Page<>(dto.getCurrent(), dto.getSize());
        }

        // 用户维度的可见账号集合先做一次过滤
        final Set<Long> scopedIds = userScopedAccountIds;
        if (scopedIds != null) {
            List<Account> userVisible = allAccounts.stream()
                    .filter(a -> a.getId() != null && scopedIds.contains(a.getId()))
                    .toList();
            if (CollUtil.isEmpty(userVisible)) {
                return new Page<>(dto.getCurrent(), dto.getSize());
            }
            allAccounts = userVisible;
        }

        List<Account> boundAccounts = allAccounts.stream()
                .filter(account -> ObjectUtil.isNotEmpty(account.getDeviceId()) && !"-".equals(account.getDeviceId()))
                .toList();
        if (CollUtil.isEmpty(boundAccounts)) {
            return new Page<>(dto.getCurrent(), dto.getSize());
        }

        // 标签过滤
        if (CollUtil.isNotEmpty(dto.getTagId())) {
            List<Long> tagIdLongs = dto.getTagId().stream()
                    .map(id -> {
                        try {
                            return Long.parseLong(id);
                        } catch (NumberFormatException e) {
                            return null;
                        }
                    })
                    .filter(Objects::nonNull).toList();
            if (CollUtil.isNotEmpty(tagIdLongs)) {
                List<Long> accountIdsWithTags = accountTagOrgRepository.getService().list(
                                new LambdaQueryWrapper<AccountTagOrg>()
                                        .in(AccountTagOrg::getTagId, tagIdLongs)
                                        .in(AccountTagOrg::getAccountId, boundAccounts.stream().map(Account::getId).toList()))
                        .stream().map(AccountTagOrg::getAccountId).distinct().toList();
                if (CollUtil.isEmpty(accountIdsWithTags)) {
                    return new Page<>(dto.getCurrent(), dto.getSize());
                }
                boundAccounts = boundAccounts.stream()
                        .filter(a -> accountIdsWithTags.contains(a.getId()))
                        .toList();
            }
        }

        // 分组id集合过滤：通过 account_suite_org 找到分组下的账号，再过滤 boundAccounts
        if (CollUtil.isNotEmpty(dto.getSuiteIds())) {
            List<Long> suiteIdLongs = dto.getSuiteIds().stream()
                    .map(id -> {
                        try {
                            return Long.parseLong(id);
                        } catch (NumberFormatException e) {
                            return null;
                        }
                    })
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
            if (CollUtil.isEmpty(suiteIdLongs)) {
                return new Page<>(dto.getCurrent(), dto.getSize());
            }
            List<Long> accountIdsInSuites = accountSuiteOrgRepository.getService().list(
                            new LambdaQueryWrapper<AccountSuiteOrg>()
                                    .in(AccountSuiteOrg::getSuiteId, suiteIdLongs))
                    .stream()
                    .map(AccountSuiteOrg::getAccountId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
            if (CollUtil.isEmpty(accountIdsInSuites)) {
                return new Page<>(dto.getCurrent(), dto.getSize());
            }
            boundAccounts = boundAccounts.stream()
                    .filter(a -> accountIdsInSuites.contains(a.getId()))
                    .toList();
            if (CollUtil.isEmpty(boundAccounts)) {
                return new Page<>(dto.getCurrent(), dto.getSize());
            }
        }

        Set<String> allDeviceIds = boundAccounts.stream()
                .map(Account::getDeviceId)
                .collect(Collectors.toSet());

        Set<String> poolDeviceIds = new HashSet<>(allDeviceIds);

        if (StrUtil.isNotBlank(dto.getProjectId())) {
            List<DispatchDevicePool> projectDevices = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, Long.parseLong(dto.getProjectId())));
            Set<String> projectDeviceIds = projectDevices.stream()
                    .map(DispatchDevicePool::getDeviceId)
                    .collect(Collectors.toSet());
            if (CollUtil.isEmpty(projectDeviceIds)) {
                return new Page<>(dto.getCurrent(), dto.getSize());
            }
            poolDeviceIds.retainAll(projectDeviceIds);
            if (CollUtil.isEmpty(poolDeviceIds)) {
                return new Page<>(dto.getCurrent(), dto.getSize());
            }
        }

        // 复选框勾选的设备ID过滤
        if (CollUtil.isNotEmpty(dto.getDeviceIds())) {
            poolDeviceIds.retainAll(dto.getDeviceIds());
            if (CollUtil.isEmpty(poolDeviceIds)) {
                return new Page<>(dto.getCurrent(), dto.getSize());
            }
        }

        String cond = dto.getCondition();

        // 标签过滤需要重新作用于通过条件匹配到的设备（带账号的设备必须通过标签过滤）。
        // 原始逻辑:仅在 cond 非空时触发,避免无 cond 时按 tagId 错误裁掉无关设备。
        if (StrUtil.isNotBlank(cond) && CollUtil.isNotEmpty(dto.getTagId())) {
            Set<String> tagPassingDeviceIds = boundAccounts.stream()
                    .filter(a -> ObjectUtil.isNotEmpty(a.getDeviceId()) && !"-".equals(a.getDeviceId()))
                    .map(Account::getDeviceId)
                    .collect(Collectors.toSet());
            Set<String> allAccountDeviceIds = allAccounts.stream()
                    .filter(a -> ObjectUtil.isNotEmpty(a.getDeviceId()) && !"-".equals(a.getDeviceId()))
                    .map(Account::getDeviceId)
                    .collect(Collectors.toSet());
            poolDeviceIds.removeIf(id -> allAccountDeviceIds.contains(id) && !tagPassingDeviceIds.contains(id));
        }
        if (CollUtil.isEmpty(poolDeviceIds)) {
            return new Page<>(dto.getCurrent(), dto.getSize());
        }

        // cond 的 OR 匹配完全在下方 VO 层做（accountName / deviceIp / deviceNo / deviceAliases /
        // deviceName / suiteNames / tags），不会在 SQL 层提前裁切。

        List<MobileDevice> mobileDevices = mobileDeviceService.listByDeviceIds(new ArrayList<>(poolDeviceIds));
        if (CollUtil.isEmpty(mobileDevices)) {
            return new Page<>(dto.getCurrent(), dto.getSize());
        }

        if (dto.getDeviceStatus() != null) {
            mobileDevices = mobileDevices.stream()
                    .filter(d -> d.getDeviceStatus() != null && d.getDeviceStatus().equals(dto.getDeviceStatus().name()))
                    .toList();
            if (CollUtil.isEmpty(mobileDevices)) {
                return new Page<>(dto.getCurrent(), dto.getSize());
            }
        }

        if (Boolean.TRUE.equals(dto.getHealthFilter())) {
            // 健康过滤（B12）：
            //  1) 设备必须在线（mobile_device.device_status == ONLINE），离线设备一律排除；
            //  2) 代理：配置了代理的设备必须探测可达；「没有配置代理」的设备按健康处理（不排除），
            //     解析代理整体异常时也只跳过代理检测（放行，仅在线检查生效），不再整体返回空页。
            // 已移除 adb 检测：每台 1.5-3s 的 fork/exec 时间。
            // 性能：代理检测（HttpClient+SOCKS5）会阻塞，因此并行处理；单台异常不影响其他设备。
            final NetworkService netSvc = networkService;
            mobileDevices = mobileDevices.stream()
                    .filter(d -> DeviceStateEnum.ONLINE.toString().equals(d.getDeviceStatus()))
                    .toList();
            if (CollUtil.isEmpty(mobileDevices)) {
                return new Page<>(dto.getCurrent(), dto.getSize());
            }
            // 懒检查：设备池查询时搭车检查代理 pending 记录，存在则触发补发
            mobileDevices.forEach(d -> {
                try {
                    netSvc.tryProvisionPendingProxy(String.valueOf(d.getId()));
                } catch (Exception e) {
                    log.debug("懒检查代理 pending 异常, deviceId={}: {}", d.getId(), e.getMessage());
                }
            });
            // 1) 批量预取：N 台设备原本走 N×2 次 DB 查询，这里压成 2 次 IN 查询。
            Map<String, ProxySplitLinkVO> proxyMap;
            try {
                List<String> deviceIdStrs = mobileDevices.stream()
                        .map(d -> String.valueOf(d.getId()))
                        .toList();
                proxyMap = netSvc.batchResolveDeviceProxy(deviceIdStrs);
            } catch (Exception e) {
                log.warn("健康过滤 批量解析代理异常, 跳过代理检测(仅在线检查生效): {}", e.getMessage());
                proxyMap = java.util.Collections.emptyMap();
            }
            if (proxyMap == null) {
                proxyMap = java.util.Collections.emptyMap();
            }
            // 只探测在线设备的代理（不白探已被在线过滤排除的设备）
            final java.util.Set<String> onlineIds = mobileDevices.stream()
                    .map(d -> String.valueOf(d.getId())).collect(Collectors.toSet());
            proxyMap = proxyMap.entrySet().stream()
                    .filter(en -> onlineIds.contains(en.getKey()))
                    .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a));
            // 2) 委托专属线程池并发探测（只探测配置了代理的设备）
            Map<String, Boolean> availableMap = new java.util.concurrent.ConcurrentHashMap<>(Math.max(proxyMap.size(), 1));
            List<CompletableFuture<Void>> futures = proxyMap.entrySet().stream()
                    .map(e -> CompletableFuture.runAsync(() -> {
                        try {
                            availableMap.put(e.getKey(), netSvc.testProxyConnection(e.getValue()));
                        } catch (Exception ex) {
                            log.warn("健康过滤 设备 {} 检测异常: {}", e.getKey(), ex.getMessage());
                            availableMap.put(e.getKey(), Boolean.FALSE);
                        }
                    }, healthCheckExecutor))
                    .toList();
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
            // 3) 有代理的设备按探测结果过滤；无代理的设备保留。
            final Map<String, ProxySplitLinkVO> resolvedProxies = proxyMap;
            mobileDevices = mobileDevices.stream()
                    .filter(d -> {
                        String key = String.valueOf(d.getId());
                        return !resolvedProxies.containsKey(key) || Boolean.TRUE.equals(availableMap.get(key));
                    })
                    .toList();
            if (CollUtil.isEmpty(mobileDevices)) {
                return new Page<>(dto.getCurrent(), dto.getSize());
            }
        }

        Map<String, MobileDevice> deviceMap = mobileDevices.stream()
                .collect(Collectors.toMap(d -> String.valueOf(d.getId()), Function.identity()));

        List<String> boundAccountIds = boundAccounts.stream()
                .map(a -> String.valueOf(a.getId())).toList();
        List<AccountTagOrg> accountTagOrgs = accountTagOrgRepository.list(
                new LambdaQueryWrapper<AccountTagOrg>().in(AccountTagOrg::getAccountId, boundAccountIds));
        Map<String, List<String>> accountTagsMap = accountTagOrgs.stream()
                .collect(Collectors.groupingBy(t -> String.valueOf(t.getAccountId()),
                        Collectors.mapping(AccountTagOrg::getTagName, Collectors.toList())));

        List<DispatchDevicePool> devicePools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .in(DispatchDevicePool::getDeviceId, deviceMap.keySet()));

        Map<String, String> deviceProjectMap = devicePools.stream()
                .filter(p -> p.getDeviceId() != null && p.getProjectId() != null)
                .collect(Collectors.toMap(DispatchDevicePool::getDeviceId,
                        p -> String.valueOf(p.getProjectId()), (v1, v2) -> v1));

        Map<String, List<ProjectEventVO>> deviceEventMap = new HashMap<>();
        List<DispatchEventDevice> eventDeviceBindings = dispatchEventDeviceRepository.getService().list(new LambdaQueryWrapper<DispatchEventDevice>().eq(DispatchEventDevice::getProjectId, dto.getEventProjectId()));
        if (CollUtil.isNotEmpty(eventDeviceBindings)) {
            Set<Long> boundEventIds = eventDeviceBindings.stream()
                    .map(DispatchEventDevice::getEventId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            Map<Long, DispatchEvent> eventMap = Collections.emptyMap();
            if (CollUtil.isNotEmpty(boundEventIds)) {
                eventMap = dispatchEventRepository.getService().list(new LambdaQueryWrapper<DispatchEvent>().in(DispatchEvent::getId, boundEventIds)
                                .eq(DispatchEvent::getProjectId, dto.getEventProjectId())
                                .in(DispatchEvent::getEventStatus, ProjectEventStatusEnum.STARTED, ProjectEventStatusEnum.NOT_STARTED))
                        .stream()
                        .collect(Collectors.toMap(DispatchEvent::getId, Function.identity()));
            }
            // 设备×事件 → 最新一条未结束任务的 rpaJobId（一次批量查询；pauseTask 用）
            Map<String, String> activeRpaByDeviceEvent = new HashMap<>();
            if (CollUtil.isNotEmpty(eventMap)) {
                try {
                    List<DispatchJobTask> activeTasks = dispatchJobTaskRepository.getService().list(
                            new LambdaQueryWrapper<DispatchJobTask>()
                                    .select(DispatchJobTask::getDeviceId, DispatchJobTask::getEventId,
                                            DispatchJobTask::getRpaJobId)
                                    .in(DispatchJobTask::getEventId, eventMap.keySet())
                                    .in(DispatchJobTask::getTaskStatus, TaskStatusEnum.BE_EXECUTED,
                                            TaskStatusEnum.IN_EXECUTION, TaskStatusEnum.IN_QUEUE)
                                    .isNotNull(DispatchJobTask::getRpaJobId)
                                    .orderByDesc(DispatchJobTask::getTriggerTime));
                    if (activeTasks != null) {
                        for (DispatchJobTask t : activeTasks) {
                            if (t.getDeviceId() != null && t.getEventId() != null && StrUtil.isNotBlank(t.getRpaJobId())) {
                                activeRpaByDeviceEvent.putIfAbsent(t.getDeviceId() + ":" + t.getEventId(), t.getRpaJobId());
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("批量查设备事件 rpaJobId 异常, 降级 rapTaskId=null", e);
                }
            }
            for (DispatchEventDevice binding : eventDeviceBindings) {
                if (binding.getDeviceId() == null) continue;
                String deviceKey = String.valueOf(binding.getDeviceId());
                DispatchEvent event = eventMap.get(binding.getEventId());
                if (event == null) continue;
                ProjectEventVO eventVO = new ProjectEventVO();
                eventVO.setRapTaskId(activeRpaByDeviceEvent.get(binding.getDeviceId() + ":" + binding.getEventId()));
                eventVO.setEventId(String.valueOf(binding.getEventId()));
                eventVO.setDispatchStatus(event.getEventName());
                eventVO.setTrack(event.getTrack());
                deviceEventMap.computeIfAbsent(deviceKey, k -> new ArrayList<>()).add(eventVO);
            }
        }

        // 从 DispatchJobTask 查询每台设备的最新任务状态
        Map<String, TaskStatusEnum> deviceTaskStatusMap = new HashMap<>();
        if (CollUtil.isNotEmpty(deviceMap.keySet())) {
            List<DispatchJobTask> allDeviceTasks = dispatchJobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .in(DispatchJobTask::getDeviceId, deviceMap.keySet().stream().map(Long::valueOf).toList())
                            .eq(StrUtil.isNotBlank(dto.getEventProjectId()), DispatchJobTask::getProjectId, dto.getEventProjectId())
                            .orderByDesc(DispatchJobTask::getTriggerTime));
            deviceTaskStatusMap = allDeviceTasks.stream()
                    .filter(t -> t.getDeviceId() != null && t.getTaskStatus() != null)
                    .collect(Collectors.toMap(
                            t -> String.valueOf(t.getDeviceId()),
                            DispatchJobTask::getTaskStatus,
                            (a, b) -> a));
        }

        // 预查询 deviceId → suiteName 映射（分组）
        Map<Long, List<String>> deviceSuiteNamesMap = new HashMap<>();
        List<MobileSuite> allSuites = mobileSuiteRepository.getService().list();
        Map<Long, String> suiteNameMap = allSuites.stream()
                .collect(Collectors.toMap(MobileSuite::getId, MobileSuite::getSuiteName, (a, b) -> a));
        if (CollUtil.isNotEmpty(suiteNameMap)) {
            List<MobileSuiteOrg> suiteOrgs = mobileSuiteOrgRepository.getService().list(
                    new LambdaQueryWrapper<MobileSuiteOrg>()
                            .in(MobileSuiteOrg::getSuiteId, suiteNameMap.keySet()));
            for (MobileSuiteOrg so : suiteOrgs) {
                if (so.getDeviceId() == null) continue;
                String name = suiteNameMap.get(so.getSuiteId());
                if (name != null) {
                    deviceSuiteNamesMap.computeIfAbsent(so.getDeviceId(), k -> new ArrayList<>()).add(name);
                }
            }
        }

        List<ProjectDevicePoolVO> allList = new ArrayList<>();
        Set<String> addedDevices = new HashSet<>();
        for (Account account : boundAccounts) {
            String deviceId = account.getDeviceId();
            if (!deviceMap.containsKey(deviceId) || addedDevices.contains(deviceId)) {
                continue;
            }
            MobileDevice device = deviceMap.get(deviceId);

            if (dto.getEventTaskStatus() != null) {
                TaskStatusEnum taskStatus = deviceTaskStatusMap.get(deviceId);
                if (!dto.getEventTaskStatus().equals(taskStatus)) {
                    continue;
                }
            }

            ProjectDevicePoolVO vo = new ProjectDevicePoolVO();
            vo.setProjectId(deviceProjectMap.get(deviceId));
            vo.setDeviceId(deviceId);
            vo.setDeviceIp(device.getDeviceIp());
            vo.setDeviceStatus(DeviceStateEnum.valueOf(device.getDeviceStatus()));
            vo.setDeviceStatusName(I18nUtils.getMessage(vo.getDeviceStatus().getContent()));
            vo.setEventTaskStatus(deviceTaskStatusMap.get(deviceId));
            vo.setEventList(deviceEventMap.get(deviceId));
            vo.setAccountName(account.getAppAccount());

            // 根据项目查询设备执行数量
            long count = dispatchJobTaskRepository.getService().count(new LambdaQueryWrapper<DispatchJobTask>()
                    .eq(DispatchJobTask::getProjectId, dto.getEventProjectId())
                    .eq(DispatchJobTask::getDeviceId, deviceId));
            vo.setOperationNum(count);

            List<String> tags = accountTagsMap.get(String.valueOf(account.getId()));
            if (CollUtil.isNotEmpty(tags)) {
                vo.setDeviceTagList(tags);
            }
            allList.add(vo);
            addedDevices.add(deviceId);
        }

        // （已移除"补充通过分组/组织匹配的设备"块：依赖的两个 dead Set 已删,该块逻辑上空跑）

        // 条件筛选：统一在 VO 层做 OR 匹配（Account + MobileDevice + suite(分组) + tags）。
        // 注意：原实现里有按 mobile_device_org 用户名维度的"按用户名精确搜索"，已被缩为 appAccount 的
        // containsIgnoreCase（L397）。如需恢复 userName 维度，需注入 IDeviceOrgService 跨模块调用，
        // 见 plan 文件遗留项。
        if (StrUtil.isNotBlank(cond)) {
            String finalCond = cond;
            allList = allList.stream()
                    .filter(vo -> {
                        if (StrUtil.containsIgnoreCase(vo.getAccountName(), finalCond)) return true;
                        if (vo.getDeviceIp() != null && StrUtil.containsIgnoreCase(vo.getDeviceIp(), finalCond))
                            return true;
                        MobileDevice md = deviceMap.get(vo.getDeviceId());
                        if (md != null) {
                            if (StrUtil.isNotBlank(md.getDeviceNo()) && StrUtil.containsIgnoreCase(md.getDeviceNo(), finalCond))
                                return true;
                            if (StrUtil.isNotBlank(md.getDeviceAliases()) && StrUtil.containsIgnoreCase(md.getDeviceAliases(), finalCond))
                                return true;
                            if (StrUtil.isNotBlank(md.getDeviceIp()) && StrUtil.containsIgnoreCase(md.getDeviceIp(), finalCond))
                                return true;
                            if (StrUtil.isNotBlank(md.getDeviceName()) && StrUtil.containsIgnoreCase(md.getDeviceName(), finalCond))
                                return true;
                        }
                        // 检查设备所在的分组名
                        List<String> suiteNames = deviceSuiteNamesMap.get(Long.valueOf(vo.getDeviceId()));
                        if (CollUtil.isNotEmpty(suiteNames)) {
                            for (String sn : suiteNames) {
                                if (StrUtil.containsIgnoreCase(sn, finalCond)) return true;
                            }
                        }
                        if (CollUtil.isNotEmpty(vo.getDeviceTagList())) {
                            for (String tag : vo.getDeviceTagList()) {
                                if (StrUtil.containsIgnoreCase(tag, finalCond)) return true;
                            }
                        }
                        return false;
                    })
                    .toList();
        }

        Page<ProjectDevicePoolVO> page = new Page<>(dto.getCurrent(), dto.getSize(), allList.size());
        int fromIndex = (int) ((dto.getCurrent() - 1) * dto.getSize());
        if (fromIndex >= allList.size()) {
            return page;
        }
        int toIndex = (int) Math.min(fromIndex + dto.getSize(), allList.size());
        page.setRecords(allList.subList(fromIndex, toIndex));
        return page;
    }

    public Page<DevicePoolVO> getDevicePool(ProjectDeviceQueryDTO dto) {
        Page<DevicePoolVO> page = new Page<>(dto.getCurrent(), dto.getSize());

        if (StrUtil.isBlank(dto.getProjectId())) {
            return page;
        }

        Long projectId = Long.parseLong(dto.getProjectId());

        // 查询项目下所有设备池记录（不在 DB 层按 accountStatus 过滤，需结合 is_lock 在内存中判断）
        List<DispatchDevicePool> allPools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, projectId));

        if (CollUtil.isEmpty(allPools)) {
            return page;
        }

        // 过滤掉 mobile_device 表中已删除的设备
        Set<String> poolDeviceIds = allPools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (CollUtil.isNotEmpty(poolDeviceIds)) {
            List<MobileDevice> mobileDevices = mobileDeviceService.listByDeviceIds(new ArrayList<>(poolDeviceIds));
            Set<String> existingDeviceIds = mobileDevices.stream()
                    .map(md -> String.valueOf(md.getId()))
                    .collect(Collectors.toSet());
            allPools = allPools.stream()
                    .filter(p -> p.getDeviceId() != null && existingDeviceIds.contains(p.getDeviceId()))
                    .toList();
            if (CollUtil.isEmpty(allPools)) {
                return page;
            }
        }

        // 收集所有设备ID，查询锁定状态
        Set<String> allDeviceIds = allPools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<String> lockedDeviceIds = queryLockedDeviceIds(allDeviceIds);

        // 查询人工调度禁用的设备（项目级 Redis Set + 全局 Set，合并用于展示"人工禁用"标识）
        Set<String> manualDisabledIds = new java.util.HashSet<>();
        manualDisabledIds.addAll(deviceDisableCacheService.getGlobalDisabledDeviceIds());
        manualDisabledIds.addAll(deviceDisableCacheService.getManualDisabledDeviceIds(projectId));

        // 查询标签
        List<String> accountIds = allPools.stream()
                .map(DispatchDevicePool::getAccountId)
                .filter(StrUtil::isNotBlank)
                .distinct()
                .toList();
        Map<String, List<String>> accountTagsMap = new HashMap<>();
        if (CollUtil.isNotEmpty(accountIds)) {
            List<Long> accountIdLongs = accountIds.stream()
                    .map(id -> {
                        try {
                            return Long.parseLong(id);
                        } catch (NumberFormatException e) {
                            return null;
                        }
                    })
                    .filter(Objects::nonNull)
                    .toList();
            if (CollUtil.isNotEmpty(accountIdLongs)) {
                List<AccountTagOrg> tagOrgs = accountTagOrgRepository.getService().list(
                        new LambdaQueryWrapper<AccountTagOrg>().in(AccountTagOrg::getAccountId, accountIdLongs));
                accountTagsMap = tagOrgs.stream()
                        .collect(Collectors.groupingBy(t -> String.valueOf(t.getAccountId()),
                                Collectors.mapping(AccountTagOrg::getTagName, Collectors.toList())));
            }
        }

        // 构建全量 VO 列表（已考虑 is_lock 覆盖为 DISABLED）
        Map<String, List<String>> finalAccountTagsMap = accountTagsMap;
        List<DevicePoolVO> allVoList = allPools.stream().map(pool -> {
            DevicePoolVO vo = new DevicePoolVO();
            vo.setDeviceId(pool.getDeviceId());
            vo.setDeviceIp(pool.getDeviceIp());
            vo.setAccountId(pool.getAccountId());
            vo.setAccountName(pool.getAccountName());
            ProjectAccountStatusEnum status = pool.getAccountStatus();
            if (status != null && lockedDeviceIds.contains(pool.getDeviceId())) {
                vo.setAccountStatus(ProjectAccountStatusEnum.DISABLED);
            } else {
                vo.setAccountStatus(status != null ? status : ProjectAccountStatusEnum.IDLE);
            }
            vo.setAccountStatusName(I18nUtils.getMessage(vo.getAccountStatus().getContent()));
            vo.setOperationNum(pool.getOperationNum());
            vo.setDeviceTagList(finalAccountTagsMap.get(pool.getAccountId()));
            vo.setManuallyDisabled(manualDisabledIds.contains(pool.getDeviceId()));
            return vo;
        }).toList();

        // 内存中按 accountStatus 过滤（含 is_lock 覆盖后的状态）
        List<DevicePoolVO> filteredList;
        if (dto.getAccountStatus() != null) {
            filteredList = allVoList.stream()
                    .filter(vo -> vo.getAccountStatus() == dto.getAccountStatus())
                    .toList();
        } else {
            filteredList = allVoList;
        }

        // 手动分页
        int total = filteredList.size();
        int fromIndex = (int) ((dto.getCurrent() - 1) * dto.getSize());
        int toIndex = Math.min(fromIndex + (int) dto.getSize(), total);
        List<DevicePoolVO> voList = fromIndex >= total ? Collections.emptyList() : filteredList.subList(fromIndex, toIndex);
        enrichDevicePoolVos(projectId, voList);

        page.setRecords(voList);
        page.setTotal(total);
        return page;
    }

    /**
     * 设备池 VO 补充三个展示字段（批量查询，无 N+1）：
     * <ul>
     *     <li>{@code todayOperationNum}：自然日 0 点起，本项目内该设备创建的 dispatch_job_task 数
     *         （与累计 {@code operationNum} 同源：operation_num 在每次派单落任务时 +1）；</li>
     *     <li>{@code platformName}：设备池行 accountId → social_account.app_name；</li>
     *     <li>{@code deviceName}：mobile_device.device_aliases，缺省回退 device_name，再回退 deviceIp。</li>
     * </ul>
     * 任一查询失败只记日志，不影响设备池主体返回。
     */
    public void enrichDevicePoolVos(Long projectId, List<DevicePoolVO> vos) {
        if (CollUtil.isEmpty(vos)) {
            return;
        }
        try {
            List<String> deviceIds = vos.stream().map(DevicePoolVO::getDeviceId)
                    .filter(StrUtil::isNotBlank).distinct().toList();
            // 1) 设备名
            Map<String, MobileDevice> deviceMap = new HashMap<>();
            if (CollUtil.isNotEmpty(deviceIds)) {
                List<MobileDevice> mds = mobileDeviceService.listByDeviceIds(new ArrayList<>(deviceIds));
                if (mds != null) {
                    for (MobileDevice md : mds) {
                        if (md != null && md.getId() != null) {
                            deviceMap.put(String.valueOf(md.getId()), md);
                        }
                    }
                }
            }
            // 2) 平台名
            List<Long> accountIds = vos.stream().map(DevicePoolVO::getAccountId)
                    .filter(StrUtil::isNotBlank)
                    .map(id -> {
                        try {
                            return Long.parseLong(id);
                        } catch (NumberFormatException e) {
                            return null;
                        }
                    })
                    .filter(Objects::nonNull).distinct().toList();
            Map<String, String> platformByAccount = new HashMap<>();
            if (!accountIds.isEmpty()) {
                List<Account> accounts = accountRepository.list(
                        new LambdaQueryWrapper<Account>().in(Account::getId, accountIds));
                if (accounts != null) {
                    for (Account a : accounts) {
                        if (a != null && a.getId() != null && StrUtil.isNotBlank(a.getAppName())) {
                            platformByAccount.put(String.valueOf(a.getId()), a.getAppName());
                        }
                    }
                }
            }
            // 3) 今日运行次数
            Map<String, Integer> todayCount = new HashMap<>();
            List<Long> deviceIdLongs = deviceIds.stream().map(id -> {
                try {
                    return Long.valueOf(id);
                } catch (NumberFormatException e) {
                    return null;
                }
            }).filter(Objects::nonNull).toList();
            if (projectId != null && !deviceIdLongs.isEmpty()) {
                java.time.LocalDateTime dayStart = java.time.LocalDate.now().atStartOfDay();
                List<DispatchJobTask> todayTasks = dispatchJobTaskRepository.getService().list(
                        new LambdaQueryWrapper<DispatchJobTask>()
                                .select(DispatchJobTask::getId, DispatchJobTask::getDeviceId)
                                .eq(DispatchJobTask::getProjectId, projectId)
                                .in(DispatchJobTask::getDeviceId, deviceIdLongs)
                                .ge(DispatchJobTask::getCreateTime, dayStart));
                if (todayTasks != null) {
                    for (DispatchJobTask t : todayTasks) {
                        if (t.getDeviceId() != null) {
                            todayCount.merge(String.valueOf(t.getDeviceId()), 1, Integer::sum);
                        }
                    }
                }
            }
            for (DevicePoolVO vo : vos) {
                vo.setTodayOperationNum(todayCount.getOrDefault(vo.getDeviceId(), 0));
                vo.setPlatformName(vo.getAccountId() == null ? null : platformByAccount.get(vo.getAccountId()));
                MobileDevice md = deviceMap.get(vo.getDeviceId());
                String name = null;
                if (md != null) {
                    name = StrUtil.isNotBlank(md.getDeviceAliases()) ? md.getDeviceAliases()
                            : StrUtil.isNotBlank(md.getDeviceName()) ? md.getDeviceName() : null;
                }
                vo.setDeviceName(name != null ? name : vo.getDeviceIp());
            }
        } catch (Exception e) {
            log.warn("设备池 VO 补充 todayOperationNum/platformName/deviceName 失败, projectId={}", projectId, e);
        }
        fillActiveReason(projectId, vos);
    }

    static final String ACTIVE_REASON_EXECUTING = "EXECUTING";
    static final String ACTIVE_REASON_STANDBY_IN_ROOM = "STANDBY_IN_ROOM";
    static final String ACTIVE_REASON_NONE = "NONE";

    /**
     * R21：为设备 VO 推断只读字段 activeReason。
     * 有未结束任务（IN_EXECUTION / BE_EXECUTED / IN_QUEUE）→ EXECUTING；
     * 否则池状态 ACTIVE 或在 RC 保留集合中 → STANDBY_IN_ROOM（入场成功后在直播间待命，设计如此）；其它 NONE。
     * 查询失败只记日志（字段留空），不影响列表返回。
     */
    private void fillActiveReason(Long projectId, List<DevicePoolVO> vos) {
        try {
            List<String> ids = vos.stream().map(DevicePoolVO::getDeviceId).filter(StrUtil::isNotBlank).distinct().toList();
            Set<String> busy = deviceBusyPolicy != null ? deviceBusyPolicy.findBusyOrQueuedDeviceIds(ids) : Set.of();
            Set<String> reserved = rcReservedDeviceRegistry != null && projectId != null
                    ? rcReservedDeviceRegistry.reservedIds(projectId) : Set.of();
            for (DevicePoolVO vo : vos) {
                String id = vo.getDeviceId();
                if (id != null && busy.contains(id)) {
                    vo.setActiveReason(ACTIVE_REASON_EXECUTING);
                } else if (vo.getAccountStatus() == ProjectAccountStatusEnum.ACTIVE
                        || (id != null && reserved.contains(id))) {
                    vo.setActiveReason(ACTIVE_REASON_STANDBY_IN_ROOM);
                } else {
                    vo.setActiveReason(ACTIVE_REASON_NONE);
                }
            }
        } catch (Exception e) {
            log.warn("设备池 VO 补充 activeReason 失败, projectId={}", projectId, e);
        }
    }

    public Page<DevicePoolVO> queryDevicePoolByEvent(ProjectDeviceByEventQueryDTO dto) {
        Page<DevicePoolVO> page = new Page<>(dto.getCurrent(), dto.getSize());
        if (StrUtil.isBlank(dto.getEventId())) {
            return page;
        }

        Long eventId = Long.parseLong(dto.getEventId());
        DispatchEvent event = dispatchEventRepository.getById(eventId);
        if (ObjectUtil.isEmpty(event) || event.getProjectId() == null) {
            return page;
        }
        Long projectId = event.getProjectId();

        // 收集事件绑定的设备ID
        Set<String> eventDeviceIds = new HashSet<>();

        List<DispatchEventDevice> bindings = dispatchEventDeviceRepository.getService().list(
                new LambdaQueryWrapper<DispatchEventDevice>()
                        .eq(DispatchEventDevice::getEventId, eventId)
                        .isNotNull(DispatchEventDevice::getDeviceId));
        for (DispatchEventDevice b : bindings) {
            if (b.getDeviceId() != null) {
                eventDeviceIds.add(String.valueOf(b.getDeviceId()));
            }
        }

        // ★ 关键:按 trigger_time DESC 取,保证后续"按设备取最新状态"映射时,
        //   每台设备只保留最新一条记录。事件下同一设备多次派单/重试时,
        //   putIfAbsent 不带 ORDER BY 会拿到任意顺序的第一条——若该条是历史脏数据
        //   (BE_EXECUTED/IN_QUEUE),已完成并释放的设备会被误判为"队列中"。
        List<DispatchJobTask> tasks = dispatchJobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getEventId, eventId)
                        .isNotNull(DispatchJobTask::getDeviceId)
                        .orderByDesc(DispatchJobTask::getTriggerTime));
        for (DispatchJobTask t : tasks) {
            if (t.getDeviceId() != null) {
                eventDeviceIds.add(String.valueOf(t.getDeviceId()));
            }
        }

        // 从系统任务表获取事件关联的设备ID和IP（social_system_task 已加 event_id）
        // SystemTask 按 updateTime DESC,确保后续 sysStatus 取每台设备的最新一条
        List<SystemTask> systemTasks = systemTaskRepository.getService().list(
                new LambdaQueryWrapper<SystemTask>()
                        .eq(SystemTask::getEventId, eventId)
                        .orderByDesc(SystemTask::getUpdateTime));
        // SystemTask 可能 deviceId 为空，通过 deviceIp 兜底匹配设备池
        Map<String, TaskStatusEnum> systemTaskIpStatusMap = new HashMap<>();
        for (SystemTask t : systemTasks) {
            if (t.getDeviceId() != null) {
                eventDeviceIds.add(t.getDeviceId());
            }
            if (t.getTaskStatus() != null && t.getDeviceIp() != null) {
                String ip = t.getDeviceIp().contains(":")
                        ? t.getDeviceIp().substring(0, t.getDeviceIp().indexOf(":"))
                        : t.getDeviceIp();
                systemTaskIpStatusMap.put(ip, t.getTaskStatus());
            }
        }

        // 按设备取 DispatchJobTask 最新状态（基准状态）
        // 上面已按 trigger_time DESC,这里用 toMap(..., (a, b) -> a) 保留第一条 = 最新那条。
        // 旧实现用 putIfAbsent + 无序查询,会把脏的历史任务状态落到当前设备上。
        Map<String, TaskStatusEnum> deviceTaskStatusMap = tasks.stream()
                .filter(t -> t.getDeviceId() != null && t.getTaskStatus() != null)
                .collect(Collectors.toMap(
                        t -> String.valueOf(t.getDeviceId()),
                        DispatchJobTask::getTaskStatus,
                        (a, b) -> a));
        // SystemTask 状态：用来区分"实际执行中" vs "排队等待"
        // 同样取最新一条:上面已按 updateTime DESC
        Map<String, TaskStatusEnum> deviceSysTaskStatusMap = systemTasks.stream()
                .filter(t -> t.getDeviceId() != null && t.getTaskStatus() != null)
                .collect(Collectors.toMap(
                        SystemTask::getDeviceId,
                        SystemTask::getTaskStatus,
                        (a, b) -> a));

        Map<String, TaskStatusEnum> finalDeviceSysTaskStatusMap = deviceSysTaskStatusMap;

        if (CollUtil.isEmpty(eventDeviceIds)) {
            page.setTotal(0);
            return page;
        }

        // 按设备ID直接查询设备池（不通过IP，避免同一IP下不同设备ID产生重复）
        List<DispatchDevicePool> allPools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, projectId)
                        .in(DispatchDevicePool::getDeviceId, eventDeviceIds));

        if (CollUtil.isEmpty(allPools)) {
            page.setTotal(0);
            return page;
        }

        // 过滤掉 mobile_device 表中已删除的设备
        Set<String> poolDeviceIds = allPools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (CollUtil.isNotEmpty(poolDeviceIds)) {
            List<MobileDevice> mobileDevices = mobileDeviceService.listByDeviceIds(new ArrayList<>(poolDeviceIds));
            Set<String> existingDeviceIds = mobileDevices.stream()
                    .map(md -> String.valueOf(md.getId()))
                    .collect(Collectors.toSet());
            allPools = allPools.stream()
                    .filter(p -> p.getDeviceId() != null && existingDeviceIds.contains(p.getDeviceId()))
                    .toList();
            if (CollUtil.isEmpty(allPools)) {
                page.setTotal(0);
                return page;
            }
        }

        // 按 deviceId 去重
        List<DispatchDevicePool> distinctPools = allPools.stream()
                .collect(Collectors.toMap(
                        DispatchDevicePool::getDeviceId,
                        Function.identity(),
                        (a, b) -> a))
                .values().stream().toList();

        int totalDistinct = distinctPools.size();
        // 内存分页
        int fromIndex = (int) ((dto.getCurrent() - 1) * dto.getSize());
        if (fromIndex >= totalDistinct) {
            page.setTotal(totalDistinct);
            return page;
        }
        int toIndex = (int) Math.min(fromIndex + dto.getSize(), totalDistinct);
        List<DispatchDevicePool> pagePools = distinctPools.subList(fromIndex, toIndex);

        List<String> accountIds = pagePools.stream()
                .map(DispatchDevicePool::getAccountId)
                .filter(StrUtil::isNotBlank)
                .distinct()
                .toList();

        Map<String, List<String>> accountTagsMap = new HashMap<>();
        if (CollUtil.isNotEmpty(accountIds)) {
            List<Long> accountIdLongs = accountIds.stream()
                    .map(id -> {
                        try {
                            return Long.parseLong(id);
                        } catch (NumberFormatException e) {
                            return null;
                        }
                    })
                    .filter(Objects::nonNull)
                    .toList();
            if (CollUtil.isNotEmpty(accountIdLongs)) {
                List<AccountTagOrg> tagOrgs = accountTagOrgRepository.getService().list(
                        new LambdaQueryWrapper<AccountTagOrg>().in(AccountTagOrg::getAccountId, accountIdLongs));
                accountTagsMap = tagOrgs.stream()
                        .collect(Collectors.groupingBy(t -> String.valueOf(t.getAccountId()),
                                Collectors.mapping(AccountTagOrg::getTagName, Collectors.toList())));
            }
        }

        // 查询设备真实执行次数（从任务表）
        List<String> deviceIds = pagePools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(StrUtil::isNotBlank)
                .distinct()
                .toList();
        Map<String, Long> taskCountMap = new HashMap<>();
        if (CollUtil.isNotEmpty(deviceIds)) {
            List<Long> deviceIdLongs = deviceIds.stream()
                    .map(id -> {
                        try {
                            return Long.valueOf(id);
                        } catch (NumberFormatException e) {
                            return null;
                        }
                    })
                    .filter(Objects::nonNull)
                    .toList();
            if (CollUtil.isNotEmpty(deviceIdLongs)) {
                List<DispatchJobTask> allTasks = dispatchJobTaskRepository.getService().list(
                        new LambdaQueryWrapper<DispatchJobTask>()
                                .eq(DispatchJobTask::getProjectId, projectId)
                                .in(DispatchJobTask::getDeviceId, deviceIdLongs));
                taskCountMap = allTasks.stream()
                        .filter(t -> t.getDeviceId() != null)
                        .collect(Collectors.groupingBy(t -> String.valueOf(t.getDeviceId()), Collectors.counting()));
            }
        }

        Map<String, List<String>> finalAccountTagsMap = accountTagsMap;
        Map<String, Long> finalTaskCountMap = taskCountMap;
        Map<String, TaskStatusEnum> finalSystemTaskIpStatusMap = systemTaskIpStatusMap;
        List<DevicePoolVO> voList = pagePools.stream().map(pool -> {
            DevicePoolVO vo = new DevicePoolVO();
            vo.setDeviceId(pool.getDeviceId());
            vo.setDeviceIp(pool.getDeviceIp());
            vo.setAccountId(pool.getAccountId());
            vo.setAccountName(pool.getAccountName());
            // 按事件区分设备状态：同一设备在不同事件中可能执行中/队列中
            TaskStatusEnum eventTaskStatus = deviceTaskStatusMap.get(pool.getDeviceId());
            // 如果 deviceId 不匹配，尝试按 deviceIp 匹配 SystemTask 状态
            if (eventTaskStatus == null && pool.getDeviceIp() != null) {
                eventTaskStatus = finalSystemTaskIpStatusMap.get(pool.getDeviceIp());
            }
            if (eventTaskStatus != null) {
                // DispatchJobTask IN_EXECUTION 但 SystemTask 仍为排队状态 → 队列中
                if (TaskStatusEnum.IN_EXECUTION.equals(eventTaskStatus)) {
                    TaskStatusEnum sysStatus = finalDeviceSysTaskStatusMap.get(pool.getDeviceId());
                    if (sysStatus == null && pool.getDeviceIp() != null) {
                        sysStatus = finalSystemTaskIpStatusMap.get(pool.getDeviceIp());
                    }
                    if (sysStatus == TaskStatusEnum.BE_EXECUTED || sysStatus == TaskStatusEnum.IN_QUEUE) {
                        vo.setAccountStatus(ProjectAccountStatusEnum.QUEUE);
                        vo.setAccountStatusName(I18nUtils.getMessage(ProjectAccountStatusEnum.QUEUE.getContent()));
                    } else {
                        vo.setAccountStatus(ProjectAccountStatusEnum.ACTIVE);
                        vo.setAccountStatusName(I18nUtils.getMessage(ProjectAccountStatusEnum.ACTIVE.getContent()));
                    }
                } else {
                    switch (eventTaskStatus) {
                        case BE_EXECUTED:
                        case IN_QUEUE:
                            vo.setAccountStatus(ProjectAccountStatusEnum.QUEUE);
                            vo.setAccountStatusName(I18nUtils.getMessage(ProjectAccountStatusEnum.QUEUE.getContent()));
                            break;
                        default:
                            vo.setAccountStatus(pool.getAccountStatus());
                            ProjectAccountStatusEnum s = pool.getAccountStatus();
                            vo.setAccountStatusName(s != null
                                    ? I18nUtils.getMessage(s.getContent())
                                    : I18nUtils.getMessage(ProjectAccountStatusEnum.IDLE.getContent()));
                            break;
                    }
                }
            } else {
                vo.setAccountStatus(pool.getAccountStatus());
                ProjectAccountStatusEnum s = pool.getAccountStatus();
                vo.setAccountStatusName(s != null
                        ? I18nUtils.getMessage(s.getContent())
                        : I18nUtils.getMessage(ProjectAccountStatusEnum.IDLE.getContent()));
            }
            Integer poolOps = pool.getOperationNum();
            vo.setDeviceTagList(finalAccountTagsMap.get(pool.getAccountId()));
            vo.setOperationNum(poolOps);
            return vo;
        }).toList();

        enrichDevicePoolVos(projectId, voList);
        page.setRecords(voList);
        page.setTotal(totalDistinct);
        return page;
    }

    public DeviceStatusNumVO getDeviceStatusNum(ProjectDeviceQueryDTO dto) {
        DeviceStatusNumVO vo = new DeviceStatusNumVO();
        if (StrUtil.isBlank(dto.getProjectId())) {
            return vo;
        }
        Long pid = Long.parseLong(dto.getProjectId());

        // 查询项目设备池所有记录
        List<DispatchDevicePool> allPools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, pid));

        if (CollUtil.isEmpty(allPools)) {
            return vo;
        }

        // 过滤掉 mobile_device 表中已删除的设备
        Set<String> poolDeviceIds = allPools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (CollUtil.isNotEmpty(poolDeviceIds)) {
            List<MobileDevice> mobileDevices = mobileDeviceService.listByDeviceIds(new ArrayList<>(poolDeviceIds));
            Set<String> existingDeviceIds = mobileDevices.stream()
                    .map(md -> String.valueOf(md.getId()))
                    .collect(Collectors.toSet());
            allPools = allPools.stream()
                    .filter(p -> p.getDeviceId() != null && existingDeviceIds.contains(p.getDeviceId()))
                    .toList();
            if (CollUtil.isEmpty(allPools)) {
                return vo;
            }
        }

        // 收集所有设备ID，查询锁定状态
        Set<String> allDeviceIds = allPools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<String> lockedDeviceIds = queryLockedDeviceIds(allDeviceIds);

        if (StrUtil.isBlank(dto.getEventId())) {
            // 无事件ID → 根据设备池状态 + is_lock 统计数量
            int idle = 0, active = 0, wait = 0, disable = 0, exception = 0;
            for (DispatchDevicePool pool : allPools) {
                if (lockedDeviceIds.contains(pool.getDeviceId())) {
                    disable++;
                } else {
                    switch (pool.getAccountStatus()) {
                        case IDLE -> idle++;
                        case ACTIVE -> active++;
                        case QUEUE -> wait++;
                        case DISABLED -> disable++;
                        case EXCEPTION -> exception++;
                    }
                }
            }
            vo.setIdleNum(idle);
            vo.setActiveNum(active);
            vo.setDisabledNum(disable);
            vo.setQueueNum(wait);
            vo.setExceptionNum(exception);
            return vo;
        }

        // 有事件ID → 查询事件关联的设备 + 事件执行任务后的数量
        Long eid = Long.parseLong(dto.getEventId());

        // 1. 先查 DispatchEventDevice 绑定的设备（指定设备模式）
        List<DispatchEventDevice> bindings = dispatchEventDeviceRepository.getService().list(
                new LambdaQueryWrapper<DispatchEventDevice>().eq(DispatchEventDevice::getEventId, eid));
        Set<String> boundDeviceIds = bindings.stream()
                .map(d -> String.valueOf(d.getDeviceId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        // 2. 如果没有绑定设备，从 DispatchJobTask 中查询事件关联的设备（随机设备模式/水位）
        if (CollUtil.isEmpty(boundDeviceIds)) {
            List<DispatchJobTask> tasks = dispatchJobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getEventId, eid));
            boundDeviceIds = tasks.stream()
                    .map(t -> String.valueOf(t.getDeviceId()))
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            if (CollUtil.isEmpty(boundDeviceIds)) {
                return vo;
            }
        }

        // 3. 从项目设备池筛选事件关联的设备（按 deviceId 去重）
        Set<String> finalBoundDeviceIds = boundDeviceIds;
        List<DispatchDevicePool> pools = allPools.stream()
                .filter(p -> finalBoundDeviceIds.contains(p.getDeviceId()))
                .toList();
        List<DispatchDevicePool> distinctPools = pools.stream()
                .collect(Collectors.toMap(
                        DispatchDevicePool::getDeviceId,
                        Function.identity(),
                        (a, b) -> a))
                .values().stream().toList();

        int idle = 0, active = 0, wait = 0, disable = 0, exception = 0;
        for (DispatchDevicePool pool : distinctPools) {
            if (lockedDeviceIds.contains(pool.getDeviceId())) {
                disable++;
                continue;
            }
            switch (pool.getAccountStatus()) {
                case IDLE -> idle++;
                case ACTIVE -> active++;
                case QUEUE -> wait++;
                case DISABLED -> disable++;
                case EXCEPTION -> exception++;
            }
        }

        vo.setIdleNum(idle);
        vo.setActiveNum(active);
        vo.setDisabledNum(disable);
        vo.setQueueNum(wait);
        vo.setExceptionNum(exception);
        return vo;
    }

    private Set<String> queryLockedDeviceIds(Set<String> deviceIds) {
        if (CollUtil.isEmpty(deviceIds)) {
            return Collections.emptySet();
        }
        List<MobileDevice> mobileDevices = mobileDeviceService.listByDeviceIds(new ArrayList<>(deviceIds));
        return mobileDevices.stream()
                .filter(md -> md != null && Boolean.TRUE.equals(md.getIsLock()))
                .map(md -> String.valueOf(md.getId()))
                .collect(Collectors.toSet());
    }

    public boolean checkLabelDevice(DispatchCheckLabelDTO dto) {
        if (CollUtil.isEmpty(dto.getTagIds()) || CollUtil.isEmpty(dto.getDeviceIds())) {
            return false;
        }
        List<Long> tagIdLongs = dto.getTagIds().stream()
                .map(id -> {
                    try {
                        return Long.parseLong(id);
                    } catch (NumberFormatException e) {
                        return null;
                    }
                })
                .filter(Objects::nonNull).toList();
        if (CollUtil.isEmpty(tagIdLongs)) {
            return false;
        }
        List<Long> accountIds = accountTagOrgRepository.getService().list(
                        new LambdaQueryWrapper<AccountTagOrg>()
                                .in(AccountTagOrg::getTagId, tagIdLongs))
                .stream().map(AccountTagOrg::getAccountId).distinct().toList();
        if (CollUtil.isEmpty(accountIds)) {
            return false;
        }
        Set<String> labelDeviceIds = dispatchDevicePoolRepository.getService().list(
                        new LambdaQueryWrapper<DispatchDevicePool>()
                                .in(DispatchDevicePool::getAccountId,
                                        accountIds.stream().map(String::valueOf).toList()))
                .stream().map(DispatchDevicePool::getDeviceId).collect(Collectors.toSet());
        return labelDeviceIds.stream().anyMatch(dto.getDeviceIds()::contains);
    }

    public List<DevicePoolLabelVO> queryDevicePoolLabel(ProjectDelOrQueryDTO dto) {
        if (dto == null || StrUtil.isBlank(dto.getProjectId())) {
            return new ArrayList<>();
        }
        Long projectId = Long.parseLong(dto.getProjectId());
        List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, projectId));
        if (CollUtil.isEmpty(pools)) {
            return new ArrayList<>();
        }
        List<Long> accountIds = pools.stream()
                .map(DispatchDevicePool::getAccountId)
                .filter(StrUtil::isNotBlank)
                .map(id -> {
                    try {
                        return Long.parseLong(id);
                    } catch (NumberFormatException e) {
                        return null;
                    }
                })
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (CollUtil.isEmpty(accountIds)) {
            return new ArrayList<>();
        }
        List<AccountTagOrg> tagOrgs = accountTagOrgRepository.getService().list(
                new LambdaQueryWrapper<AccountTagOrg>()
                        .in(AccountTagOrg::getAccountId, accountIds)
                        .isNotNull(AccountTagOrg::getTagName));
        if (CollUtil.isEmpty(tagOrgs)) {
            return new ArrayList<>();
        }
        return tagOrgs.stream()
                .collect(Collectors.toMap(AccountTagOrg::getTagId, AccountTagOrg::getTagName,
                        (a, b) -> a, LinkedHashMap::new))
                .entrySet().stream()
                .map(e -> {
                    DevicePoolLabelVO vo = new DevicePoolLabelVO();
                    vo.setTagId(String.valueOf(e.getKey()));
                    vo.setTagName(e.getValue());
                    return vo;
                })
                .toList();
    }
}
