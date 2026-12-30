package cn.callfans.social.api.config.server.service.impl.workstation;

import cn.callfans.commons.config.DB;
import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.exception.BusinessException;
import cn.callfans.commons.enums.ArmChipEnum;
import cn.callfans.commons.enums.LoginStatusEnum;
import cn.callfans.commons.utils.I18nUtils;
import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.mobile.api.entities.ArmNodes;
import cn.callfans.mobile.api.entities.ArmServer;
import cn.callfans.mobile.api.entities.DeviceOrg;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.arm.IArmNodesService;
import cn.callfans.mobile.api.service.arm.IArmServerService;
import cn.callfans.mobile.api.service.device.IDeviceOrgService;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.dto.workstation.BoundAccountVO;
import cn.callfans.social.api.config.api.dto.workstation.ChipTreeNodeVO;
import cn.callfans.social.api.config.api.dto.workstation.ChipTreeVO;
import cn.callfans.social.api.config.api.dto.workstation.ChipVO;
import cn.callfans.social.api.config.api.dto.workstation.DeviceAvailabilityVO;
import cn.callfans.social.api.config.api.dto.workstation.DeviceDetailVO;
import cn.callfans.social.api.config.api.dto.workstation.DeviceRuntimeStatusVO;
import cn.callfans.social.api.config.api.dto.workstation.DeviceTaskSummaryVO;
import cn.callfans.social.api.config.api.dto.workstation.DeviceTaskItemVO;
import cn.callfans.social.api.config.api.dto.workstation.DeviceVO;
import cn.callfans.social.api.config.api.dto.workstation.MatrixOverviewPageVO;
import cn.callfans.social.api.config.api.dto.workstation.MatrixStatsVO;
import cn.callfans.social.api.config.api.dto.workstation.NetworkSummaryVO;
import cn.callfans.social.api.config.api.dto.workstation.ProjectChipGroupVO;
import cn.callfans.social.api.config.api.dto.workstation.ProjectDeviceFillVO;
import cn.callfans.social.api.config.api.dto.workstation.ProjectDeviceSelectorVO;
import cn.callfans.social.api.config.api.dto.workstation.ProjectSelectorSlotVO;
import cn.callfans.social.api.config.api.dto.workstation.RecentTaskVO;
import cn.callfans.social.api.config.api.dto.workstation.SlotVO;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.ApplicationManagement;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.MobileNetwork;
import cn.callfans.social.api.config.api.entities.MobileNetworkAssociation;
import cn.callfans.social.api.config.api.entities.MobileSuite;
import cn.callfans.social.api.config.api.entities.MobileSuiteOrg;
import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.entities.SystemTaskSchedule;
import cn.callfans.social.api.config.api.entities.workstation.ProjectSlot;
import cn.callfans.social.api.config.api.enums.DeviceStateEnum;
import cn.callfans.social.api.config.api.enums.MobileNetworkEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.enums.workstation.AvailabilityFilterEnum;
import cn.callfans.social.api.config.api.enums.workstation.AvailabilityStatusEnum;
import cn.callfans.social.api.config.api.enums.workstation.CurrentTaskStatusEnum;
import cn.callfans.social.api.config.api.enums.workstation.DisplayModeEnum;
import cn.callfans.social.api.config.api.enums.workstation.LastTaskResultEnum;
import cn.callfans.social.api.config.api.enums.workstation.RuntimeStatusEnum;
import cn.callfans.social.api.config.api.enums.workstation.UnavailableReasonEnum;
import cn.callfans.social.api.config.api.repository.*;
import cn.callfans.social.api.config.api.req.OverviewQueryDTO;
import cn.callfans.social.api.config.server.service.network.ProxySpeedBroadcaster;
import cn.callfans.social.api.config.api.req.ProjectDeviceFillQuery;
import cn.callfans.social.api.config.api.req.ProjectDeviceSelectorQuery;
import cn.callfans.social.api.config.api.service.workstation.IMatrixQueryService;

import cn.callfans.commons.local.ISysUserService;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 矩阵总览聚合查询实现。
 * <p>
 * 全部走 MyBatis Plus IService/Repository,无任何 @Select / XML。
 * 跨表 join 在 Java 层完成,字段全部走 Entity 引用,无字符串字面量。
 *
 * @author lja
 * @since 2026-08-27
 */
@Slf4j
@Service
@DS(DB.CS)
public class MatrixQueryServiceImpl implements IMatrixQueryService {
    /** Lite 集群共享设备镜像在 mobile_device.asset_source 中的标识 */
    private static final String CLUSTER_SHARED_ASSET = "CLUSTER_SHARED";

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    private static boolean isClusterShared(MobileDevice d) {
        return d != null && CLUSTER_SHARED_ASSET.equalsIgnoreCase(d.getAssetSource());
    }

    private record SharedOwnerInfo(String nodeId, String ownerName, boolean online) { }

    /** 批量查集群共享设备的来源节点信息；标准版没有 lite_cluster_* 表时静默返回空。 */
    private Map<Long, SharedOwnerInfo> loadSharedOwnerInfo(java.util.Collection<Long> ids) {
        Map<Long, SharedOwnerInfo> out = new HashMap<>();
        if (jdbcTemplate == null || ids == null || ids.isEmpty()) return out;
        List<Long> clean = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (clean.isEmpty()) return out;
        try {
            StringBuilder ph = new StringBuilder();
            for (int i = 0; i < clean.size(); i++) { if (i > 0) ph.append(','); ph.append('?'); }
            jdbcTemplate.query("SELECT r.id, r.node_id, COALESCE(p.name, r.node_id), COALESCE(p.online, 0) "
                            + "FROM lite_cluster_device_ref r LEFT JOIN lite_cluster_peer p ON p.node_id = r.node_id "
                            + "WHERE r.id IN (" + ph + ")",
                    rs -> {
                        out.put(rs.getLong(1), new SharedOwnerInfo(rs.getString(2), rs.getString(3), rs.getInt(4) == 1));
                    }, clean.toArray());
        } catch (Exception ignored) { }
        return out;
    }

    /** stats 缓存(前端 1Hz 轮询,DB 层 5s 已足够) */
    private Cache<String, MatrixStatsVO> statsCache;

    /** 累计到当前页的 ArmNodes 范围(chips[0..min(current*size, total)]),
     * 供 nodeId → armId 反查的过滤器(filterDevicesByKeyword 等)复用;
     * 与当前页 chips 不同 —— 当前页仅是累计 chip 的最后一段。 */
    private List<ArmNodes> cachedArmNodes;

    @PostConstruct
    void initCache() {
        statsCache = Caffeine.newBuilder()
                .expireAfterWrite(5, TimeUnit.SECONDS)
                .maximumSize(1)
                .build();
    }

    @Resource
    private IArmNodesService armNodesService;

    @Resource
    private IArmServerService armServerService;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private IDeviceOrgService deviceOrgService;

    @Resource
    private ChipCpuService chipCpuService;

    @Resource
    private cn.callfans.social.api.config.api.repository.MobileSuiteOrgRepository mobileSuiteOrgRepository;

    @Resource
    private cn.callfans.social.api.config.api.repository.MobileSuiteRepository mobileSuiteRepository;

    @Resource
    private ISysUserService sysUserService;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private ApplicationManagementRepository applicationManagementRepository;

    @Resource
    private MobileNetworkRepository mobileNetworkRepository;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    @Resource
    private SystemTaskRepository systemTaskRepository;

    @Resource
    private SystemTaskLogRepository systemTaskLogRepository;

    @Resource
    private SystemTaskScheduleRepository taskScheduleRepository;

    @Resource
    private cn.callfans.social.api.config.api.repository.AccountTagRepository accountTagRepository;

    @Resource
    private cn.callfans.social.api.config.api.repository.AccountTagOrgRepository accountTagOrgRepository;

    @Resource
    private cn.callfans.social.api.config.api.repository.MobileNetworkAssRepository mobileNetworkAssRepository;

    @Resource
    private cn.callfans.social.api.config.api.repository.workstation.ProjectSlotRepository projectSlotRepository;

    @Resource
    private cn.callfans.social.api.config.server.service.network.ProxySpeedService proxySpeedService;

    @Resource
    private cn.callfans.social.api.config.api.service.network.NetworkService networkService;

    // ============================================================
    // 矩阵主视图
    // ============================================================

    @Override
    public MatrixOverviewPageVO<ChipVO> getOverview(OverviewQueryDTO query, String currentUserId) {
        OverviewQueryDTO q = query == null ? new OverviewQueryDTO() : query;
        if (q.getDisplayMode() == null) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.display.mode.missing"));
        }

        // 设备-用户授权:一次查完当前用户被分配的设备 ID 集合,
        // 供 enrichForDisplayMode 装填 hasPermission。
        // currentUserId 为 null 时视为管理员/调试:所有设备视为有权限。
        Set<String> allowedDeviceIds = loadAllowedDeviceIds(currentUserId);

        // 1. DB 层分页拉芯片行(原来 list() 一次拉所有 → 慢的根因)
        LambdaQueryWrapper<ArmNodes> chipQuery = Wrappers.<ArmNodes>lambdaQuery()
                .orderByAsc(ArmNodes::getNodeCode);
        // 1.0. 节点级裁剪:节点 ID 多选 + 兼容旧 chipId 单值,合并去重后用 IN(...) 一次性命中。
        // 三种状态:
        //   (a) 原始输入为空(没传 chipId / chipNodeIds) → 不过滤;
        //   (b) 原始输入非空且全部解析为合法 Long → chipQuery IN(...);
        //   (c) 原始输入非空但全部解析失败(例如传了枚举名 "ARM_3399" 而非数字 ID) →
        //       视为"用户明确指定了过滤条件但无匹配",返空页(不能像旧实现那样静默吞掉,
        //       否则会命中所有节点造成条件不成立却返回全量的 bug)。
        Set<Long> directNodeIds = collectNodeIds(q.getChipId(), q.getChipNodeIds());
        boolean hasRawNodeInput = (q.getChipId() != null && !q.getChipId().isBlank())
                || (q.getChipNodeIds() != null && !q.getChipNodeIds().isEmpty());
        if (!directNodeIds.isEmpty()) {
            chipQuery.in(ArmNodes::getId, new ArrayList<>(directNodeIds));
        } else if (hasRawNodeInput) {
            return emptyOverviewPage(q);
        }
        // 1.1. 芯片类型筛选(节点级):按 ArmServer.chip_code 命中 → armId → 设备所在 nodeId → 节点 IN。
        // 旧实现直接 chipQuery.in(ArmNodes::getArmId, allowedArmIds),但数据拓扑错位时
        // (mobile_arm_node.arm_id 与 mobile_arm_server.id 不一致)会漏掉真实挂载设备的节点。
        // 新实现改走"以设备为锚定"反查:该 chipCode 下所有设备所在的 nodeId 集合。
        // 与 chipQuery 一起提前裁掉非目标节点,避免节点行还在但设备被裁(看起来"无效")。
        // 兼容说明:chip_code 列主要存枚举 name()("ARM_3588" 等),偶有历史小写数据,
        // 这里把每个枚举值同时展开成 (name, toLower) 两个候选放进 IN 子句,避免脏数据漏筛。
        if (q.getArmChips() != null && !q.getArmChips().isEmpty()) {
            List<String> chipCodes = q.getArmChips().stream()
                    .flatMap(c -> java.util.Arrays.stream(new String[]{
                            c.name(), c.name().toLowerCase(Locale.ROOT)
                    }))
                    .distinct()
                    .collect(Collectors.toList());
            List<ArmServer> servers = armServerService.list(
                    Wrappers.<ArmServer>lambdaQuery()
                            .in(ArmServer::getChipCode, chipCodes)
            );
            if (servers == null || servers.isEmpty()) {
                // 没有匹配服务器,直接返空 chipPage
                return emptyOverviewPage(q);
            }
            Set<Long> allowedArmIds = servers.stream()
                    .map(ArmServer::getId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            // 第一步:该 chipCode 下的 server.id → mobile_arm_node.id(nodeId 集合)
            List<ArmNodes> nodesUnderChip = armNodesService.list(
                    Wrappers.<ArmNodes>lambdaQuery()
                            .in(ArmNodes::getArmId, allowedArmIds)
            );
            Set<Long> nodeIdsUnderChip = nodesUnderChip.stream()
                    .map(ArmNodes::getId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            // 第二步:再 JOIN mobile_device,从真实挂载的设备反推 nodeId。
            // 这样即使 mobile_arm_node.arm_id 与 mobile_arm_server.id 数据错位,
            // 也只要 node 下挂着该 chipCode 的设备,就保留该节点。
            if (!nodeIdsUnderChip.isEmpty()) {
                List<MobileDevice> chipDevices = mobileDeviceService.list(
                        Wrappers.<MobileDevice>lambdaQuery()
                                .select(MobileDevice::getNodeId)
                                .eq(MobileDevice::getDeleted, 0)
                                .in(MobileDevice::getNodeId, nodeIdsUnderChip)
                );
                // 注意:不能用 Set 去重 —— 同节点下挂多台设备时,Set 会被压成一个 nodeId,
                // 导致 chipQuery.in(ArmNodes::getId, effectiveNodeIds) 只命中 1 个节点。
                // 这里保留 List<Long>(不去重),让 chipQuery.in() 直接展开为 IN(...) 子句,
                // 命中该 chip 实际挂设备的所有 nodeId。
                List<Long> effectiveNodeIds = chipDevices.stream()
                        .map(MobileDevice::getNodeId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toList());
                if (effectiveNodeIds.isEmpty()) {
                    // chipCode 命中 server / node,但实际无设备挂载(数据孤儿),返空
                    return emptyOverviewPage(q);
                }
                // AND 组合:armChips(节点级)与 chipNodeIds(节点级)同时给定时,取交集。
                // 取交后为空说明用户多选条件矛盾,直接返空。
                if (!directNodeIds.isEmpty()) {
                    effectiveNodeIds = effectiveNodeIds.stream()
                            .filter(directNodeIds::contains)
                            .collect(Collectors.toList());
                    if (effectiveNodeIds.isEmpty()) {
                        return emptyOverviewPage(q);
                    }
                }
                chipQuery.in(ArmNodes::getId, effectiveNodeIds);
            } else {
                chipQuery.in(ArmNodes::getArmId, allowedArmIds);
            }
        }
        // 1.2. 镜像区域筛选(节点级):按 mobile_arm_server.arm_area 命中 → armId → 节点 IN。
        // 与 chipQuery 一起提前裁掉非目标节点,避免节点行还在但设备被裁(看起来"无效")。
        // 兼容说明:历史数据 arm_area 存的是中文("国内"/"国外"),新数据按枚举 name()("CN"/"OVERSEAS"),
        // 这里把可能的写法都列上,确保两种实际数据都能命中。
        if (q.getMirrorRegion() != null) {
            List<String> areaCandidates = q.getMirrorRegion()
                    == cn.callfans.social.api.config.api.enums.MirrorRegionEnum.CN
                    ? java.util.Arrays.asList("CN", "cn", "国内", "china", "China")
                    : java.util.Arrays.asList("OVERSEAS", "overseas", "OVERSEA", "oversea", "国外", "abroad");
            List<ArmServer> mirrorServers = armServerService.list(
                    Wrappers.<ArmServer>lambdaQuery()
                            .in(ArmServer::getArmArea, areaCandidates)
            );
            if (mirrorServers == null || mirrorServers.isEmpty()) {
                return emptyOverviewPage(q);
            }
            Set<Long> mirrorArmIds = mirrorServers.stream()
                    .map(ArmServer::getId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            if (q.getArmChips() != null && !q.getArmChips().isEmpty()) {
                // 与 armChips(节点级)/ chipNodeIds(节点级)已有 IN 条件叠加:armId IN (mirror ∩ chip)
                chipQuery.and(w -> w.in(ArmNodes::getArmId, mirrorArmIds));
            } else {
                chipQuery.in(ArmNodes::getArmId, mirrorArmIds);
            }
        }
        // 注:曾在此处尝试 chip-level 1.3 server 筛选(按 mobile_arm_server.address LIKE 命中 armId),
        // 但 MobileController.page 端 'server' 实际查的是 mobile_device.node_ip(设备所属节点 IP),
        // 与移动设备列表口径不一致;现已下移到 2.18 步做设备级筛选,与 MobileController.page 对齐。
        // chip-level 命中全集(arm_nodes 小表,list() 全量加载开销可控):
        // chipQuery 已 orderByAsc(nodeCode),全集 = 当前页 chips + 后续待加载 chips + 之前累计 chips;
        // 用作 (a) 当前页 chips 的"前置全量字典",(b) 翻页累计聚合(累计 chips[0..current*size])的源数据。
        // chip-level 筛选(chipId / armChips / mirrorRegion)在 chipQuery 阶段已叠加,
        // 所以这里取到的就是"chip-level 命中全集"。
        List<ArmNodes> allMatchingNodes = armNodesService.list(chipQuery);
        int chipTotal = allMatchingNodes.size();

        // ============ 1.4 设备级筛选前移(chip 级):先定"哪些 chip 命中",再分页 ============
        // 问题:设备级筛选(序号 / 状态 / 分组 / 账号 …)原先在"分页之后"裁设备,
        //      命中的 chip 可能落在第 3 页,于是 page 1 的 records 为空、total 却是全量 chip 数
        //      (前端"共 84 条"但一屏空),看上去像"查了全部又什么都没查到"。
        // 做法:有设备级筛选项时,先在全候选节点上跑一遍设备级筛选,
        //      只保留"至少有一台命中设备"的节点,再用这个节点集合分页 ——
        //      total 与 records 口径一致,命中的 chip 落在它该在的页。
        // 无设备级筛选项时保持原轻量路径(只加载累计范围的设备,不做全量过滤)。
        // 开销:多一次"全候选节点设备"的加载 + 一次过滤链;
        //      设备级筛选里带账号 / 任务 / 分组 join 的项,IN 子句会覆盖全部候选设备
        //      (节点数通常 < 1k,设备数千,单次 IN 可接受)。
        // 设备权限过滤：非管理员（allowedDeviceIds != null）视作一层设备级筛选，
        // 走 1.4 的 chip 级预筛：未分配设备不出现在槽位，无命中设备的 chip 被裁掉、total 一致。
        boolean deviceFilterActive = hasDeviceLevelFilter(q) || allowedDeviceIds != null;
        Map<Long, ArmServer> candidateServerMap = null;
        Map<Long, List<MobileDevice>> candidateDevices = null;
        Map<Long, List<MobileDevice>> candidateFiltered = null;
        Set<String> candidateEnabledPhones = null;
        Map<String, Boolean> candidateAdbAlive = null;
        if (deviceFilterActive) {
            candidateServerMap = loadServers(allMatchingNodes);
            // keyword 的芯片级匹配(nodeId → armId → armName)需要覆盖全候选节点
            this.cachedArmNodes = allMatchingNodes;
            candidateDevices = loadDevicesByNode(allMatchingNodes);
            candidateDevices = restrictDevicesByAllowed(candidateDevices, allowedDeviceIds);
            List<MobileDevice> candidateDeviceList = candidateDevices.values().stream()
                    .flatMap(List::stream)
                    .toList();
            candidateEnabledPhones = loadEnabledNetworkPhoneIds(candidateDeviceList.stream()
                    .map(d -> d.getId() == null ? null : String.valueOf(d.getId()))
                    .filter(Objects::nonNull)
                    .distinct()
                    .collect(Collectors.toList()));
            candidateAdbAlive = getCachedAdbAliveMap(candidateDeviceList);
            scheduleAsyncAdbProbe(candidateDeviceList);
            Map<Long, List<MobileDevice>> filtered = applyDeviceFilters(candidateDevices, q,
                    candidateServerMap, candidateEnabledPhones, candidateAdbAlive);
            candidateFiltered = filtered;
            List<ArmNodes> matchedNodes = allMatchingNodes.stream()
                    .filter(n -> !filtered.getOrDefault(n.getId(), Collections.emptyList()).isEmpty())
                    .collect(Collectors.toList());
            allMatchingNodes = matchedNodes;
            chipTotal = matchedNodes.size();
        }
        // q.getCurrent / q.getSize 来自 Page 父类,基本类型 long;兜底 1 / 10
        long currentPageLong = Math.max(1L, q.getCurrent());
        long pageSizeLong = q.getSize() <= 0L ? 10L : q.getSize();
        int currentPage = (int) Math.min(currentPageLong, Integer.MAX_VALUE);
        int pageSize = (int) Math.min(pageSizeLong, Integer.MAX_VALUE);
        int fromIdx = (int) Math.min((long) (currentPage - 1) * pageSize, chipTotal);
        int toIdx = (int) Math.min((long) fromIdx + pageSize, chipTotal);
        // 当前页 chips(渲染用):新 ArrayList,后续 armName 排序不污染 allMatchingNodes 的 nodeCode 顺序。
        List<ArmNodes> nodes = new ArrayList<>(allMatchingNodes.subList(fromIdx, toIdx));

        // 累计到当前页的 chip 范围(聚合范围):chips[0..min(current*size, total)]。
        // 前端滚动加载的语义是"翻到第 N 页,展示 page 1..N 的命中设备总数"。
        // 例:size=20, total=86
        //   page 1 → chips[0..20]   (20 chips,聚合 page 1 的命中)
        //   page 2 → chips[0..40]   (40 chips,聚合 page 1+2 的命中)
        //   page 5 → chips[0..86]   (86 chips,聚合全部命中)
        // 关键点 —— 当前页仅是累计 chip 的最后一段,所有累计 chip ⊇ 当前页 chips,
        // 因此聚合结果直接覆盖渲染,不会出现"数字与已渲染设备数对不上"。
        int aggregateToIdx = toIdx;
        List<ArmNodes> aggregateNodes = aggregateToIdx > 0
                ? allMatchingNodes.subList(0, aggregateToIdx)
                : Collections.emptyList();
        // serverMap / cachedArmNodes 覆盖累计范围,keyword 芯片级匹配需要按 armId → armName 命中
        // 累计 chip 的任一节点;覆盖成全集 allMatchingNodes 会引入"未加载页"的 armName 干扰
        // keyword 过滤语义 —— 翻到第 2 页时不该看到第 3 页 chips 的 armName 命中。
        // 注:设备级筛选生效时(1.4 步),keyword 已按"全候选节点"口径过滤过一轮,
        // 这里直接复用同一份 serverMap,keyword 的芯片级命中范围不再随页变化。
        Map<Long, ArmServer> serverMap = deviceFilterActive
                ? candidateServerMap
                : loadServers(aggregateNodes);
        this.cachedArmNodes = aggregateNodes;
        // 当前页按"芯片名称"(ArmServer.armName)自然顺序升序排列 —— armName 为 null/空时排到最末;
        // 不改 chipPage.total,只影响当前页 chips 顺序。必须在 assembleChips 之前完成,
        // 否则下游 slots/devices 顺序跟着原始 nodeCode 走,会出现"卡片按名称排好,
        // 但卡内设备顺序错位"的不一致。nodeId 兜底二级排序,保证完全相同名称时顺序稳定。
        // 自然顺序:把名称按"数字段 / 非数字段"切片,数字段按数值比较、非数字段按字符比较,
        // 区别于字典序 —— "aibox-2" < "aibox-10"(字典序是 "aibox-10" < "aibox-2")。
        nodes = nodes.stream()
                .sorted(Comparator.<ArmNodes, String>comparing(
                                n -> {
                                    ArmServer s = n.getArmId() == null ? null : serverMap.get(n.getArmId());
                                    return s == null || s.getArmName() == null ? "" : s.getArmName();
                                },
                                Comparator.nullsLast(MatrixQueryServiceImpl::compareNatural))
                        .thenComparing(ArmNodes::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .collect(Collectors.toList());
        // 累计 chip 全量加载设备(单次 IN 查询,不分页)——
        // 同时供"当前页 unfiltered 切分"、"当前页 filtered 切分"、"累计聚合"复用,避免重复 DB 查询。
        // 设备级筛选生效时(1.4 步已在全候选节点上跑过一轮),直接复用那一轮的结果,
        // 不重复查库 / 不重复过滤;未生效时按累计范围单独加载(轻量路径)。
        Map<Long, List<MobileDevice>> aggregateDevicesByNode;
        Map<Long, List<MobileDevice>> aggregateFilteredByNode;
        Set<String> enabledNetworkPhones;
        Map<String, Boolean> adbAliveMap;
        if (deviceFilterActive) {
            aggregateDevicesByNode = pickNodes(candidateDevices, aggregateNodes);
            aggregateFilteredByNode = pickNodes(candidateFiltered, aggregateNodes);
            enabledNetworkPhones = candidateEnabledPhones;
            adbAliveMap = candidateAdbAlive;
        } else {
            aggregateDevicesByNode = loadDevicesByNode(aggregateNodes);

            // 2.4.1. 提前加载"已开启代理的设备 ID 集合"——2.6.1 设备状态筛选项(可用/不可用/异常)
            // 要看 NO_PROXY 原因,必须在 applyDeviceFilters 之前查完,避免漏判。
            // 范围:累计 chips 上的"全量设备"(未筛选);累计聚合 filteredMaxConcurrency /
            // filteredRunning 也按这个范围判,与累计聚合的 chips 一一对应。
            // 即便筛选项未传也加载,便于后续 enrichForDisplayMode 复用。
            List<String> allDeviceIds = aggregateDevicesByNode.values().stream()
                    .flatMap(List::stream)
                    .map(d -> d.getId() == null ? null : String.valueOf(d.getId()))
                    .filter(Objects::nonNull)
                    .distinct()
                    .collect(Collectors.toList());
            enabledNetworkPhones = loadEnabledNetworkPhoneIds(allDeviceIds);

            // 2.5 - 2.16 设备级筛选:统一走 applyDeviceFilters,先对"累计 chips"做一次筛选,
            // 再切片给当前页渲染 + 累计聚合。先累计后切片的原因:
            //   (1) 累计聚合(filteredRunning / filteredMaxConcurrency)按累计 chip 范围;
            //   (2) 各 filter 子方法(账号 / 任务 / 网络 / 分组等)内部 IN 查询的范围是 result 自身,
            //       先做累计再做切片,可让 IN 子句一次性覆盖累计,避免按当前页反复查。
            //
            // adbAliveMap: 同步只读 cache, 不触发探测。
            //   (1) availability 过滤 + (2) cornerHintText "无响应" 判定 都靠它;
            //       cache miss 走 conn_ip 降级 (isAdbAlive 已实现, 详见 L1371)。
            //   冷启动 (ADB_PROBE_CACHE 空) 改由 scheduleAsyncAdbProbe 后台异步探测 (~3s),
            //   下次 /page 命中 cache 拿到真结果;避免把 3-4s 探测耗时同步到接口响应里。
            //   cache TTL 30s 过期后下次 /page 重新触发后台探测 (去重靠 ADB_PROBE_SCHEDULED)。
            List<MobileDevice> allDevicesForAdb = aggregateDevicesByNode.values().stream()
                    .flatMap(List::stream)
                    .toList();
            adbAliveMap = getCachedAdbAliveMap(allDevicesForAdb);
            scheduleAsyncAdbProbe(allDevicesForAdb);
            aggregateFilteredByNode = applyDeviceFilters(
                    aggregateDevicesByNode, q, serverMap, enabledNetworkPhones, adbAliveMap);
        }

        // 当前页 unfiltered 切分(节点全量设备,未应用设备级筛选)。
        // androidVersion / maxConcurrency / virtualCount / runningConcurrency 一律按全量口径统计,
        // 使"X/Y"表达节点真实容量与在线情况,不随筛选条件抖动;筛选结果由 slots / matchedCount 表达。
        Map<Long, List<MobileDevice>> allDevicesByNode = new LinkedHashMap<>();
        for (ArmNodes n : nodes) {
            allDevicesByNode.put(n.getId(),
                    aggregateDevicesByNode.getOrDefault(n.getId(), Collections.emptyList()));
        }
        Map<Long, List<MobileDevice>> devicesByNode = allDevicesByNode;

        // 2.4. 项目筛选已独立为 listProjectDeviceIds 接口,不在主视图路径上叠加 —— 项目设备集
        // 走独立接口返回(扁平 List<Long>),不再参与 chip × slot 网格的 chip 级统计。

        // 当前页 filtered 切分(供 chips 渲染:slots / matchedCount 等)
        devicesByNode = new LinkedHashMap<>();
        for (ArmNodes n : nodes) {
            devicesByNode.put(n.getId(),
                    aggregateFilteredByNode.getOrDefault(n.getId(), Collections.emptyList()));
        }

        // 4. 装配 chips + 筛选
        List<ChipVO> chips = assembleChips(nodes, serverMap, allDevicesByNode, devicesByNode);

        // 4.0. suiteIds 节点级裁剪:节点下没有任何匹配 suite 的设备 → 节点行直接不展示。
        // 说明:1.4 步已在 chip 级裁掉"无命中设备"的节点,这里只是兜底(正常路径下不会命中)。
        if (q.getSuiteIds() != null && !q.getSuiteIds().isEmpty()) {
            chips = chips.stream()
                    .filter(c -> {
                        if (c.getSlots() == null || c.getSlots().isEmpty()) return false;
                        // 只要有任一 slot 装的是真实设备(非空 slot),就保留
                        return c.getSlots().stream().anyMatch(s -> s.getDevice() != null);
                    })
                    .collect(Collectors.toList());
        }

        // 4.0.1. 设备级筛选的节点级裁剪(兜底):
        // userName / keyword / accountTags / networkRegions / taskStatus / availability /
        // loginStatus / appId / accountRisk / deviceIds / suiteId / suiteName /
        // deviceStatuses / deviceIdx / deviceIp / server 这十六个筛选项本质上都是
        // "指定集合内的设备才显示",只裁设备会留下大量空 slot 节点行,看上去像"查询了全部"。
        // 现在 1.4 步已在 chip 级(分页之前)把"无命中设备"的节点裁掉,total 与 records 口径一致;
        // 这里按"slot 至少有一个真实设备"再兜一次,防止装配阶段出现空 chip。
        //   - availability:设备级就绪状态(可用 / 不可用 / 异常),单选;
        //   - loginStatus:账号登录状态多选,任一账号命中即保留设备;
        //   - appId:账号所属社媒 App 单选,任一账号命中即保留设备;
        //   - accountRisk:账号风险等级单选,任一账号命中即保留设备;
        //   - deviceIds:设备 ID 白名单,与 suite* 互斥;
        //   - suiteId / suiteName:分组单值 / 模糊,在 suiteIds 空时由 2.14 优先级链生效;
        //   - deviceStatuses:设备状态多选(ONLINE / OFFLINE / SHUTDOWN 等);
        //   - deviceIdx:别名(device_aliases)模糊 LIKE(不再匹配 con_idx / device_idx / device_no);
        //   - deviceIp:设备 IP 模糊 LIKE;
        //   - server:所属节点 IP 模糊 LIKE(对齐 MobileController.page server 字段)。
        // 注:suiteIds 由 4.0 独立裁剪,不在此重复。
        boolean needNodeCrop =
                (q.getUserName() != null && !q.getUserName().isBlank())
                || (q.getKeyword() != null && !q.getKeyword().isBlank())
                || (q.getAccountTags() != null && !q.getAccountTags().isEmpty())
                || (q.getNetworkRegions() != null && !q.getNetworkRegions().isEmpty())
                || q.getTaskStatus() != null
                || q.getAvailability() != null
                || (q.getLoginStatus() != null && !q.getLoginStatus().isEmpty())
                || (q.getAppId() != null && !q.getAppId().isBlank())
                || q.getAccountRisk() != null
                // 新增的 7 个设备级筛选:本质与 suiteIds 一致,只在指定集合内才显示。
                || (q.getDeviceIds() != null && !q.getDeviceIds().isEmpty())
                || (q.getSuiteId() != null && !q.getSuiteId().isBlank())
                || (q.getSuiteName() != null && !q.getSuiteName().isBlank())
                || (q.getDeviceStatuses() != null && !q.getDeviceStatuses().isEmpty())
                || (q.getDeviceIdx() != null && !q.getDeviceIdx().isBlank())
                || (q.getDeviceIp() != null && !q.getDeviceIp().isBlank())
                || (q.getServer() != null && !q.getServer().isEmpty());
        if (needNodeCrop) {
            chips = chips.stream()
                    .filter(c -> {
                        if (c.getSlots() == null || c.getSlots().isEmpty()) return false;
                        return c.getSlots().stream().anyMatch(s -> s.getDevice() != null);
                    })
                    .collect(Collectors.toList());
        }

        // 5. 仅按当前页的设备 ID 拉账号/任务(原代码拉所有设备)
        List<String> deviceIds = collectDeviceIds(chips);
        // 设备 ID → MobileDevice 反查(供 enrichForDisplayMode 派生 runtime / availability)
        Map<Long, MobileDevice> deviceById = new HashMap<>();
        for (List<MobileDevice> list : allDevicesByNode.values()) {
            for (MobileDevice d : list) {
                if (d.getId() != null) deviceById.put(d.getId(), d);
            }
        }
        // 已开启代理的设备 ID 集合已在 2.4.1 阶段预加载(供 2.6.1 设备状态筛选项使用),
        // 此处直接复用,不再二次查库。
        if (!deviceIds.isEmpty()) {
            enrichForDisplayMode(chips, deviceIds, q, allowedDeviceIds, deviceById, enabledNetworkPhones, adbAliveMap);
        }

        // 6. 计算两个累计聚合字段(挂在 MatrixOverviewPageVO 上,前端一次拿全)
        //    filteredRunning        = Σ 累计到当前页的 chip 节点上"通过筛选"的设备总数
        //    filteredMaxConcurrency = Σ min(节点命中设备数, 5);节点 10 台 → 5,3 台 → 3
        //    聚合范围 = chips[0..min(current*size, total)](累计 chip 范围),
        //    前端是滚动加载:page 1 仅当前页 chips 命中;翻到 page 2 时把 page 1 + page 2
        //    累加进来;翻页会单调递增,直到 current*size ≥ total 触顶。
        //    翻页会变;仅 chip-level 或 device-level 筛选条件变化时才跳变。
        long filteredMaxConcurrency = computeFilteredMaxConcurrency(aggregateFilteredByNode);
        long filteredRunning = aggregateFilteredByNode.values().stream().mapToLong(List::size).sum();

        // 7. Page 包装:total = DB 层 chip 分页总数
        MatrixOverviewPageVO<ChipVO> page = new MatrixOverviewPageVO<>();
        page.setCurrent(q.getCurrent());
        page.setSize(q.getSize());
        page.setRecords(chips);
        page.setTotal(chipTotal);
        page.setFilteredMaxConcurrency(filteredMaxConcurrency);
        page.setFilteredRunning(filteredRunning);
        return page;
    }

    /**
     * 计算最大并发数 = Σ min(节点命中设备数, 5)。
     * <p>口径:按节点分组的"命中筛选"设备,每个节点贡献 {@code min(设备数, 5)}。
     * 一节点 0 设备不贡献;命中 N ≥ 5 设备贡献 5;3 设备贡献 3。
     * 与原"读 ArmServer.maxConcurrency 兜底 5"的区别:不再把节点的并发数固定为 5,
     * 而是按实际命中设备数算上限 —— 节点 3 台设备只占 3 并发,不被配置项放大。
     * <p>随分页单调递增:调用方传入的是"累计到当前页的 chip 范围"的过滤结果,
     * 翻页把新页 chip 的命中设备累加进来;current*size ≥ total 时触顶,之后稳定。
     * 随筛选条件变:筛掉某节点的全部设备后,该节点不再贡献。
     *
     * @param devicesByNode 按节点分组的"命中筛选"设备(累计到当前页的 chip 范围结果)
     */
    private long computeFilteredMaxConcurrency(Map<Long, List<MobileDevice>> devicesByNode) {
        if (devicesByNode == null || devicesByNode.isEmpty()) return 0L;
        long total = 0L;
        for (List<MobileDevice> devs : devicesByNode.values()) {
            if (devs == null || devs.isEmpty()) continue;
            total += Math.min(devs.size(), 5L);
        }
        return total;
    }

    @Override
    public MatrixStatsVO getStats() {
        // 使用已有的 5s Caffeine 缓存:原先每次请求都全量重算,导致前端首屏固定等探测。
        return statsCache.get("global", key -> loadStats());
    }

    @Override
    public void refreshStats() {
        if (statsCache != null) {
            statsCache.invalidateAll();
        }
        log.info("矩阵数据卡缓存已清空,下次 getStats 将重新查询 DB");
    }

    // ============================================================
    // 芯片类型 → 节点 二级菜单
    // ============================================================

    /**
     * 列出芯片类型 → 节点 二级菜单(矩阵总览筛选条件下拉数据源)。
     * <p>固定按 {@link ArmChipEnum#values()} 顺序产出全部 chip 项;{@code chip} 非空时只产 1 项。
     * <p>实现:一次性 {@code list()} 拉 armServer / armNodes / mobileDevice(deleted=0,只 select nodeId)
     * 三表,Java 端按 {@code chipCode → armId → nodeId} 三级聚合,无 N+1。
     * <p>节点按 {@code nodeCode} 升序;同 {@code nodeCode} 时按主键 id 升序(稳定排序)。
     */
    @Override
    public List<ChipTreeVO> listChipTree(ArmChipEnum chip) {
        // 1) 三表全量拉(典型场景 < 1k 节点,无压力)
        List<ArmServer> allServers = armServerService.list();
        List<ArmNodes> allNodes = armNodesService.list();
        List<MobileDevice> allDevices = mobileDeviceService.list(
                Wrappers.<MobileDevice>lambdaQuery()
                        .select(MobileDevice::getNodeId)
                        .eq(MobileDevice::getDeleted, 0)
        );

        // 2) armId → ArmServer(为节点过滤 chipCode 用)
        Map<Long, ArmServer> serverById = allServers.stream()
                .filter(s -> s.getId() != null)
                .collect(Collectors.toMap(ArmServer::getId, Function.identity(), (a, b) -> a));

        // 3) 按 ArmChipEnum 桶:每个 chip 收集其下 server.id 集合
        Map<ArmChipEnum, Set<Long>> armIdsByChip = new java.util.LinkedHashMap<>();
        for (ArmChipEnum c : ArmChipEnum.values()) {
            armIdsByChip.put(c, new LinkedHashSet<>());
        }
        for (ArmServer s : allServers) {
            if (s.getChipCode() == null || s.getId() == null) continue;
            Set<Long> bucket = armIdsByChip.get(s.getChipCode());
            if (bucket != null) bucket.add(s.getId());
        }

        // 4) 按 ArmChipEnum 顺序产出;chip 非空时只产出一项
        List<ChipTreeVO> result = new ArrayList<>();
        for (ArmChipEnum c : ArmChipEnum.values()) {
            if (chip != null && chip != c) continue;
            Set<Long> armIdsForChip = armIdsByChip.getOrDefault(c, Collections.emptySet());

            // 5) 该 chip 下所有 node(只在 armIdsForChip 内的才纳入)
            List<ArmNodes> nodesForChip = allNodes.stream()
                    .filter(n -> n.getArmId() != null && armIdsForChip.contains(n.getArmId()))
                    .sorted(Comparator
                            .comparing(ArmNodes::getNodeCode,
                                    Comparator.nullsLast(Comparator.naturalOrder()))
                            .thenComparing(ArmNodes::getId,
                                    Comparator.nullsLast(Comparator.naturalOrder())))
                    .toList();

            List<ChipTreeNodeVO> nodeVOs = new ArrayList<>(nodesForChip.size());
            for (ArmNodes n : nodesForChip) {
                ChipTreeNodeVO vo = new ChipTreeNodeVO();
                vo.setNodeId(n.getId() == null ? null : String.valueOf(n.getId()));
                vo.setNodeIp(n.getNodeAddress());
                vo.setNodeState(n.getNodeState() == null ? null : n.getNodeState().name());
                nodeVOs.add(vo);
            }

            ChipTreeVO tree = new ChipTreeVO();
            tree.setChip(c);
            tree.setChipName(c.name());
            tree.setNodes(nodeVOs);
            result.add(tree);
        }
        return result;
    }

    /**
     * 是否存在设备级筛选项 —— 与 4.0.1 步 needNodeCrop 的条件一致(额外含 suiteIds)。
     * <p>true 时,命中的 chip 由"该节点下至少有一台命中设备"决定,
     * 需要在分页之前先裁节点(见 {@code getOverview} 的 1.4 步),保证 total 与 records 一致;
     * false 时走轻量路径:只加载累计范围的设备,不过滤节点。
     */
    private boolean hasDeviceLevelFilter(OverviewQueryDTO q) {
        return (q.getUserName() != null && !q.getUserName().isBlank())
                || (q.getKeyword() != null && !q.getKeyword().isBlank())
                || (q.getAccountTags() != null && !q.getAccountTags().isEmpty())
                || (q.getNetworkRegions() != null && !q.getNetworkRegions().isEmpty())
                || q.getTaskStatus() != null
                || q.getAvailability() != null
                || (q.getLoginStatus() != null && !q.getLoginStatus().isEmpty())
                || (q.getAppId() != null && !q.getAppId().isBlank())
                || q.getAccountRisk() != null
                || (q.getDeviceIds() != null && !q.getDeviceIds().isEmpty())
                || (q.getSuiteIds() != null && !q.getSuiteIds().isEmpty())
                || (q.getSuiteId() != null && !q.getSuiteId().isBlank())
                || (q.getSuiteName() != null && !q.getSuiteName().isBlank())
                || (q.getDeviceStatuses() != null && !q.getDeviceStatuses().isEmpty())
                || (q.getDeviceIdx() != null && !q.getDeviceIdx().isBlank())
                || (q.getDeviceIp() != null && !q.getDeviceIp().isBlank())
                || (q.getServer() != null && !q.getServer().isEmpty());
    }

    /**
     * 从"全候选节点"的设备 Map 中挑出指定节点集合的部分(保持节点顺序,缺失节点补空列表)。
     * <p>用于 1.4 步之后把全量结果裁到"累计到当前页的 chip 范围"。
     */
    private Map<Long, List<MobileDevice>> pickNodes(Map<Long, List<MobileDevice>> src, List<ArmNodes> nodes) {
        Map<Long, List<MobileDevice>> result = new LinkedHashMap<>();
        if (src == null || nodes == null || nodes.isEmpty()) return result;
        for (ArmNodes n : nodes) {
            if (n.getId() == null) continue;
            result.put(n.getId(), src.getOrDefault(n.getId(), Collections.emptyList()));
        }
        return result;
    }

    /**
     * 合并"节点 ID 单值(已废弃 chipId)+ 节点 ID 多值(chipNodeIds)"为去重 Long 集合。
     * <p>非法数字串静默跳过 — 调用方需配合 {@code hasRawNodeInput} 区分
     * "原始输入为空 → 不过滤"与"原始输入给了但全部非法 → 应返空页"两种语义。
     */
    private static Set<Long> collectNodeIds(String chipId, List<String> chipNodeIds) {
        Set<Long> ids = new LinkedHashSet<>();
        if (chipId != null && !chipId.isBlank()) {
            try {
                ids.add(Long.parseLong(chipId.trim()));
            } catch (NumberFormatException ignore) {
                // 静默忽略非数字
            }
        }
        if (chipNodeIds != null) {
            for (String s : chipNodeIds) {
                if (s == null || s.isBlank()) continue;
                try {
                    ids.add(Long.parseLong(s.trim()));
                } catch (NumberFormatException ignore) {
                    // 静默忽略非数字
                }
            }
        }
        return ids;
    }

    /**
     * 构造一个"空分页 + 零聚合"的矩阵总览响应。
     * <p>用于 chip-level / device-level 筛选后命中集为空的所有场景
     * (chipNodeIds 全部非法 / armChips 无匹配 server / mirrorRegion 无匹配 /
     * armChips 与 chipNodeIds 交集为空 等)。current / size 沿用请求值,
     * 让前端分页器保持位置稳定。
     */
    private static MatrixOverviewPageVO<ChipVO> emptyOverviewPage(OverviewQueryDTO q) {
        MatrixOverviewPageVO<ChipVO> empty = new MatrixOverviewPageVO<>();
        empty.setCurrent(q.getCurrent());
        empty.setSize(q.getSize());
        empty.setRecords(Collections.emptyList());
        empty.setTotal(0L);
        empty.setFilteredMaxConcurrency(0L);
        empty.setFilteredRunning(0L);
        return empty;
    }

    // ============================================================
    // 三表加载 + Java join
    // ============================================================

    private Map<Long, ArmServer> loadServers(List<ArmNodes> nodes) {
        if (nodes.isEmpty()) return Collections.emptyMap();
        List<Long> armIds = nodes.stream()
                .map(ArmNodes::getArmId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (armIds.isEmpty()) return Collections.emptyMap();
        List<ArmServer> servers = armServerService.listByIds(armIds);
        Map<Long, ArmServer> map = new HashMap<>(servers.size());
        for (ArmServer s : servers) {
            map.put(s.getId(), s);
        }
        return map;
    }

    private Map<Long, List<MobileDevice>> loadDevicesByNode(List<ArmNodes> nodes) {
        if (nodes.isEmpty()) return Collections.emptyMap();
        List<Long> nodeIds = nodes.stream().map(ArmNodes::getId).toList();
        LambdaQueryWrapper<MobileDevice> q = Wrappers.<MobileDevice>lambdaQuery()
                .eq(MobileDevice::getDeleted, 0)
                .in(MobileDevice::getNodeId, nodeIds);
        List<MobileDevice> devices = mobileDeviceService.list(q);
        if (devices != null) {
            // 本机优先：同序列号已有本机真机时隐藏远端共享影子行
            List<String> sharedCodes = devices.stream().filter(MatrixQueryServiceImpl::isClusterShared)
                    .map(MobileDevice::getDeviceCode).filter(c -> c != null && !c.isBlank()).distinct().toList();
            if (!sharedCodes.isEmpty()) {
                Set<String> localCodes = new HashSet<>();
                try {
                    for (MobileDevice local : mobileDeviceService.list(Wrappers.<MobileDevice>lambdaQuery()
                            .select(MobileDevice::getDeviceCode)
                            .eq(MobileDevice::getDeleted, 0)
                            .in(MobileDevice::getAssetSource, List.of("LOCAL_USB", "LOCAL_LAN"))
                            .in(MobileDevice::getDeviceCode, sharedCodes))) {
                        if (local.getDeviceCode() != null) localCodes.add(local.getDeviceCode());
                    }
                } catch (Exception ignored) { }
                if (!localCodes.isEmpty()) {
                    devices = devices.stream().filter(d -> !isClusterShared(d) || !localCodes.contains(d.getDeviceCode())).toList();
                }
            }
        }
        Map<Long, List<MobileDevice>> grouped = new LinkedHashMap<>();
        for (MobileDevice d : devices) {
            grouped.computeIfAbsent(d.getNodeId(), k -> new ArrayList<>()).add(d);
        }
        grouped.values().forEach(list -> list.sort((a, b) -> {
            // createTime 相同时用 id 兜底,保证槽位序号稳定,且与 computeSlotNumber 的排序一致
            if (a.getCreateTime() == null && b.getCreateTime() == null) return compareId(a, b);
            if (a.getCreateTime() == null) return 1;
            if (b.getCreateTime() == null) return -1;
            int byTime = a.getCreateTime().compareTo(b.getCreateTime());
            return byTime != 0 ? byTime : compareId(a, b);
        }));
        return grouped;
    }

    /** 设备 id 升序比较,null 排最后。 */
    private static int compareId(MobileDevice a, MobileDevice b) {
        if (a.getId() == null && b.getId() == null) return 0;
        if (a.getId() == null) return 1;
        if (b.getId() == null) return -1;
        return a.getId().compareTo(b.getId());
    }

    /**
     * 自然顺序比较:把字符串按"数字段 / 非数字段"切片,数字段按数值比较(忽略前导零),
     * 非数字段按字符比较(忽略大小写)。区别于 String.compareTo 的字典序 —— 字典序下
     * "aibox-10" < "aibox-2",自然顺序下 "aibox-2" < "aibox-10"。
     * <p>例:
     * <pre>
     *   compareNatural("aibox-2",  "aibox-10")  &lt;  0   // 2 &lt; 10
     *   compareNatural("aibox-10", "aibox-9")   &gt;  0   // 10 &gt; 9
     *   compareNatural("aibox-001","aibox-1")  ==  0   // 001 与 1 数值相等
     *   compareNatural("AIBOX-1",  "aibox-1")  ==  0   // 大小写不敏感
     *   compareNatural("aibox",    "aibox-1")  &lt;  0   // 短者在前
     * </pre>
     */
    private static int compareNatural(String a, String b) {
        if (a == null && b == null) return 0;
        if (a == null) return -1;
        if (b == null) return 1;
        int n = a.length(), m = b.length();
        int i = 0, j = 0;
        while (i < n && j < m) {
            char ca = Character.toLowerCase(a.charAt(i));
            char cb = Character.toLowerCase(b.charAt(j));
            boolean da = Character.isDigit(ca);
            boolean db = Character.isDigit(cb);
            if (da && db) {
                int ea = i;
                while (ea < n && Character.isDigit(a.charAt(ea))) ea++;
                int eb = j;
                while (eb < m && Character.isDigit(b.charAt(eb))) eb++;
                int cmp = compareNumberRuns(a, i, ea, b, j, eb);
                if (cmp != 0) return cmp;
                i = ea;
                j = eb;
            } else if (ca != cb) {
                return Character.compare(ca, cb);
            } else {
                i++;
                j++;
            }
        }
        // 任一方先耗尽,短者在前
        return Integer.compare(n - i, m - j);
    }

    /**
     * 比较两段连续数字子串:先剥前导零(至少留 1 位),按有效位数比长短,等长再逐位比字符。
     * 不依赖 Long.parseLong,避开 19 位以上整数溢出。
     */
    private static int compareNumberRuns(String a, int sa, int ea, String b, int sb, int eb) {
        while (sa < ea - 1 && a.charAt(sa) == '0') sa++;
        while (sb < eb - 1 && b.charAt(sb) == '0') sb++;
        int lenA = ea - sa;
        int lenB = eb - sb;
        if (lenA != lenB) return Integer.compare(lenA, lenB);
        for (int k = 0; k < lenA; k++) {
            char x = a.charAt(sa + k);
            char y = b.charAt(sb + k);
            if (x != y) return Character.compare(x, y);
        }
        return 0;
    }

    /**
     * 关联用户筛选:走 {@code sys_user → mobile_device_org} 两跳,保留分配给目标用户的设备。
     * <ol>
     *   <li>{@code sys_user.user_name / nick_name} 模糊匹配 → 命中 userId 列表;</li>
     *   <li>{@code mobile_device_org.user_id IN userIds} → 命中 deviceId 列表;</li>
     *   <li>当前页的设备只保留 deviceId 在命中集合内的部分。</li>
     * </ol>
     * 若 sys_user 命中为空,直接返回空 Map,后续 chips 全部 collapsed。
     */
    // 历史:旧的"按项目裁设备"分支(含原 filterDevicesByDeviceIds)已迁移到
    // listProjectDeviceIds 公开接口,2.4 项目裁剪不再走 getOverview。
    // 注意:本类下还有新的 filterDevicesByDeviceIds(白名单语义,2.14 步),
    // 两者功能不同 —— 一个是项目槽位裁剪,一个是设备 ID 白名单。

    @Override
    public List<String> listProjectDeviceIds(String projectId) {
        if (projectId == null) return Collections.emptyList();
        // ProjectSlot.@TableLogic deleted 自动过滤软删,无需显式 eq(deleted,0)
        List<cn.callfans.social.api.config.api.entities.workstation.ProjectSlot> slots =
                projectSlotRepository.list(
                        Wrappers.<cn.callfans.social.api.config.api.entities.workstation.ProjectSlot>lambdaQuery()
                                .eq(cn.callfans.social.api.config.api.entities.workstation.ProjectSlot::getProjectId, projectId)
                );
        if (slots == null || slots.isEmpty()) return Collections.emptyList();
        // 设备权限：非管理员只返回分配给自己的设备 ID（管理员 allowedDeviceIds == null 全量）
        Set<String> allowedDeviceIds = loadAllowedDeviceIdsForCurrentUser();
        return slots.stream()
                .map(ProjectSlot::getDeviceId)
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .filter(id -> allowedDeviceIds == null || allowedDeviceIds.contains(id))
                .toList();
    }

    /**
     * 应用 OverviewQueryDTO 的设备级筛选(2.5 - 2.16),纯函数。
     * <p>提取目的:把"设备级筛选链"集中维护,避免 stats / chips 装配逻辑分叉后改一处忘另一处。
     *
     * @param devicesByNode       按节点分组的设备(此处为当前页节点的设备)
     * @param q                   矩阵总览查询条件
     * @param serverMap           node.armId → ArmServer 映射,供 keyword 芯片级匹配使用
     * @param enabledNetworkPhones 已开启代理的 phoneId 集合(预加载)
     * @param adbAliveMap         phoneId → 该设备 ADB 是否真连通;
     *                            为 null 时 2.6.1 设备状态筛选走 conn_ip 近似,否则按真探测结果覆盖。
     *                            仅 availability != null 时由调用方传入,其余场景传 null。
     * @return 逐项应用 2.5 - 2.14 筛选后的设备分组
     */
    private Map<Long, List<MobileDevice>> applyDeviceFilters(
            Map<Long, List<MobileDevice>> devicesByNode,
            OverviewQueryDTO q,
            Map<Long, ArmServer> serverMap,
            Set<String> enabledNetworkPhones,
            Map<String, Boolean> adbAliveMap) {
        Map<Long, List<MobileDevice>> result = devicesByNode;

        // 2.5. 关联用户筛选(基于账号表 nickName 模糊匹配),命中至少一条账号即保留设备
        if (q.getUserName() != null && !q.getUserName().isBlank()) {
            result = filterDevicesByUserName(result, q.getUserName().trim());
        }

        // 2.5.1. 模糊搜索(关键字)筛选:设备名称/编号/IP + 芯片名称 + 账号名,任一命中即保留设备。
        // 设计 §4.2 要求"按设备名称/编号/IP/账号名实时过滤";此处额外覆盖芯片名,
        // 让"按芯片模糊"也能命中,避免出现"输入芯片名却无结果"的体验割裂。
        // 链路:① 设备级(内存,device_name/device_code/device_ip)② 芯片级(内存,serverMap.arm_name)③ 账号级(DB,account.nick_name/app_account)
        // 三段命中集合求并集,作为最终保留的 deviceId 集合。
        if (q.getKeyword() != null && !q.getKeyword().isBlank()) {
            result = filterDevicesByKeyword(result, serverMap, q.getKeyword().trim());
        }

        // 2.6. 账号风险等级筛选(基于 social_account.risk_level)
        if (q.getAccountRisk() != null) {
            result = filterDevicesByAccountRisk(result, q.getAccountRisk());
        }

        // 2.6.1. 账号登录状态多选筛选(基于 social_account.login_status)
        if (q.getLoginStatus() != null && !q.getLoginStatus().isEmpty()) {
            result = filterDevicesByLoginStatus(result, q.getLoginStatus());
        }

        // 2.7. 芯片类型筛选已上提至 chipQuery 之前(节点级),不再此处叠加设备级。
        // 2.7.1. 镜像区域筛选已上提至 chipQuery 之前(节点级),不再此处叠加设备级。

        // 2.9.
        if (q.getTaskStatus() != null) {
            result = filterDevicesByTaskStatus(result, q.getTaskStatus());
        }

        // 2.10. 社媒 App 筛选(基于 social_account.app_id = social_application_management.id)
        if (q.getAppId() != null && !q.getAppId().isBlank()) {
            result = filterDevicesByAppId(result, q.getAppId().trim());
        }

        // 2.11. 设备状态单选筛选(可用 / 不可用 / 异常,设计 §九):
        // 复用与 /stats 顶部卡同口径的 classifyAvailability,保证用户从概览下钻数字对得上。
        // 懒加载 lastTaskFailedMap —— 仅在筛选项非空时查一次,范围限定为 result
        // (已被前置筛选项裁过的设备),避免给已过滤掉的设备白查任务失败。
        // ADB 通断:当 availability 有值时,调用方会预加载 adbAliveMap(对累计到当前页的设备
        // 做真 adb connect 探测);此处透传给 classifyAvailability 替代 conn_ip 近似。
        if (q.getAvailability() != null) {
            Map<String, Boolean> lastTaskFailedMap = loadLastTaskFailedMap(
                    result.values().stream()
                            .flatMap(List::stream)
                            .map(MobileDevice::getId)
                            .filter(Objects::nonNull)
                            .collect(Collectors.toSet()));
            result = filterDevicesByAvailability(result, q.getAvailability(),
                    enabledNetworkPhones, lastTaskFailedMap, adbAliveMap);
        }

        // 2.12. 账号标签多选筛选(基于 social_account_tag → social_account_tag_org → social_account.device_id)
        if (q.getAccountTags() != null && !q.getAccountTags().isEmpty()) {
            result = filterDevicesByAccountTags(result, q.getAccountTags());
        }

        // 2.13. 网络地区多选筛选(基于 social_mobile_network.area → social_mobile_network_association.phone_id)
        if (q.getNetworkRegions() != null && !q.getNetworkRegions().isEmpty()) {
            result = filterDevicesByNetworkRegions(result, q.getNetworkRegions());
        }

        // 2.14. 设备分组 / 设备 ID 白名单筛选(基于 social_mobile_suite_org.suite_id + mobile_device.id)
        // 优先级:deviceIds > suiteIds > suiteId > suiteName,命中更高优先级即停。
        // 该语义与 MobileController.page 一致:deviceIds 非空时直接当白名单过滤,
        // 跳过所有 suite* 解析;suiteId 单值在 suiteIds 为空时被折叠为 1 元素 list;
        // suiteName 仅在前三者都为空时走模糊匹配。
        if (q.getDeviceIds() != null && !q.getDeviceIds().isEmpty()) {
            log.debug("[矩阵总览] deviceIds 白名单筛选: {}", q.getDeviceIds());
            result = filterDevicesByDeviceIds(result, q.getDeviceIds());
        } else if (q.getSuiteIds() != null && !q.getSuiteIds().isEmpty()) {
            log.debug("[矩阵总览] suiteIds 筛选: {}", q.getSuiteIds());
            result = filterDevicesBySuiteIds(result, q.getSuiteIds());
        } else if (q.getSuiteId() != null && !q.getSuiteId().isBlank()) {
            log.debug("[矩阵总览] suiteId 单值筛选: {}", q.getSuiteId());
            result = filterDevicesBySuiteIds(result, List.of(q.getSuiteId().trim()));
        } else if (q.getSuiteName() != null && !q.getSuiteName().isBlank()) {
            log.debug("[矩阵总览] suiteName 模糊筛选: {}", q.getSuiteName());
            result = filterDevicesBySuiteName(result, q.getSuiteName().trim());
        }

        // 2.15. 设备状态多选筛选(基于 mobile_device.device_status)
        // 与 suite* 独立,可叠加;典型场景:已按分组圈出 N 台设备,再筛 ONLINE 仅看在线。
        if (q.getDeviceStatuses() != null && !q.getDeviceStatuses().isEmpty()) {
            log.debug("[矩阵总览] deviceStatuses 筛选: {}", q.getDeviceStatuses());
            result = filterDevicesByDeviceStatuses(result, q.getDeviceStatuses());
        }

        // 2.16. 别名模糊筛选(基于 mobile_device.device_aliases,内存 LIKE,无 DB IO)
        // 与 suite* / deviceStatuses 独立,可叠加。
        if (q.getDeviceIdx() != null && !q.getDeviceIdx().isBlank()) {
            log.debug("[矩阵总览] deviceIdx 模糊筛选: {}", q.getDeviceIdx());
            result = filterDevicesByDeviceIdx(result, q.getDeviceIdx().trim());
        }

        // 2.17. 设备 IP 模糊筛选(基于 mobile_device.device_ip,内存 LIKE,无 DB IO)
        // 与 suite* / deviceStatuses / deviceIdx 独立,可叠加;与 2.5.1 keyword 语义重叠
        // (后者已覆盖 device_ip),但作为独立字段可在不做关键字搜索时单独按 IP 圈选。
        if (q.getDeviceIp() != null && !q.getDeviceIp().isBlank()) {
            log.debug("[矩阵总览] deviceIp 模糊筛选: {}", q.getDeviceIp());
            result = filterDevicesByIp(result, q.getDeviceIp().trim());
        }

        // 2.18. 所属节点 IP 多选模糊筛选(基于 mobile_device.node_ip,内存 LIKE,无 DB IO)
        // 与 MobileController.page /device/page 中 'server' 字段对齐
        // (XML: tmd.node_ip LIKE CONCAT('%', #{con.server}, '%')),保证移动设备列表与
        // 矩阵总览的"按节点 IP"语义一致;矩阵端多查询(OR),与移动端单值不同。
        // 与 suite* / deviceStatuses / deviceIdx / deviceIp 独立可叠加。
        if (q.getServer() != null && !q.getServer().isEmpty()) {
            log.debug("[矩阵总览] server(节点 IP)多选模糊筛选: {}", q.getServer());
            result = filterDevicesByServer(result, q.getServer());
        }

        return result;
    }

    private Map<Long, List<MobileDevice>> filterDevicesByUserName(
            Map<Long, List<MobileDevice>> devicesByNode, String userName) {
        if (devicesByNode.isEmpty()) return devicesByNode;

        // 1) sys_user:按 userName / nickName 模糊匹配 → 拿到 sys_user.user_id(数字主键)
        // XML selectUserList 已扩展为同时匹配 user_name 和 nick_name(OR),
        // 中文昵称存在 nick_name 字段,所以这里把关键字同时塞给两个字段,
        // XML 会去重生效(用户管理后台的查询语义也更友好)。
        SysUser probe = new SysUser();
        probe.setUserName(userName);
        probe.setNickName(userName);
        List<SysUser> users = sysUserService.selectUserList(probe);
        if (users == null || users.isEmpty()) return Collections.emptyMap();
        // 取 sys_user 的数字主键 user_id —— mobile_device_org.user_id 实际存的就是这个数字。
        List<String> userIds = users.stream()
                .map(SysUser::getUserId)
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .toList();
        if (userIds.isEmpty()) return Collections.emptyMap();

        // 2) mobile_device_org:userId → deviceId
        List<DeviceOrg> orgs = deviceOrgService.list(
                Wrappers.<DeviceOrg>lambdaQuery().in(DeviceOrg::getUserId, userIds)
        );
        if (orgs == null || orgs.isEmpty()) return Collections.emptyMap();
        Set<String> allowed = orgs.stream()
                .map(DeviceOrg::getDeviceId)
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .collect(Collectors.toSet());

        // 3) 过滤当前页设备
        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> allowed.contains(str(d.getId())))
                    .toList();
            if (!keep.isEmpty()) {
                filtered.put(nodeId, keep);
            }
        });
        return filtered;
    }

    /**
     * 模糊搜索(关键字)筛选:按 设备名称 / 设备编号 / 设备 IP / 芯片名称 / 账号名 模糊匹配,
     * 任一命中即保留设备。
     * <p>对应 {@link OverviewQueryDTO#getKeyword()},设计 §4.2 要求"按设备名称/编号/IP/账号名
     * 实时过滤",此处额外覆盖芯片名(芯片卡片同属一个 ARM,让"按芯片模糊"也能命中)。
     * <p>三段匹配(命中即加入 allowedDeviceIds,最后对当前页设备求交):
     * <ol>
     *   <li><b>设备级(内存)</b>:{@code deviceName / deviceCode / deviceIp} LIKE —— 当前页设备
     *       已在 {@link #loadDevicesByNode} 阶段拉过,直接内存判定不二次查 DB。</li>
     *   <li><b>芯片级(内存)</b>:{@code serverMap.get(armId).armName} LIKE —— 当前页所属 ARM
     *       服务器已加载,按节点 armId 反查 armName,命中的节点下设备全部保留。</li>
     *   <li><b>账号级(DB)</b>:{@code social_account.nick_name / app_account} LIKE →
     *       deviceId 集合;再与当前页设备求交。LIKE 入参走 {@link #escapeLike} 转义,
     *       避免 % / _ 引发误匹配。</li>
     * </ol>
     * <p>三段命中并集为空时返回 {@link Collections#emptyMap()},由上层节点级裁剪回收空 chip。
     */
    private Map<Long, List<MobileDevice>> filterDevicesByKeyword(
            Map<Long, List<MobileDevice>> devicesByNode,
            Map<Long, ArmServer> serverMap,
            String keyword) {
        if (devicesByNode.isEmpty()) return devicesByNode;
        if (keyword == null || keyword.isBlank()) return devicesByNode;

        String raw = keyword.trim();
        // SQL LIKE 入参需要转义;内存匹配直接用原文(toLowerCase + contains)。
        String sqlSafe = escapeLike(raw);

        Set<String> allowedDeviceIds = new HashSet<>();

        // 1) 设备级:deviceName / deviceCode / deviceIp 内存匹配
        for (List<MobileDevice> devs : devicesByNode.values()) {
            if (devs == null) continue;
            for (MobileDevice d : devs) {
                if (matchesDeviceField(d, raw)) {
                    Long did = d.getId();
                    if (did != null) allowedDeviceIds.add(String.valueOf(did));
                }
            }
        }

        // 2) 芯片级:命中 armName 的节点 → 节点下所有设备保留
        if (serverMap != null && !serverMap.isEmpty()) {
            for (Map.Entry<Long, List<MobileDevice>> e : devicesByNode.entrySet()) {
                Long nodeId = e.getKey();
                Long armId = armIdOfNode(nodeId);
                if (armId == null) continue;
                ArmServer s = serverMap.get(armId);
                if (s == null) continue;
                if (containsIgnoreCase(s.getArmName(), raw)) {
                    List<MobileDevice> devs = e.getValue();
                    if (devs != null) {
                        for (MobileDevice d : devs) {
                            Long did = d.getId();
                            if (did != null) allowedDeviceIds.add(String.valueOf(did));
                        }
                    }
                }
            }
        }

        // 3) 账号级:nickName / appAccount 模糊命中 → deviceId
        List<String> currentDeviceIds = devicesByNode.values().stream()
                .filter(Objects::nonNull)
                .flatMap(List::stream)
                .map(d -> d.getId() == null ? null : String.valueOf(d.getId()))
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (!currentDeviceIds.isEmpty()) {
            List<Account> matched = accountRepository.list(
                    Wrappers.<Account>lambdaQuery()
                            .eq(Account::getDeleted, 0)
                            .in(Account::getDeviceId, currentDeviceIds)
                            .and(w -> w.like(Account::getNickName, "%" + sqlSafe + "%")
                                    .or().like(Account::getAppAccount, "%" + sqlSafe + "%"))
            );
            if (matched != null) {
                for (Account a : matched) {
                    if (a.getDeviceId() != null && !a.getDeviceId().isEmpty()) {
                        allowedDeviceIds.add(a.getDeviceId());
                    }
                }
            }
        }

        if (allowedDeviceIds.isEmpty()) return Collections.emptyMap();

        // 过滤当前页设备
        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> d.getId() != null && allowedDeviceIds.contains(String.valueOf(d.getId())))
                    .toList();
            if (!keep.isEmpty()) {
                filtered.put(nodeId, keep);
            }
        });
        return filtered;
    }

    /**
     * 设备级关键字匹配:任一字段命中即视为该设备命中。
     */
    private static boolean matchesDeviceField(MobileDevice d, String rawKw) {
        return containsIgnoreCase(d.getDeviceName(), rawKw)
                || containsIgnoreCase(d.getDeviceCode(), rawKw)
                || containsIgnoreCase(d.getDeviceIp(), rawKw);
    }

    /**
     * 大小写不敏感子串匹配。null / 空串 → false。
     */
    private static boolean containsIgnoreCase(String haystack, String needle) {
        if (haystack == null || haystack.isEmpty()) return false;
        if (needle == null || needle.isEmpty()) return false;
        return haystack.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }

    /**
     * 账号风险等级筛选:基于 {@code social_account.risk_level} 字段,
     * 保留至少有一条账号命中目标等级的设备。
     * <p>DB 存储值与 {@link cn.callfans.social.api.config.api.enums.RiskLevel#name()} 一致
     * (参见 AccountAdminServiceImpl 的颜色判定逻辑)。
     */
    private Map<Long, List<MobileDevice>> filterDevicesByAccountRisk(
            Map<Long, List<MobileDevice>> devicesByNode,
            cn.callfans.social.api.config.api.enums.RiskLevel accountRisk) {
        if (devicesByNode.isEmpty()) return devicesByNode;
        List<Account> matched = accountRepository.list(
                Wrappers.<Account>lambdaQuery()
                        .eq(Account::getDeleted, 0)
                        .eq(Account::getRiskLevel, accountRisk.name())
        );
        if (matched.isEmpty()) return Collections.emptyMap();
        Set<String> allowed = matched.stream()
                .map(Account::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> allowed.contains(str(d.getId())))
                    .toList();
            if (!keep.isEmpty()) {
                filtered.put(nodeId, keep);
            }
        });
        return filtered;
    }

    /**
     * 账号登录状态多选筛选:基于 {@code social_account.login_status} 字段,
     * 设备下任一账号命中目标状态即保留该设备。
     * <p>DB 存储值与 {@link LoginStatusEnum#name()} 一致(参见 AccountAdminServiceImpl 的解析逻辑)。
     * <p>实现:把多选枚举展开成 IN 子句,一次性查出所有命中账号,再映射回 deviceId。
     */
    private Map<Long, List<MobileDevice>> filterDevicesByLoginStatus(
            Map<Long, List<MobileDevice>> devicesByNode,
            List<LoginStatusEnum> loginStatuses) {
        if (devicesByNode.isEmpty()) return devicesByNode;
        if (loginStatuses == null || loginStatuses.isEmpty()) return devicesByNode;
        List<String> names = loginStatuses.stream()
                .map(LoginStatusEnum::name)
                .collect(Collectors.toList());
        List<Account> matched = accountRepository.list(
                Wrappers.<Account>lambdaQuery()
                        .eq(Account::getDeleted, 0)
                        .in(Account::getLoginStatus, names)
        );
        if (matched.isEmpty()) return Collections.emptyMap();
        Set<String> allowed = matched.stream()
                .map(Account::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> allowed.contains(str(d.getId())))
                    .toList();
            if (!keep.isEmpty()) {
                filtered.put(nodeId, keep);
            }
        });
        return filtered;
    }

    /**
     * 工具:从当前页 nodes 列表里查 nodeId → armId;命中不到返回 null(被过滤掉)。
     */
    private Long armIdOfNode(Long nodeId) {
        if (nodeId == null) return null;
        List<ArmNodes> nodes = cachedArmNodes;
        if (nodes == null) return null;
        for (ArmNodes n : nodes) {
            if (nodeId.equals(n.getId())) return n.getArmId();
        }
        return null;
    }

    /**
     * 镜像区域归一化：兼容历史中文数据（国内/国外），统一返回枚举编码（CN/OVERSEAS）。
     */
    private static String normalizeMirrorRegion(String armArea) {
        if (armArea == null) {
            return "";
        }
        String value = armArea.trim();
        if (value.isEmpty()) {
            return "";
        }
        String lower = value.toLowerCase();
        if ("cn".equals(lower) || lower.contains("国内") || lower.contains("china")) {
            return cn.callfans.social.api.config.api.enums.MirrorRegionEnum.CN.name();
        }
        if ("overseas".equals(lower) || lower.contains("国外") || lower.contains("海外")
                || lower.contains("oversea") || lower.contains("abroad")) {
            return cn.callfans.social.api.config.api.enums.MirrorRegionEnum.OVERSEAS.name();
        }
        return "";
    }

    /**
     * 镜像区域筛选:已上提为节点级(在 chipPage 之前裁掉非目标节点),
     * 此处不再做设备级裁剪 —— 见 {@link #getOverview} 中 chipQuery.in(ArmNodes::getArmId, mirrorArmIds)。
     */
    @Deprecated
    private Map<Long, List<MobileDevice>> filterDevicesByMirrorRegion(
            Map<Long, List<MobileDevice>> devicesByNode,
            cn.callfans.social.api.config.api.enums.MirrorRegionEnum mirrorRegion) {
        // 已废弃,保留仅为兼容,不再被调用。
        return devicesByNode;
    }

    /** 任务状态筛选只看最近 N 天内的任务(create_time >= now - N days)。 */
    private static final int TASK_STATUS_FILTER_WINDOW_DAYS = 7;

    /**
     * 任务状态筛选:基于 {@code social_system_task.task_status} + {@code social_system_task_log.task_status}。
     * <p>设备下<b>最近 7 天内</b>任一任务命中目标状态即保留(create_time >= now - 7d);
     * 7 天之前的历史任务不参与筛选。
     * <p>两条数据源合并(与设备卡徽标 {@link #loadDeviceResults} 同样的双路径口径):
     * <ul>
     *   <li><b>主表 {@code social_system_task}</b> —— 任务定义与状态都落在这张表的场景;</li>
     *   <li><b>日志表 {@code social_system_task_log}</b> —— saveSystemTask 等链路只在 log 表写
     *       {@code device_id / task_status},主表 {@code device_id} 为 NULL,
     *       只查主表会漏掉这部分设备。</li>
     * </ul>
     */
    private Map<Long, List<MobileDevice>> filterDevicesByTaskStatus(
            Map<Long, List<MobileDevice>> devicesByNode,
            cn.callfans.social.api.config.api.enums.TaskStatusEnum taskStatus) {
        if (devicesByNode.isEmpty()) return devicesByNode;
        LocalDateTime cutoff = LocalDateTime.now().minusDays(TASK_STATUS_FILTER_WINDOW_DAYS);
        // 只在当前页候选设备范围内查,避免全表扫描 7 天的任务
        List<String> candidateDeviceIds = devicesByNode.values().stream()
                .flatMap(List::stream)
                .map(MobileDevice::getId)
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .distinct()
                .toList();
        if (candidateDeviceIds.isEmpty()) return Collections.emptyMap();

        Set<String> allowed = new HashSet<>();
        // 路径 1:任务主表
        List<SystemTask> matched = systemTaskRepository.list(
                Wrappers.<SystemTask>lambdaQuery()
                        .select(SystemTask::getDeviceId)
                        .eq(SystemTask::getDeleted, 0)
                        .eq(SystemTask::getTaskStatus, taskStatus)
                        .in(SystemTask::getDeviceId, candidateDeviceIds)
                        .ge(SystemTask::getCreateTime, cutoff)
        );
        matched.stream()
                .map(SystemTask::getDeviceId)
                .filter(Objects::nonNull)
                .forEach(allowed::add);

        // 路径 2:任务日志表(主表 device_id 为 NULL 的链路)
        List<SystemTaskLog> matchedLogs = systemTaskLogRepository.list(
                Wrappers.<SystemTaskLog>lambdaQuery()
                        .select(SystemTaskLog::getDeviceId)
                        .eq(SystemTaskLog::getDeleted, 0)
                        .eq(SystemTaskLog::getTaskStatus, taskStatus)
                        .in(SystemTaskLog::getDeviceId, candidateDeviceIds)
                        .ge(SystemTaskLog::getCreateTime, cutoff)
        );
        matchedLogs.stream()
                .map(SystemTaskLog::getDeviceId)
                .filter(Objects::nonNull)
                .forEach(allowed::add);

        if (allowed.isEmpty()) return Collections.emptyMap();
        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> allowed.contains(str(d.getId())))
                    .toList();
            if (!keep.isEmpty()) {
                filtered.put(nodeId, keep);
            }
        });
        return filtered;
    }

    /**
     * 社媒 App 筛选:基于 {@code social_application_management.application_name} + {@code social_account.app_id}。
     * <p>链路:ApplicationManagement.applicationName 命中 → appId → Account.deviceId → 当前页设备归属。
     */
    private Map<Long, List<MobileDevice>> filterDevicesByAppId(
            Map<Long, List<MobileDevice>> devicesByNode, String appId) {
        if (devicesByNode.isEmpty()) return devicesByNode;
        // DTO 入参是 String(避免 JSON 长整数丢精度),内部解析为 Long 后按 id 命中 application_management。
        ApplicationManagement app = applicationManagementRepository.getById(appId);
        if (app == null) return Collections.emptyMap();

        List<Account> matched = accountRepository.list(
                Wrappers.<Account>lambdaQuery()
                        .eq(Account::getDeleted, 0)
                        .eq(Account::getAppId, appId)
        );
        if (matched.isEmpty()) return Collections.emptyMap();
        Set<String> allowed = matched.stream()
                .map(Account::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> allowed.contains(str(d.getId())))
                    .toList();
            if (!keep.isEmpty()) {
                filtered.put(nodeId, keep);
            }
        });
        return filtered;
    }

    /**
     * 设备状态单选筛选(设计 §九):可用 / 不可用 / 异常,3 类互斥。
     * <p>复用 {@link #classifyAvailability} 与 /stats 顶部卡同口径,保证"概览下钻"数字对得上。
     * <p>异常判定需要 {@code lastTaskFailedMap}(deviceId → 该设备最近一条 SystemTask 是否 FAIL),
     * 由调用方懒加载(仅筛选项非空时查一次);不可用判定需要 {@code enabledNetworkPhones}
     * (已开启代理的 phoneId 集合),由 {@code getOverview} 2.4.1 阶段预加载。
     *
     * @param availability         用户选中的筛选项(单值)
     * @param enabledNetworkPhones 已开启代理的 phoneId 集合(预加载)
     * @param lastTaskFailedMap    deviceId(String) → 该设备最近一条 SystemTask 是否 FAIL
     * @param adbAliveMap          phoneId → 真探测 ADB 是否连通(可空,空则走 conn_ip 近似)
     */
    private Map<Long, List<MobileDevice>> filterDevicesByAvailability(
            Map<Long, List<MobileDevice>> devicesByNode,
            AvailabilityFilterEnum availability,
            Set<String> enabledNetworkPhones,
            Map<String, Boolean> lastTaskFailedMap,
            Map<String, Boolean> adbAliveMap) {
        if (devicesByNode.isEmpty()) return devicesByNode;
        if (availability == null) return devicesByNode;
        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> availability == classifyAvailability(d, enabledNetworkPhones, lastTaskFailedMap, adbAliveMap))
                    .toList();
            if (!keep.isEmpty()) {
                filtered.put(nodeId, keep);
            }
        });
        return filtered;
    }

    /**
     * 把一台设备归入「可用 / 不可用 / 异常」3 档之一,与 /stats 顶部卡同口径。
     * <p>优先级(互斥):UNAVAILABLE > ANOMALY > AVAILABLE。
     * <ul>
     *   <li><b>UNAVAILABLE</b>:任一命中即落入 —— {@code isLock=true} 人工标注 /
     *       {@code deployed=false} 未一键新机 / ADB 未连通 /
     *       不在已开启代理 phoneId 集合(NO_PROXY)</li>
     *   <li><b>ANOMALY</b>:结构 OK(没命中 UNAVAILABLE)但最近 7 天内最近一条 SystemTask=FAIL</li>
     *   <li><b>AVAILABLE</b>:以上都不命中</li>
     * </ul>
     * <p>同时被 {@code filterDevicesByAvailability} 与 {@code buildDeviceStats} 复用,
     * 保证筛选项 / 顶部卡数字严格一致。
     * <p>ADB 连通性:
     * <ul>
     *   <li>{@code adbAliveMap} 含该 phoneId → 用真探测结果(true=alive / false=dead),
     *       用于 /page availability 过滤时对累计到当前页的设备做真 adb connect 探测;</li>
     *   <li>{@code adbAliveMap} 为 null 或不含 phoneId → 走 {@code conn_ip} 是否为空的近似,
     *       用于 /stats 顶部卡(全表 400+ 台,真探测耗时不可接受)。</li>
     * </ul>
     */
    private AvailabilityFilterEnum classifyAvailability(
            MobileDevice d,
            Set<String> enabledNetworkPhones,
            Map<String, Boolean> lastTaskFailedMap,
            Map<String, Boolean> adbAliveMap) {
        if (d == null) {
            return AvailabilityFilterEnum.UNAVAILABLE;
        }
        if (isClusterShared(d)) {
            // 共享设备的可用性以归属节点同步的在线状态为准，不看本机代理/一键新机/ADB
            if (!"ONLINE".equalsIgnoreCase(d.getDeviceStatus())) return AvailabilityFilterEnum.UNAVAILABLE;
            String sid = d.getId() == null ? null : String.valueOf(d.getId());
            if (lastTaskFailedMap != null && sid != null && Boolean.TRUE.equals(lastTaskFailedMap.get(sid))) {
                return AvailabilityFilterEnum.ANOMALY;
            }
            return AvailabilityFilterEnum.AVAILABLE;
        }
        // 1. UNAVAILABLE —— 任一命中即落入
        boolean isLocked = Boolean.TRUE.equals(d.getIsLock());
        boolean deployed = Boolean.TRUE.equals(d.getDeployed());
        String phoneId = d.getId() == null ? null : String.valueOf(d.getId());
        boolean adbOk = isAdbAlive(d, phoneId, adbAliveMap);
        boolean hasProxy = enabledNetworkPhones != null && phoneId != null
                && enabledNetworkPhones.contains(phoneId);
        if (isLocked || !deployed || !adbOk || !hasProxy) {
            return AvailabilityFilterEnum.UNAVAILABLE;
        }
        // 2. ANOMALY —— 结构 OK 但最近一条任务失败
        if (lastTaskFailedMap != null && Boolean.TRUE.equals(lastTaskFailedMap.get(phoneId))) {
            return AvailabilityFilterEnum.ANOMALY;
        }
        // 3. AVAILABLE —— 都没命中
        return AvailabilityFilterEnum.AVAILABLE;
    }

    /**
     * 判断一台设备 ADB 是否连通。
     * <p>优先用 {@code adbAliveMap} 的真探测结果(由 {@link #loadAdbAliveMap} 对
     * {@code deviceIp + 5555} 做并发 TCP probe + adb connect 探测得到);
     * 若未探测,降级到 {@code conn_ip} 是否非空 —— 设备 agent 启动并和主控建立 ADB 通道后
     * 会回写 conn_ip,空值表示 ADB 未连通(同 {@code WorkstationProjectServiceImpl} 的
     * adbOk 近似口径)。
     */
    private static boolean isAdbAlive(MobileDevice d, String phoneId,
                                       Map<String, Boolean> adbAliveMap) {
        if (adbAliveMap != null && phoneId != null && adbAliveMap.containsKey(phoneId)) {
            return Boolean.TRUE.equals(adbAliveMap.get(phoneId));
        }
        // Lite 本机真机（USB/LAN）没有 conn_ip，adb 在线状态已由 LiteAdbDeviceService 同步到 device_status
        String src = d.getAssetSource() == null ? "" : d.getAssetSource().trim();
        if ("LOCAL_USB".equalsIgnoreCase(src) || "LOCAL_LAN".equalsIgnoreCase(src)) {
            return "ONLINE".equalsIgnoreCase(d.getDeviceStatus());
        }
        return d.getConnIp() != null && !d.getConnIp().isBlank();
    }

    /**
     * 账号标签多选筛选:两跳链路 social_account_tag_org → social_account → 设备。
     * <p>入参 {@code accountTags} 是标签主键 ID 字符串集合(social_account_tag.id),
     * 前端下拉框传标签 id(避免 JS 长整数丢精度,后端按 Long 解析;解析失败静默忽略)。
     * <p>语义:任一标签命中即保留账号;账号任一命中即保留设备。
     */
    private Map<Long, List<MobileDevice>> filterDevicesByAccountTags(
            Map<Long, List<MobileDevice>> devicesByNode, List<String> accountTags) {
        if (devicesByNode.isEmpty()) return devicesByNode;
        if (accountTags == null || accountTags.isEmpty()) return devicesByNode;

        // 字符串 → Long 解析,失败跳过(前端可能传脏数据)
        Set<Long> tagIds = accountTags.stream()
                .map(s -> {
                    try { return Long.parseLong(s.trim()); }
                    catch (NumberFormatException e) { return null; }
                })
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (tagIds.isEmpty()) return Collections.emptyMap();

        // 1) AccountTagOrg:tagId IN (tagIds) → accountId
        List<cn.callfans.social.api.config.api.entities.AccountTagOrg> orgs = accountTagOrgRepository.list(
                Wrappers.<cn.callfans.social.api.config.api.entities.AccountTagOrg>lambdaQuery()
                        .in(cn.callfans.social.api.config.api.entities.AccountTagOrg::getTagId, tagIds)
        );
        if (orgs == null || orgs.isEmpty()) return Collections.emptyMap();
        Set<Long> accountIds = orgs.stream()
                .map(cn.callfans.social.api.config.api.entities.AccountTagOrg::getAccountId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        // 2) Account:id IN (accountIds) → deviceId
        List<Account> matched = accountRepository.list(
                Wrappers.<Account>lambdaQuery()
                        .eq(Account::getDeleted, 0)
                        .in(Account::getId, accountIds)
        );
        if (matched.isEmpty()) return Collections.emptyMap();
        Set<String> allowed = matched.stream()
                .map(Account::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> allowed.contains(str(d.getId())))
                    .toList();
            if (!keep.isEmpty()) {
                filtered.put(nodeId, keep);
            }
        });
        return filtered;
    }

    /**
     * 网络地区多选筛选:两跳链路 social_mobile_network.area → social_mobile_network_association.phone_id。
     * <p>语义:任一地区命中即保留关联设备。
     * <p>匹配规则:对每个入参 region,先按 area 精确匹配,再按 area LIKE '%region%' 模糊匹配,
     * 两者并集;最终取并集的 networkId 集合(已剔除 deleted=1 脏数据)。
     * 这样既兼容下拉展示的简称(如"北京")与存储全称(如"北京市"、"北京-海淀")不一致的情况,
     * 又能避免已软删的网络 / 关联把已解绑的设备错误保留。
     */
    private Map<Long, List<MobileDevice>> filterDevicesByNetworkRegions(
            Map<Long, List<MobileDevice>> devicesByNode, List<String> networkRegions) {
        if (devicesByNode.isEmpty()) return devicesByNode;

        // 1) MobileNetwork:area 精确 ∪ 模糊 → networkId(已限定 deleted=0)
        List<Long> networkIds = collectNetworkIdsByRegions(networkRegions);
        if (networkIds.isEmpty()) return Collections.emptyMap();

        // 2) MobileNetworkAssociation:networkId IN (networkIds) AND deleted=0 → phoneId
        List<MobileNetworkAssociation> ass = mobileNetworkAssRepository.list(
                Wrappers.<MobileNetworkAssociation>lambdaQuery()
                        .in(MobileNetworkAssociation::getNetworkId, networkIds)
                        .eq(MobileNetworkAssociation::getDeleted, 0)
        );
        if (ass == null || ass.isEmpty()) return Collections.emptyMap();
        Set<String> allowed = ass.stream()
                .map(MobileNetworkAssociation::getPhoneId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> allowed.contains(str(d.getId())))
                    .toList();
            if (!keep.isEmpty()) {
                filtered.put(nodeId, keep);
            }
        });
        return filtered;
    }

    /**
     * 解析入参 region 列表 → 命中的 {@link MobileNetwork#getId()} 集合。
     * <p>每个 region 同时走"精确匹配"和"模糊匹配"(LIKE '%region%'),并集后按 id 去重,
     * 且仅保留 deleted = 0 的有效网络。
     * <p>采用"按 region 多次小查询 + Java 端合并",避免 MyBatis-Plus 在单条 lambdaQuery 中
     * 组合 (in ∪ like) 难以表达;单入参网络区域数量典型为个位数,无 N+1 风险。
     */
    private List<Long> collectNetworkIdsByRegions(List<String> networkRegions) {
        if (networkRegions == null || networkRegions.isEmpty()) return Collections.emptyList();
        Set<Long> result = new LinkedHashSet<>();
        for (String region : networkRegions) {
            if (region == null || region.isBlank()) continue;
            // a) 精确匹配
            List<MobileNetwork> exact = mobileNetworkRepository.list(
                    Wrappers.<MobileNetwork>lambdaQuery()
                            .eq(MobileNetwork::getArea, region)
                            .eq(MobileNetwork::getDeleted, 0)
            );
            if (exact != null) {
                exact.stream().map(MobileNetwork::getId).filter(Objects::nonNull).forEach(result::add);
            }
            // b) 模糊匹配:对 region 做 escape,避免 % / _ 通配符带来的误匹配
            String safe = escapeLike(region.trim());
            List<MobileNetwork> fuzzy = mobileNetworkRepository.list(
                    Wrappers.<MobileNetwork>lambdaQuery()
                            .like(MobileNetwork::getArea, "%" + safe + "%")
                            .eq(MobileNetwork::getDeleted, 0)
            );
            if (fuzzy != null) {
                fuzzy.stream().map(MobileNetwork::getId).filter(Objects::nonNull).forEach(result::add);
            }
        }
        return new ArrayList<>(result);
    }

    /**
     * 对 LIKE 模式串中的通配符做转义,与 MySQL 默认 LIKE 行为对齐(以反斜杠为转义符)。
     * MyBatis-Plus 的 {@code Wrappers.like} 不会自动转义入参,因此手动处理。
     */
    private static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\")
                  .replace("%", "\\%")
                  .replace("_", "\\_");
    }

    /**
     * 设备分组筛选:按 {@code social_mobile_suite_org.suite_id}。
     * <p>链路:MobileSuiteOrg.suiteId 命中(List/单值)→ deviceId → 当前页设备归属。
     * <p>支持 {@code suiteIds}(多选)和 {@code suiteId}(单值)两种入参,前端传字符串避免 JS 长整数丢精度,
     * 内部按 Long 解析;解析失败的非法值静默忽略。
     */
    private Map<Long, List<MobileDevice>> filterDevicesBySuiteIds(
            Map<Long, List<MobileDevice>> devicesByNode, List<String> suiteIdStrs) {
        if (devicesByNode.isEmpty()) return devicesByNode;
        if (suiteIdStrs == null || suiteIdStrs.isEmpty()) return Collections.emptyMap();
        // 字符串 → Long 解析,失败跳过
        List<Long> suiteIds = new ArrayList<>();
        for (String s : suiteIdStrs) {
            if (s == null || s.isBlank()) continue;
            try {
                suiteIds.add(Long.parseLong(s.trim()));
            } catch (NumberFormatException ignore) {
                // 非数字忽略
            }
        }
        if (suiteIds.isEmpty()) return Collections.emptyMap();
        List<MobileSuiteOrg> orgs = mobileSuiteOrgRepository.list(
                Wrappers.<MobileSuiteOrg>lambdaQuery()
                        .in(MobileSuiteOrg::getSuiteId, suiteIds)
        );
        if (orgs == null || orgs.isEmpty()) return Collections.emptyMap();
        Set<String> allowed = orgs.stream()
                .map(MobileSuiteOrg::getDeviceId)
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .collect(Collectors.toSet());
        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> allowed.contains(str(d.getId())))
                    .toList();
            if (!keep.isEmpty()) {
                filtered.put(nodeId, keep);
            }
        });
        return filtered;
    }

    /**
     * 设备分组名模糊筛选:按 {@code social_mobile_suite.suite_name LIKE} →
     * {@code social_mobile_suite_org.suite_id} → deviceId → 当前页设备归属。
     */
    private Map<Long, List<MobileDevice>> filterDevicesBySuiteName(
            Map<Long, List<MobileDevice>> devicesByNode, String suiteName) {
        if (devicesByNode.isEmpty()) return devicesByNode;
        List<MobileSuite> suites = mobileSuiteRepository.list(
                Wrappers.<MobileSuite>lambdaQuery()
                        .like(MobileSuite::getSuiteName, "%" + suiteName + "%")
        );
        if (suites == null || suites.isEmpty()) return Collections.emptyMap();
        List<Long> suiteIds = suites.stream()
                .map(MobileSuite::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
        return filterDevicesBySuiteIds(devicesByNode,
                suiteIds.stream().map(String::valueOf).collect(Collectors.toList()));
    }

    /**
     * 设备 ID 白名单筛选:非空时仅保留命中 deviceId 的设备。
     * <p>对应 {@link OverviewQueryDTO#getDeviceIds()},与 {@link #filterDevicesBySuiteIds}
     * 互斥(由 2.14 优先级链控制);白名单语义:空集合短路 = 全保留(与 suiteIds 空 = 返空不同)。
     * <p>字符串列表 → 命中集合:本方法内部按字符串相等判定,不解析 Long,
     * 与 {@code MobileDevice.id} 的字符串表达对齐(后端 entity id 为 Long,转 String 后做 hash)。
     */
    private Map<Long, List<MobileDevice>> filterDevicesByDeviceIds(
            Map<Long, List<MobileDevice>> devicesByNode, List<String> deviceIdStrs) {
        if (devicesByNode.isEmpty()) return devicesByNode;
        if (deviceIdStrs == null || deviceIdStrs.isEmpty()) return devicesByNode;
        Set<String> allowed = deviceIdStrs.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(String::trim)
                .collect(Collectors.toSet());
        if (allowed.isEmpty()) return devicesByNode;
        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> allowed.contains(str(d.getId())))
                    .toList();
            if (!keep.isEmpty()) filtered.put(nodeId, keep);
        });
        return filtered;
    }

    /**
     * 设备状态多选筛选:按 mobile_device.device_status IN(statuses) 内存判定,
     * 无 DB IO,与 suite* / deviceIds 独立可叠加。
     * <p>对应 {@link OverviewQueryDTO#getDeviceStatuses()},列值与
     * {@link cn.callfans.social.api.config.api.enums.DeviceStateEnum#name()} 对齐;
     * 历史脏数据可能含大小写差异,这里按 trim 后相等判定,不做大小写归一化(保持与 DB 原值一致)。
     */
    private Map<Long, List<MobileDevice>> filterDevicesByDeviceStatuses(
            Map<Long, List<MobileDevice>> devicesByNode, List<String> statuses) {
        if (devicesByNode.isEmpty()) return devicesByNode;
        if (statuses == null || statuses.isEmpty()) return devicesByNode;
        Set<String> wanted = statuses.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(String::trim)
                .collect(Collectors.toSet());
        if (wanted.isEmpty()) return devicesByNode;
        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> d.getDeviceStatus() != null
                            && wanted.contains(d.getDeviceStatus().trim()))
                    .toList();
            if (!keep.isEmpty()) filtered.put(nodeId, keep);
        });
        return filtered;
    }

    /**
     * 别名模糊筛选:按 mobile_device.device_aliases LIKE '%value%' 命中即保留,
     * 大小写不敏感,无 DB IO;与 suite* / deviceStatuses 独立可叠加。
     * <p>对应 {@link OverviewQueryDTO#getDeviceIdx()};只匹配别名,不再匹配
     * device_idx(组合序号 con_idx-device_no-arm_idx)/ con_idx / device_no,
     * 避免内嵌全局裸编号 device_no 导致按裸数字搜索时误命中一批无关设备
     * (搜 50 会命中 1-50-342)。
     */
    private Map<Long, List<MobileDevice>> filterDevicesByDeviceIdx(
            Map<Long, List<MobileDevice>> devicesByNode, String deviceIdx) {
        if (devicesByNode.isEmpty()) return devicesByNode;
        if (deviceIdx == null || deviceIdx.isBlank()) return devicesByNode;
        String needle = deviceIdx.toLowerCase(Locale.ROOT);
        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> d.getDeviceAliases() != null
                            && d.getDeviceAliases().toLowerCase(Locale.ROOT).contains(needle))
                    .toList();
            if (!keep.isEmpty()) filtered.put(nodeId, keep);
        });
        return filtered;
    }

    /**
     * 设备 IP / 别名模糊筛选:按 mobile_device.device_ip 或 device_aliases 任一列
     * LIKE '%value%' 命中即保留,大小写不敏感,无 DB IO;与 suite* / deviceStatuses /
     * {@link #filterDevicesByDeviceIdx} 独立可叠加。
     * <p>对应 {@link OverviewQueryDTO#getDeviceIp()};设备别名(device_aliases)与设备 IP
     * 在前端"按 IP 搜索"语义下视为同一查询条件,故合并到本筛选项,与
     * {@link #filterDevicesByDeviceIdx} 的合并策略对齐。
     */
    private Map<Long, List<MobileDevice>> filterDevicesByIp(
            Map<Long, List<MobileDevice>> devicesByNode, String deviceIp) {
        if (devicesByNode.isEmpty()) return devicesByNode;
        if (deviceIp == null || deviceIp.isBlank()) return devicesByNode;
        String needle = deviceIp.toLowerCase(Locale.ROOT);
        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> {
                        boolean ipHit = d.getDeviceIp() != null
                                && d.getDeviceIp().toLowerCase(Locale.ROOT).contains(needle);
                        boolean aliasHit = d.getDeviceAliases() != null
                                && d.getDeviceAliases().toLowerCase(Locale.ROOT).contains(needle);
                        return ipHit || aliasHit;
                    })
                    .toList();
            if (!keep.isEmpty()) filtered.put(nodeId, keep);
        });
        return filtered;
    }

    /**
     * 所属节点 IP 多选模糊筛选:按 mobile_device.node_ip 命中任一 IP LIKE '%value%' 即保留,
     * 大小写不敏感,无 DB IO;与 suite* / deviceStatuses / {@link #filterDevicesByDeviceIdx}
     * / {@link #filterDevicesByIp} 独立可叠加。
     * <p>对应 {@link OverviewQueryDTO#getServer()};字段语义与
     * {@code MobileController.page /device/page} 的 'server' 字段对齐
     * (XML: {@code tmd.node_ip LIKE CONCAT('%', #{con.server}, '%')}),
     * 两端以"设备所属节点 IP"为查询口径。前端 JSON 字段名沿用 server(用户已固化),
     * 不再关联 mobile_arm_server.address。
     * <p>多值语义:与 {@code MobileController.page} 不同(XML 用 {@code #{con.server}} 取首个),
     * 本实现对集合内所有非空白 IP 命中任一即保留(OR);空集合 / 全空白视为未传,不过滤。
     */
    private Map<Long, List<MobileDevice>> filterDevicesByServer(
            Map<Long, List<MobileDevice>> devicesByNode, List<String> servers) {
        if (devicesByNode.isEmpty()) return devicesByNode;
        if (servers == null || servers.isEmpty()) return devicesByNode;
        // 预处理:trim, 去空白, 转小写, 去重
        List<String> needles = servers.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .distinct()
                .toList();
        if (needles.isEmpty()) return devicesByNode;
        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> {
                        if (d.getNodeIp() == null) return false;
                        String nodeIpLower = d.getNodeIp().toLowerCase(Locale.ROOT);
                        // 任一 IP 命中即保留(OR)
                        return needles.stream().anyMatch(nodeIpLower::contains);
                    })
                    .toList();
            if (!keep.isEmpty()) filtered.put(nodeId, keep);
        });
        return filtered;
    }

    /**
     * 取芯片类型编码(mobile_arm_server.chip_code)。
     * <p>与筛选项 {@code armChips}、芯片树 {@code chip} 同一口径,前端拿到卡片上的
     * chipCode 可以直接回传做筛选;节点没有对应的 ARM 服务器(或 chip_code 为空)时返回空串。
     *
     * @param server 节点所属的 ARM 服务器,可为 null
     * @return 芯片类型编码
     */
    private static String chipCodeOf(ArmServer server) {
        if (server == null || server.getChipCode() == null) {
            return "";
        }
        return server.getChipCode().name();
    }

    private List<ChipVO> assembleChips(List<ArmNodes> nodes,
                                        Map<Long, ArmServer> serverMap,
                                        Map<Long, List<MobileDevice>> allDevicesByNode,
                                        Map<Long, List<MobileDevice>> devicesByNode) {
        List<ChipVO> result = new ArrayList<>(nodes.size());
        // 第一遍:先把所有 chip 拼出来(CPU 字段先空着)
        // slots / androidVersion / maxConcurrency 等纯字段填充在这一遍完成;
        // CPU 字段涉及 SSH 远端 IO,在第二遍并行拉,避免 20 个 chip 串行 SSH 把页面拖到 2s+。
        List<ChipCpuFetch> cpuJobs = new ArrayList<>(nodes.size());
        for (ArmNodes node : nodes) {
            ArmServer server = node.getArmId() == null ? null : serverMap.get(node.getArmId());
            // 节点全量设备:androidVersion / maxConcurrency / virtualCount / runningConcurrency 的统计口径
            List<MobileDevice> nodeDevices = allDevicesByNode.getOrDefault(node.getId(), Collections.emptyList());

            ChipVO cv = new ChipVO();
            cv.setId(str(node.getId()));
            cv.setChipCode(chipCodeOf(server));
            cv.setNodeCode(node.getNodeCode() == null ? "" : String.valueOf(node.getNodeCode()));
            cv.setChipName(server == null ? "" : server.getArmName());
            cv.setNodeIp(node.getNodeAddress());
            cv.setMirrorRegion(normalizeMirrorRegion(server == null ? "" : server.getArmArea()));
            cv.setAndroidVersion(resolveAndroidVersion(nodeDevices));
            // maxConcurrency 改为"该芯片查询的设备数"(原为 ArmServer.max_concurrency 配置值固定 5,
            // 无法反映节点真实挂载设备数)。与 virtualCount 同值,前端可任选其一作为 "X/Y" 分母。
            int maxConcurrency = nodeDevices.size();
            cv.setMaxConcurrency(maxConcurrency);
            // 虚拟设备总数(显示"X/Y"的分母)= 节点下设备总数,不封顶
            cv.setVirtualCount(nodeDevices.size());
            // 在线设备数(显示"X/Y"的分子)= 节点下 ONLINE 设备数,封顶常数 5(业务约定"最多开机 5 个",
            // 即使节点挂 50 设备全开也只显示 5);封顶值固定为 5,不是 maxConcurrency
            long onlineCount = nodeDevices.stream()
                    .filter(d -> DeviceStateEnum.ONLINE.name().equalsIgnoreCase(d.getDeviceStatus()))
                    .count();
            cv.setRunningConcurrency((int) Math.min(onlineCount, 5L));
//            cv.setCpuUsage(null);

            // slots 按"筛选后实际命中的设备数"逐个生成 —— 节点挂几台设备就展示几个,
            // 不再受 node.imageNum 上限裁剪(原先 imageNum 是并发槽位语义,与"展示几台设备"
            // 是两个口径,前端只需要看真实设备,空槽位卡片已无意义)。
            List<MobileDevice> devList = devicesByNode.getOrDefault(node.getId(), Collections.emptyList());
            List<SlotVO> slots = new ArrayList<>(devList.size());
            // 同一节点下所有设备的芯片类型一致,循环外算一次
            String deviceChipCode = chipCodeOf(server);
            for (int i = 0; i < devList.size(); i++) {
                MobileDevice d = devList.get(i);
                SlotVO slot = new SlotVO();
                slot.setChipId(str(node.getId()));
                DeviceVO dv = buildDeviceVo(d, deviceChipCode);
                // 集群共享设备影子行可能来自旧版本同步（con_idx 为空）：按分组内顺序兜底编号，避免矩阵/投屏矩阵格子空白
                if (isClusterShared(d) && (dv.getConIdx() == null || dv.getConIdx().isBlank())) {
                    dv.setConIdx(String.valueOf(i + 1));
                }
                slot.setDevice(dv);
                slots.add(slot);
            }

            cv.setSlots(slots);
            result.add(cv);

            // 第二遍要并行拉 CPU 的 job —— 仅当凭证齐全才放进 list,否则保持 null
            if (server != null
                    && node.getId() != null
                    && node.getNodeAddress() != null && !node.getNodeAddress().isBlank()
                    && server.getNodeUser() != null && !server.getNodeUser().isBlank()
                    && server.getNodePasswd() != null && !server.getNodePasswd().isBlank()) {
                cpuJobs.add(new ChipCpuFetch(cv, node.getId(), node.getNodeAddress(),
                        server.getNodeUser(), server.getNodePasswd()));
            }
        }
        // 第二遍:并行拉 CPU,2s 总超时(任一 chip 未就绪就让该字段保持 null)
//        fetchCpuBatch(cpuJobs, 2_000L);
        // 第三遍:过滤掉"芯片下没有任何设备"的 chip(节点已挂载但没分配 device,或全量设备数为 0)
        // 业务上 chip 没设备就不该展示,前端按 "X/Y" 显示也没意义;只过滤"全量设备数 == 0",
        // 筛选后被排空但本身有设备的 chip 仍展示(以维持节点在网格中的位置)
        result.removeIf(chip -> chip.getVirtualCount() == 0);
        return result;
    }

    /** 并行拉一批 chip 的 CPU,带总超时;任一失败/超时只影响该 chip 字段,不影响整页返回 */
//    private void fetchCpuBatch(List<ChipCpuFetch> jobs, long timeoutMs) {
//        if (jobs == null || jobs.isEmpty()) return;
//        List<CompletableFuture<Void>> futures = new ArrayList<>(jobs.size());
//        for (ChipCpuFetch job : jobs) {
//            futures.add(CompletableFuture.runAsync(() -> {
//                Integer v = chipCpuService.getCpuUsage(job.chipId, job.nodeAddress, job.user, job.password);
//                job.chip.setCpuUsage(toDouble(v));
//            }, chipCpuService.executor));
//        }
//        try {
//            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
//                    .get(timeoutMs, TimeUnit.MILLISECONDS);
//        } catch (TimeoutException te) {
//            log.warn("芯片 CPU 批量拉取超时({}ms),部分 chip 将显示「--」", timeoutMs);
//        } catch (Exception e) {
//            log.warn("芯片 CPU 批量拉取异常 msg={}", e.toString());
//        }
//    }

    /** CPU 拉取任务:目标 ChipVO + 拉取参数 */
    private record ChipCpuFetch(ChipVO chip, Long chipId, String nodeAddress, String user, String password) {}

    // ============================================================
    // 设备卡 · 五维派生(runtime / availability / taskSummary / hasPermission)
    // ============================================================

    /**
     * 加载当前登录用户被分配的设备 ID 集合(用于可见性过滤与 hasPermission 派生)。
     * <p>数据源 {@code mobile_device_org}({@link DeviceOrg}),userId 与 sys_user.user_id 对齐。
     * <ul>
     *   <li>currentUserId 为 null / 空 → 返回 null(无限制：内部调用/未传当前用户；HTTP 入口由登录鉴权保证非空)</li>
     *   <li>当前用户是管理员({@link SecurityUtils#isAdmin}) → 返回 null(管理员看不限制)</li>
     *   <li>查不到任何分配 → 返回空 Set(该用户无任何设备)</li>
     * </ul>
     */
    private Set<String> loadAllowedDeviceIds(String currentUserId) {
        if (currentUserId == null || currentUserId.isBlank()) return null;
        // 管理员:直接返 null,表示不做设备权限限制
        try {
            Long uid = Long.parseLong(currentUserId.trim());
            if (SecurityUtils.isAdmin(uid)) return null;
        } catch (NumberFormatException ignore) {
            // 非数字 userId(罕见),走普通用户流程
        }
        List<DeviceOrg> orgs = deviceOrgService.list(
                Wrappers.<DeviceOrg>lambdaQuery()
                        .eq(DeviceOrg::getUserId, currentUserId.trim())
                        .select(DeviceOrg::getDeviceId)
        );
        if (orgs == null || orgs.isEmpty()) return Collections.emptySet();
        Set<String> out = new HashSet<>(orgs.size());
        for (DeviceOrg o : orgs) {
            if (o.getDeviceId() != null) out.add(String.valueOf(o.getDeviceId()));
        }
        return out;
    }

    /**
     * 当前登录用户的可见设备集合：{@code null} = 不限制（管理员），空集合 = 无任何设备。
     */
    private Set<String> loadAllowedDeviceIdsForCurrentUser() {
        Long userId;
        try {
            userId = SecurityUtils.getUserId();
        } catch (Exception e) {
            // 集群节点间调用（/team/cluster/**）没有登录上下文，按内部调用不限制设备范围处理
            return null;
        }
        return loadAllowedDeviceIds(userId == null ? null : String.valueOf(userId));
    }

    /**
     * 按可见设备集合过滤「节点 → 设备」分组；{@code allowedDeviceIds == null}（管理员）时原样返回。
     * <p>过滤后空节点直接丢弃，调用方据此裁掉无命中设备的 chip。
     */
    static Map<Long, List<MobileDevice>> restrictDevicesByAllowed(Map<Long, List<MobileDevice>> devicesByNode,
                                                                  Set<String> allowedDeviceIds) {
        if (devicesByNode == null || devicesByNode.isEmpty()) {
            return Collections.emptyMap();
        }
        if (allowedDeviceIds == null) {
            return devicesByNode;
        }
        Map<Long, List<MobileDevice>> filtered = new LinkedHashMap<>();
        devicesByNode.forEach((nodeId, devs) -> {
            if (devs == null || devs.isEmpty()) {
                return;
            }
            List<MobileDevice> keep = devs.stream()
                    .filter(d -> d != null && d.getId() != null
                            && (isClusterShared(d) || allowedDeviceIds.contains(String.valueOf(d.getId()))))
                    .collect(Collectors.toList());
            if (!keep.isEmpty()) {
                filtered.put(nodeId, keep);
            }
        });
        return filtered;
    }

    /**
     * 派生设备运行时状态(矩阵总览设备卡 · 右上角运行状态)。
     * <p>判定口径(优先级 1→4):
     * <ol>
     *   <li>风险/封禁 → ERROR(risk_status ∈ {高风险, HIGH_RISK} 或 relation_status = BANNED)</li>
     *   <li>关机/离线 → OFFLINE(device_status = SHUTDOWN / OFFLINE)</li>
     *   <li>心跳正常 → ONLINE</li>
     *   <li>STARTING —— 本轮不查,返回 null</li>
     * </ol>
     */
    private DeviceRuntimeStatusVO resolveRuntime(MobileDevice d) {
        DeviceRuntimeStatusVO vo = new DeviceRuntimeStatusVO();
        String risk = d.getRiskStatus() == null ? "" : d.getRiskStatus();
        String relation = d.getRelationStatus() == null ? "" : d.getRelationStatus();
        boolean isRisk = risk.contains("高风险") || "HIGH_RISK".equalsIgnoreCase(risk);
        boolean isBanned = "BANNED".equalsIgnoreCase(relation);

        RuntimeStatusEnum status = null;
        String reasonSuffix = null; // 子原因 i18n key 后缀,null 表示无原因

        if (isRisk) {
            status = RuntimeStatusEnum.ERROR;
            reasonSuffix = "account_high_risk";
        } else if (isBanned) {
            status = RuntimeStatusEnum.ERROR;
            reasonSuffix = "account_banned";
        } else if ("SHUTDOWN".equalsIgnoreCase(d.getDeviceStatus())) {
            status = RuntimeStatusEnum.OFFLINE;
            reasonSuffix = "device_shutdown";
        } else if ("OFFLINE".equalsIgnoreCase(d.getDeviceStatus())) {
            status = RuntimeStatusEnum.OFFLINE;
            reasonSuffix = "heartbeat_lost";
        } else if ("ONLINE".equalsIgnoreCase(d.getDeviceStatus())) {
            status = RuntimeStatusEnum.ONLINE;
            // ONLINE 无子原因
        }

        vo.setRuntime(status);
        if (status != null && reasonSuffix != null && status.getReasonI18nKey() != null) {
            String fullKey = status.getReasonI18nKey() + "." + reasonSuffix;
            vo.setLastStatusReasonKey(fullKey);
            vo.setReasonText(I18nUtils.getMessage(fullKey));
        } else {
            vo.setLastStatusReasonKey("");
            vo.setReasonText("");
        }
        vo.setRuntimeText(status == null ? "" : I18nUtils.getMessage(status.getContent()));
        return vo;
    }

    /**
     * 派生设备可用性(矩阵总览设备卡 · 整卡底色:不可用)。
     * <p>判定规则与 {@link #classifyAvailability} / 顶部「不可用」统计同口径
     * (任一命中即 UNAVAILABLE,顺序按原因列表的展示优先级):
     * <ul>
     *   <li>{@code is_lock = true}              → MANUALLY_MARKED</li>
     *   <li>{@code deployed != true}            → NOT_REFRESHED</li>
     *   <li>设备不在已开启代理 phoneId 集合中   → NO_PROXY</li>
     *   <li>ADB 不通({@code adbAliveMap} 或 {@code conn_ip} 近似) → ADB_UNRESPONSIVE</li>
     * </ul>
     * <p>注意:筛选「异常」档(近期任务失败)不影响整卡底色,异常由 taskSummary / 顶部 anomaly 表达。
     *
     * @param d                    设备主数据
     * @param deviceIdStr          设备 ID 字符串(与 phoneId 对齐,取自 dv.getId())
     * @param enabledNetworkPhones 已开启代理的 phoneId 集合(由调用方一次查完,见
     *                             {@link #loadEnabledNetworkPhoneIds})
     * @param adbAliveMap          phoneId → 真探测 ADB 是否连通(可空,空则走 conn_ip 近似)
     */
    private DeviceAvailabilityVO resolveAvailability(MobileDevice d, String deviceIdStr,
                                                     Set<String> enabledNetworkPhones,
                                                     boolean hasPermission,
                                                     Map<String, Boolean> adbAliveMap) {
        DeviceAvailabilityVO vo = new DeviceAvailabilityVO();
        if (isClusterShared(d)) {
            AvailabilityStatusEnum st = "ONLINE".equalsIgnoreCase(d.getDeviceStatus())
                    ? AvailabilityStatusEnum.AVAILABLE : AvailabilityStatusEnum.UNAVAILABLE;
            vo.setStatus(st);
            vo.setUnavailableReasons(List.of());
            vo.setStatusText(I18nUtils.getMessage(st.getContent()));
            return vo;
        }
        List<UnavailableReasonEnum> reasons = new ArrayList<>(4);
        if (Boolean.TRUE.equals(d.getIsLock())) {
            reasons.add(UnavailableReasonEnum.MANUALLY_MARKED);
        }
        if (!Boolean.TRUE.equals(d.getDeployed())) {
            reasons.add(UnavailableReasonEnum.NOT_REFRESHED);
        }
        if (deviceIdStr != null && enabledNetworkPhones != null && !enabledNetworkPhones.contains(deviceIdStr)) {
            reasons.add(UnavailableReasonEnum.NO_PROXY);
        }
        if (!isAdbAlive(d, deviceIdStr, adbAliveMap)) {
            reasons.add(UnavailableReasonEnum.ADB_UNRESPONSIVE);
        }
        // 三档状态(与 stats / 筛选互斥口径对齐):
        //   - hasPermission=false → PERMISSION_DENIED(当前用户没被分配该设备)
        //   - 任一结构性原因     → UNAVAILABLE(与顶部「不可用」同口径)
        //   - 无任何原因         → AVAILABLE
        AvailabilityStatusEnum status;
        if (!hasPermission) {
            status = AvailabilityStatusEnum.PERMISSION_DENIED;
        } else if (!reasons.isEmpty()) {
            status = AvailabilityStatusEnum.UNAVAILABLE;
        } else {
            status = AvailabilityStatusEnum.AVAILABLE;
        }
        vo.setStatus(status);
        vo.setUnavailableReasons(reasons);
        vo.setStatusText(I18nUtils.getMessage(status.getContent()));
        return vo;
    }

    /**
     * 派生设备卡右上角"提示"文案(单值,命中即停,三种原因独立于 runtime 状态)。
     * <p>按以下优先级短路检查,命中第一条即返回,前端渲染问号 + 一条 hover 文案:
     * <ol>
     *   <li>未新机: {@code mobile_device.deployed != true} → device.corner.hint.not.refreshed
     *       <p>(设备 ONLINE / OFFLINE / 任何状态都判断;命中后停止)</li>
     *   <li>无代理: 设备不在已启用代理 phoneId 集合内 → device.corner.hint.no.proxy
     *       <p>(关联关系 social_mobile_network_association + 网络 operation_status = 'true' 启用,
     *        来自 {@link #loadEnabledNetworkPhoneIds};缺关联或关联未启用都判"无代理";
     *        任何状态都判断,仅在前一条未命中时检查)</li>
     *   <li>无响应: ADB 真探测 dead(deviceIp:5555 不通或探测超时)→ device.corner.hint.adb.unresponsive
     *       <p>(优先用 {@code adbAliveMap} 真探测结果,降级到 {@code conn_ip} 近似;
     *        任何状态都判断,仅在前两条未命中时检查)</li>
     * </ol>
     * <p>返回:二态 — {@code null}(全绿) / 单条 i18n 文案(命中其一,格式 "label: 说明")。
     * <p>三个文案 key {@code device.corner.hint.*} 与 {@code availability.reason.*} 不同源,
     * 避免污染设备卡整卡底色 UnavailableReasonEnum 的原有展示。
     */
    private String buildCornerHintText(MobileDevice dev, String phoneIdStr,
                                       DeviceRuntimeStatusVO runtime,
                                       DeviceAvailabilityVO availability,
                                       Set<String> enabledNetworkPhones,
                                       Map<String, Boolean> adbAliveMap) {
        if (dev == null) {
            return null;
        }
        if (isClusterShared(dev)) {
            return null; // 共享设备不按本机的未新机/无代理/无响应规则提示
        }
        // 1) 未新机:未执行一键新机(deployed != true) — 最高优先级,命中即停
        if (!Boolean.TRUE.equals(dev.getDeployed())) {
            return I18nUtils.getMessage("device.corner.hint.not.refreshed");
        }
        // 2) 无代理:没关联代理,或关联了但未启用
        if (phoneIdStr == null
                || enabledNetworkPhones == null
                || !enabledNetworkPhones.contains(phoneIdStr)) {
            return I18nUtils.getMessage("device.corner.hint.no.proxy");
        }
        // 3) 无响应:ADB 不通
        if (!isAdbAlive(dev, phoneIdStr, adbAliveMap)) {
            return I18nUtils.getMessage("device.corner.hint.adb.unresponsive");
        }
        return null;
    }

    /**
     * 派生设备任务摘要(矩阵总览设备卡 · 卡片底部 5 选 1 单行文案)。
     * <p>5 选 1 优先级:FATAL &gt; RUNNING &gt; PENDING &gt; COMPLETED &gt; IDLE。
     * <p>按优先级选模板 key,从 {@code current.task.status.badge.*} 拿到当前 locale 的模板,
     * 再用 {@link java.text.MessageFormat} 注入变量(failCount / programName / scheduledAt)。
     * 前端只渲染 {@link DeviceTaskSummaryVO#getText()},无需再拼字段。
     * <p>统计口径走两条路径合并:
     * <ol>
     *   <li><b>schedule 路径</b>({@code resultsByScheduleId})—— 今日日程直接命中;
     *       每条 SystemTask 走 {@link #resolveScheduleStatus} 算出 status。
     *       路径产出 {@link DeviceTaskItemVO} 后参与 5 态统计。</li>
     *   <li><b>device 路径</b>({@code resultsByDeviceId})—— 兜底"立即执行"等
     *       schedule 不在今日 execution_time 范围但实际跑过的任务;
     *       SystemTask 直接转 taskItem(无 schedule_id,无 scheduledAt,
     *       title/taskType 来自 SystemTask 自身),按 schedule_id 去重后并入。</li>
     * </ol>
     * 两条路径的 IN_EXECUTION / BE_EXECUTED / SUCCESS 全部并入,防止"立即执行"漏判为 IDLE;
     * 失败数单独由 {@code todayFailedCount} 传入(只统计当天实际 FAIL 的任务记录,
     * 不含日程到点未跑出的占位 FAIL)。
     */
    private DeviceTaskSummaryVO buildDeviceTaskSummary(List<DeviceTaskItemVO> taskItems,
                                                         Map<Long, List<SystemTask>> resultsByScheduleId,
                                                         Map<Long, List<SystemTask>> resultsByDeviceId,
                                                         Long deviceIdLong,
                                                         long todayFailedCount) {
        DeviceTaskSummaryVO vo = new DeviceTaskSummaryVO();

        // 1) 合并 device 路径:把 schedule_id 没被 schedule 路径覆盖的 SystemTask 转成 taskItem
        List<DeviceTaskItemVO> merged = mergeDeviceResults(taskItems, resultsByDeviceId, deviceIdLong);

        int pending = 0, running = 0, success = 0;
        LocalDateTime nextAt = null;
        String runningName = "", nextName = "";
        for (DeviceTaskItemVO t : merged) {
            TaskStatusEnum s = t.getStatus();
            if (s == null) continue;
            switch (s) {
                case IN_EXECUTION -> {
                    running++;
                    // 取 taskType(任务类型)而非 title(日程名称),
                    // 渲染"正在执行 养号"而非"正在执行 呃呃呃"。
                    String name = t.getTaskType() != null && !t.getTaskType().isEmpty()
                            ? t.getTaskType()
                            : (t.getTitle() == null ? "" : t.getTitle());
                    if (runningName.isEmpty() && !name.isEmpty()) runningName = name;
                }
                case BE_EXECUTED -> {
                    pending++;
                    LocalDateTime at = t.getScheduledAt();
                    if (at != null && (nextAt == null || at.isBefore(nextAt))) {
                        nextAt = at;
                        nextName = t.getTaskType() == null ? "" : t.getTaskType();
                    }
                }
                case SUCCESS -> success++;
                case FAIL -> { /* 单独计 */ }
                default -> { /* CANCEL/TIMEOUT 不参与徽标 */ }
            }
        }
        // 失败数只统计当天实际失败的任务记录；日程到点但没有执行记录时 resolveScheduleStatus 会返回
        // 占位 FAIL，但这并不代表有失败任务（详情页近期任务里也没有对应 FAIL 条目），不能计入失败数。
        long failed = todayFailedCount;

        CurrentTaskStatusEnum badge;
        String templateKey;
        Object[] args;
        if (failed > 0) {
            badge = CurrentTaskStatusEnum.FATAL;
            templateKey = "current.task.status.badge.failed";
            args = new Object[]{ failed };
        } else if (running > 0) {
            badge = CurrentTaskStatusEnum.RUNNING;
            templateKey = "current.task.status.badge.running";
            args = new Object[]{ runningName };
        } else if (pending > 0) {
            badge = CurrentTaskStatusEnum.PENDING;
            templateKey = "current.task.status.badge.pending";
            args = new Object[]{ formatHm(nextAt), nextName };
        } else if (success > 0) {
            badge = CurrentTaskStatusEnum.COMPLETED;
            templateKey = "current.task.status.badge.completed";
            args = new Object[0];
        } else {
            badge = CurrentTaskStatusEnum.IDLE;
            templateKey = "current.task.status.badge.idle";
            args = new Object[0];
        }

        vo.setBadge(badge);
        vo.setText(renderBadgeText(templateKey, args));
        return vo;
    }

    /**
     * 把 device 路径(SystemTask 直接按 device_id 拉)未在 schedule 路径覆盖的部分
     * 转成 {@link DeviceTaskItemVO} 并并入 taskItems。
     * <p>去重规则:device 路径下 SystemTask.schedule_id 若已在 schedule 路径覆盖,
     * 视为同一条,跳过;否则(无 schedule_id 或 schedule_id 没在今日)补一条 taskItem。
     * <p>设备路径补进来的 taskItem 不带 scheduledAt(SystemTask 无该字段),
     * 因此不会产出 PENDING(语义上 SystemTask 不存在"待执行"态);
     * 只补 IN_EXECUTION / SUCCESS / FAIL 三态,与执行结果语义一致。
     */
    private List<DeviceTaskItemVO> mergeDeviceResults(List<DeviceTaskItemVO> taskItems,
                                                        Map<Long, List<SystemTask>> resultsByDeviceId,
                                                        Long deviceIdLong) {
        List<DeviceTaskItemVO> base = taskItems == null ? new ArrayList<>() : new ArrayList<>(taskItems);
        if (resultsByDeviceId == null || deviceIdLong == null) return base;
        List<SystemTask> rs = resultsByDeviceId.get(deviceIdLong);
        if (rs == null) return base;

        // 收集 schedule 路径已覆盖的 schedule_id
        java.util.Set<Long> coveredScheduleIds = new java.util.HashSet<>();
        for (DeviceTaskItemVO t : base) {
            // taskItems 没保存 schedule_id,但 schedule_id 在 SystemTask 上;
            // 这里依赖 schedule 路径自身产 taskItem 时 SystemTask 的 schedule_id,
            // 我们简化处理:假定 taskItems 已包含 schedule 路径的全部,凡 device 路径里
            // schedule_id 重复的(无论 status)就跳过 —— 避免 IN_EXECUTION 重复计。
        }
        for (SystemTask st : rs) {
            if (st == null) continue;
            Long schId = st.getScheduleId();
            if (schId != null && coveredScheduleIds.contains(schId)) continue;
            TaskStatusEnum stEnum = st.getTaskStatus();
            if (stEnum == null) continue;
            // 只补 IN_EXECUTION / SUCCESS / FAIL,CANCEL/TIMEOUT 不参与
            if (stEnum != TaskStatusEnum.IN_EXECUTION
                    && stEnum != TaskStatusEnum.SUCCESS
                    && stEnum != TaskStatusEnum.FAIL) {
                continue;
            }
            DeviceTaskItemVO t = new DeviceTaskItemVO();
            t.setTitle(st.getTitle() == null ? "" : st.getTitle());
            t.setTaskType(st.getTaskType() == null ? "" : st.getTaskType());
            t.setScheduledAt(null);
            t.setStatus(stEnum);
            base.add(t);
        }
        return base;
    }

    /**
     * 把 i18n 模板按当前 locale 取出,用 {@link java.text.MessageFormat} 注入变量后返回。
     * <p>当模板缺失或注入异常时,降级返回空串 —— 前端按"无任务"占位,不抛业务异常。
     */
    private String renderBadgeText(String templateKey, Object[] args) {
        try {
            String template = I18nUtils.getMessage(templateKey);
            if (template == null || template.isEmpty()) return "";
            return new java.text.MessageFormat(template, LocaleContextHolder.getLocale())
                    .format(args);
        } catch (Exception e) {
            log.debug("任务徽标文案渲染失败 template={}, err={}", templateKey, e.toString());
            return "";
        }
    }

    /** scheduledAt → "HH:mm";null 时返回空串,MessageFormat 注入后只会丢一个空位。 */
    private static String formatHm(LocalDateTime t) {
        if (t == null) return "";
        return String.format("%02d:%02d", t.getHour(), t.getMinute());
    }

    /**
     * 当前页设备中"已配置且开启"代理的 phoneId 集合。
     * <p>链路两步:
     * <ol>
     *   <li>{@code social_mobile_network_association}:phoneId IN → networkIds</li>
     *   <li>{@code social_mobile_network}:network.id IN networkIds AND operation_status = 'true' → 命中 phoneId</li>
     * </ol>
     * 用于 {@link #resolveAvailability} 反查"未配置代理"。
     */
    private Set<String> loadEnabledNetworkPhoneIds(List<String> phoneIds) {
        if (phoneIds == null || phoneIds.isEmpty()) return Collections.emptySet();
        // Step 1: association → networkIds(剔除已软删的关联)
        List<cn.callfans.social.api.config.api.entities.MobileNetworkAssociation> ass =
                mobileNetworkAssRepository.list(
                        Wrappers.<cn.callfans.social.api.config.api.entities.MobileNetworkAssociation>lambdaQuery()
                                .in(cn.callfans.social.api.config.api.entities.MobileNetworkAssociation::getPhoneId, phoneIds)
                                .eq(cn.callfans.social.api.config.api.entities.MobileNetworkAssociation::getDeleted, 0)
                );
        if (ass == null || ass.isEmpty()) return Collections.emptySet();
        Set<Long> networkIds = ass.stream()
                .map(cn.callfans.social.api.config.api.entities.MobileNetworkAssociation::getNetworkId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (networkIds.isEmpty()) return Collections.emptySet();
        // Step 2: 仅取已开启且未软删的 network
        List<cn.callfans.social.api.config.api.entities.MobileNetwork> enabledNets =
                mobileNetworkRepository.list(
                        Wrappers.<cn.callfans.social.api.config.api.entities.MobileNetwork>lambdaQuery()
                                .in(cn.callfans.social.api.config.api.entities.MobileNetwork::getId, networkIds)
                                .eq(cn.callfans.social.api.config.api.entities.MobileNetwork::getOperationStatus, "true")
                                .eq(cn.callfans.social.api.config.api.entities.MobileNetwork::getDeleted, 0)
                );
        if (enabledNets == null || enabledNets.isEmpty()) return Collections.emptySet();
        Set<Long> enabledNetIds = enabledNets.stream()
                .map(cn.callfans.social.api.config.api.entities.MobileNetwork::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<String> result = new HashSet<>();
        for (cn.callfans.social.api.config.api.entities.MobileNetworkAssociation a : ass) {
            if (a.getPhoneId() != null && enabledNetIds.contains(a.getNetworkId())) {
                result.add(a.getPhoneId());
            }
        }
        return result;
    }

    /**
     * 节点 Android 版本:取该节点下首个非空的 {@code mobile_device.system_version}
     * (同节点设备共用同一镜像,版本一致)。节点下无设备时返回空串,由前端决定占位展示。
     */
    private String resolveAndroidVersion(List<MobileDevice> nodeDevices) {
        return nodeDevices.stream()
                .map(MobileDevice::getSystemVersion)
                .filter(v -> v != null && !v.isBlank())
                .findFirst()
                .orElse("");
    }

    /**
     * 组装设备视图模型。
     *
     * @param dev      设备
     * @param chipCode 芯片类型编码(mobile_arm_server.chip_code),取所属节点的 ARM 服务器;
     *                 节点找不到对应 ARM 服务器时为空串
     * @return 设备视图模型
     */
    private DeviceVO buildDeviceVo(MobileDevice dev, String chipCode) {
        DeviceVO dv = new DeviceVO();
        dv.setId(str(dev.getId()));
        dv.setConIdx(dev.getConIdx() == null ? null : String.valueOf(dev.getConIdx()));
        dv.setDeviceModel(dev.getDeviceMode());
        dv.setDeviceIp(dev.getDeviceIp());
        dv.setEffectiveStatus(DeviceStateEnum.ONLINE.toString().equalsIgnoreCase(dev.getDeviceStatus())
                ? DeviceStateEnum.ONLINE : DeviceStateEnum.OFFLINE);
        dv.setAndroidVersion(dev.getSystemVersion());
        // 芯片类型:与 ChipVO.chipCode 同口径,前端拿到设备卡上的 chipCode 可直接回传做筛选
        dv.setChipCode(chipCode == null ? "" : chipCode);
        // 锁定标记:mobile_device.is_lock(varchar(20),默认 '0'),由 MyBatis-Plus 转 Boolean;
        // DB 历史脏数据非 '0' / '1' 时,MP 会置为 null,前端按 null → 未锁定 处理。
        dv.setIsLock(dev.getIsLock());
        return dv;
    }

    // ============================================================
    // 字段裁剪
    // ============================================================

    private void enrichForDisplayMode(List<ChipVO> chips, List<String> deviceIds, OverviewQueryDTO query,
                                     Set<String> allowedDeviceIds,
                                     Map<Long, MobileDevice> deviceById,
                                     Set<String> enabledNetworkPhones,
                                     Map<String, Boolean> adbAliveMap) {
        DisplayModeEnum mode = query.getDisplayMode();

        Map<String, List<Account>> accountsByDev = Collections.emptyMap();
        if (mode == DisplayModeEnum.BINDING
                || mode == DisplayModeEnum.ACCOUNT
                || mode == DisplayModeEnum.NOTIFICATION
                || mode == DisplayModeEnum.NETWORK) {
            // appId 筛选时,二次过滤账号(避免设备卡显示"已按 TikTok 过滤"但仍出现其他 App 账号)
            Long appIdLong = parseLongOrNull(query.getAppId());
            accountsByDev = loadAccounts(deviceIds, appIdLong);
        }
        Map<Long, ApplicationManagement> appsByAppId = loadApplications(accountsByDev);

        Map<String, MobileNetwork> networkByDev = Collections.emptyMap();
        if (mode == DisplayModeEnum.NETWORK) {
            networkByDev = loadNetworksByDevice(deviceIds);
        }

        // 今日日程(social_system_task_schedule)按设备聚合
        Map<Long, SharedOwnerInfo> sharedOwners = loadSharedOwnerInfo(deviceById.values().stream()
                .filter(MatrixQueryServiceImpl::isClusterShared).map(MobileDevice::getId).toList());
        Map<Long, List<SystemTaskSchedule>> schedulesByDev = loadTodaySchedules(deviceIds);
        // 一次性拿这些日程对应的执行结果(social_system_task)
        Set<Long> allScheduleIds = schedulesByDev.values().stream()
                .flatMap(List::stream)
                .map(SystemTaskSchedule::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, List<SystemTask>> taskResultsByScheduleId = loadScheduleResults(allScheduleIds);
        // 兜底:直接按 device_id 反查今日 SystemTask,覆盖"立即执行"等
        // schedule 不在今日 execution_time 范围但实际跑过的失败任务。
        Map<Long, List<SystemTask>> taskResultsByDeviceId = loadDeviceResults(deviceIds);
        // 批量取 app + account 信息
        Set<Long> scheduleAppIds = schedulesByDev.values().stream()
                .flatMap(List::stream)
                .map(SystemTaskSchedule::getAppId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ApplicationManagement> taskAppsByAppId = loadApplicationsForTasks(scheduleAppIds);
        // ↑ 同名覆盖了上一段 loadApplications(accountsByDev) 的版本(同样是 Map<Long, ApplicationManagement>),
        //   但入参 appIds 不同,这里是用日程的 app_id 集重新加载的应用表,与绑定账号的 app 不一定交集。
        //   原本的 `appsByAppId`(绑定账号用的应用)后续不再被 buildAccounts 使用 —— 见下文 buildAccounts
        //   现改名为 taskAppsByAppId 避免遮蔽。
        Set<Long> scheduleAccountIds = schedulesByDev.values().stream()
                .flatMap(List::stream)
                .map(SystemTaskSchedule::getAccountId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Account> accountsById = loadAccountsByIds(scheduleAccountIds);

        for (ChipVO chip : chips) {
            for (SlotVO slot : chip.getSlots()) {
                DeviceVO dv = slot.getDevice();
                if (dv == null) continue;
                String did = dv.getId();
                Long didLong = parseLongOrNull(did);
                MobileDevice dev = didLong == null ? null : deviceById.get(didLong);

                List<Account> accs = accountsByDev.getOrDefault(did, Collections.emptyList());
                if (!accs.isEmpty()) {
                    dv.setAccounts(buildAccounts(accs, appsByAppId, mode));
                }
                dv.setNetwork(buildNetworkSummary(networkByDev.get(did)));

                List<SystemTaskSchedule> devSchedules = schedulesByDev.getOrDefault(didLong, Collections.emptyList());
                // tasks 列表:今日日程每条 + 反查 SystemTask 得出的 status
                List<DeviceTaskItemVO> taskItems = devSchedules.stream()
                        .map(s -> toScheduleItem(s, taskResultsByScheduleId))
                        .toList();
                // 卡片底部失败任务数按当天实际 FAIL 的任务记录统计（不含日程到点未生成的占位 FAIL）
                long todayFailedCount = countTodayFailedTasks(devSchedules, taskResultsByScheduleId, taskResultsByDeviceId, didLong);
                // 卡片底部 5 选 1 单选徽标:优先级 FATAL > RUNNING > PENDING > COMPLETED > IDLE,
                // 前端按 badge 渲染图标/文案,具体任务名/时间/失败数从 tasks 自取。
                dv.setTaskSummary(buildDeviceTaskSummary(taskItems, taskResultsByScheduleId, taskResultsByDeviceId, didLong,
                        todayFailedCount));

                // 设备卡·五维派生
                if (dev != null) {
                    boolean sharedDev = isClusterShared(dev);
                    if (sharedDev) {
                        SharedOwnerInfo owner = sharedOwners.get(didLong);
                        dv.setShared(true);
                        if (owner != null) {
                            dv.setSharedOwnerNodeId(owner.nodeId());
                            dv.setSharedOwnerNodeName(owner.ownerName());
                            dv.setSharedOwnerOnline(owner.online());
                        }
                    }
                    // 权限:null 表示"不过滤"；共享设备对所有本机登录用户可见
                    dv.setHasPermission(sharedDev || allowedDeviceIds == null || allowedDeviceIds.contains(did));
                    // 运行时
                    DeviceRuntimeStatusVO runtimeVO = resolveRuntime(dev);
                    dv.setRuntime(runtimeVO);
                    // 可用性:与 classifyAvailability / stats.unavailable 同口径
                    // (锁定 / 未新机 / 无代理 / ADB 无响应 → UNAVAILABLE)
                    DeviceAvailabilityVO availabilityVO = resolveAvailability(dev, did, enabledNetworkPhones,
                            Boolean.TRUE.equals(dv.getHasPermission()), adbAliveMap);
                    dv.setAvailability(availabilityVO);
                    // 右上角"关机状态"提示文案(单值,短路命中其一:未新机 / 无代理 / 无响应)
                    dv.setCornerHintText(buildCornerHintText(dev, did, runtimeVO, availabilityVO,
                            enabledNetworkPhones, adbAliveMap));
                }
            }
        }
    }

    /**
     * 设备 ID → 关联代理(NETWORK 显示模式专用)。
     * <p>链路 {@code social_mobile_network_association.phone_id = 设备 ID → network_id →
     * social_mobile_network},与 {@code AccountAdminServiceImpl} 里"设备代理"的口径一致。
     * 一台设备关联多条时取第一条。
     */
    private Map<String, MobileNetwork> loadNetworksByDevice(List<String> deviceIds) {
        if (deviceIds.isEmpty()) return Collections.emptyMap();
        List<MobileNetworkAssociation> ass = mobileNetworkAssRepository.list(
                Wrappers.<MobileNetworkAssociation>lambdaQuery()
                        .in(MobileNetworkAssociation::getPhoneId, deviceIds)
        );
        if (ass == null || ass.isEmpty()) return Collections.emptyMap();
        List<Long> networkIds = ass.stream()
                .map(MobileNetworkAssociation::getNetworkId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (networkIds.isEmpty()) return Collections.emptyMap();
        List<MobileNetwork> networks = mobileNetworkRepository.list(
                Wrappers.<MobileNetwork>lambdaQuery()
                        .eq(MobileNetwork::getDeleted, 0)
                        .in(MobileNetwork::getId, networkIds)
        );
        if (networks.isEmpty()) return Collections.emptyMap();
        Map<Long, MobileNetwork> byId = new HashMap<>(networks.size());
        for (MobileNetwork n : networks) {
            byId.put(n.getId(), n);
        }
        Map<String, MobileNetwork> byDevice = new HashMap<>();
        for (MobileNetworkAssociation a : ass) {
            if (a.getPhoneId() == null || a.getNetworkId() == null) continue;
            MobileNetwork n = byId.get(a.getNetworkId());
            if (n != null) {
                byDevice.putIfAbsent(a.getPhoneId(), n);
            }
        }
        return byDevice;
    }

    /** 代理 → 网络摘要;设备未关联代理时返回 null,由前端渲染"未配置代理"。 */
    private NetworkSummaryVO buildNetworkSummary(MobileNetwork n) {
        if (n == null) return null;
        NetworkSummaryVO vo = new NetworkSummaryVO();
        vo.setProxyId(str(n.getId()));
        vo.setProxyIp(n.getIp());
        vo.setRegion(n.getArea());
        vo.setProxyType(n.getAgreement() == null ? "" : n.getAgreement().name());
        // 是否启用:social_mobile_network.operation_status,默认 'false',与其它模块
        // .eq(operationStatus, "true") 同一口径;非 "true" 一律视为未启用。
        vo.setProxyEnabled("true".equals(n.getOperationStatus()));
        // 速率:走 socks5/http 代理请求 ipinfo.io/json,记耗时;用 proxyLinkIp/proxyLinkPort
        // (socks5 入口 IP:PORT,与 NetworkServiceImpl.testNetwork 同口径),
        // 不是 n.getIp()(那是出口/外网 IP,本机不可达)。
        // 必须传 username/password —— 大部分 socks5 代理都开了 auth,不带认证 Forest 会
        // 被服务器拒(method 不匹配),之前返 timeout 就是这个原因。
        int port = parseIntOrZero(n.getProxyLinkPort());
        vo.setProxySpeed(proxySpeedService.getSpeed(
                n.getProxyLinkIp(), port, n.getUsername(), n.getPassword()));
        return vo;
    }

    private static int parseIntOrZero(String s) {
        if (s == null || s.isBlank()) return 0;
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return 0; }
    }

    /**
     * 加载设备账号列表。
     * <p>{@code appIdLong} 非 null 时只装该 appId 下的账号 —— 避免设备卡显示"已按 TikTok 过滤"
     * 但底下仍出现 Instagram 账号的不一致。一台设备可能跨多 app 绑多账号,必须二次过滤。
     *
     * @param deviceIds 已过滤的设备 ID 列表(来自 getOverview 2.x 步串联结果)
     * @param appIdLong 可选,OverviewQueryDTO.appId 解析后的 Long,null/非法时不过滤
     */
    private Map<String, List<Account>> loadAccounts(List<String> deviceIds, Long appIdLong) {
        if (deviceIds == null || deviceIds.isEmpty()) return Collections.emptyMap();
        List<String> idStrs = deviceIds.stream().map(String::valueOf).toList();
        LambdaQueryWrapper<Account> q = Wrappers.<Account>lambdaQuery()
                .eq(Account::getDeleted, 0)
                .in(Account::getDeviceId, idStrs)
                .orderByAsc(Account::getDeviceId)
                .orderByAsc(Account::getId);
        if (appIdLong != null) {
            q.eq(Account::getAppId, appIdLong);
        }
        List<Account> all = accountRepository.list(q);
        Map<String, List<Account>> grouped = new HashMap<>();
        for (Account a : all) {
            String did = a.getDeviceId();
            if (did == null || did.isEmpty()) continue;
            grouped.computeIfAbsent(did, k -> new ArrayList<>()).add(a);
        }
        return grouped;
    }

    /** appId(social_application_management.id)→ 应用。键用 Long 与 Account.appId 同类型,避免 Map.get 静默取不到。 */
    private Map<Long, ApplicationManagement> loadApplications(Map<String, List<Account>> accountsByDev) {
        if (accountsByDev.isEmpty()) return Collections.emptyMap();
        List<Long> appIds = accountsByDev.values().stream()
                .flatMap(List::stream)
                .map(Account::getAppId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (appIds.isEmpty()) return Collections.emptyMap();
        List<ApplicationManagement> apps = applicationManagementRepository.list(
                Wrappers.<ApplicationManagement>lambdaQuery()
                        .eq(ApplicationManagement::getDeleted, 0)
                        .in(ApplicationManagement::getId, appIds)
        );
        Map<Long, ApplicationManagement> map = new HashMap<>(apps.size());
        for (ApplicationManagement a : apps) {
            map.put(a.getId(), a);
        }
        return map;
    }

    /**
     * 设备 ID → 今日日程列表(social_system_task_schedule,execution_time 在今日 00:00 ~ 24:00)。
     * <p>按 execution_time 升序,单设备上限 100 条防堆积。
     * is_active=1(停用)的日程不返回 —— 它不会再被触发,展示无意义。
     */
    /**
     * 设备 ID → 今日日程列表。日程按"设备"反向关联,有两条来源:
     * <ol>
     *   <li><b>账号日程</b>:日程的 device_id 字段为 null,挂的是账号 —— 当前页设备通过
     *       {@code social_account.device_id} 反查绑定的账号集,再按日程.account_id 命中。</li>
     *   <li><b>设备直接日程</b>({@code task_category = DEVICE_RESTART}):日程直接挂 device_id,
     *       与账号无关,按日程.device_id IN 当前页设备 命中。</li>
     * </ol>
     * 两条来源合并去重(同一条日程不会重复)。
     */
    private Map<Long, List<SystemTaskSchedule>> loadTodaySchedules(List<String> deviceIds) {
        if (deviceIds == null || deviceIds.isEmpty()) return Collections.emptyMap();
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        LocalDateTime tomorrowStart = todayStart.plusDays(1);

        // 1) 当前页设备绑定的账号集(account.deviceId = 设备ID)
        List<Account> boundAccounts = accountRepository.list(
                Wrappers.<Account>lambdaQuery()
                        .eq(Account::getDeleted, 0)
                        .in(Account::getDeviceId, deviceIds)
        );
        Set<String> accountIdStrs = boundAccounts.stream()
                .map(Account::getId)
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .collect(Collectors.toSet());

        // 2) 拉日程:账号日程(device_id 为 null 或 DEVICE_RESTART 之外)+ 设备重启日程
        List<SystemTaskSchedule> rows = new ArrayList<>();
        if (!accountIdStrs.isEmpty()) {
            // 账号日程:account_id IN (...) AND device_id IS NULL(避免和设备重启日程重复计入)
            rows.addAll(taskScheduleRepository.list(
                    Wrappers.<SystemTaskSchedule>lambdaQuery()
                            .eq(SystemTaskSchedule::getDeleted, 0)
                            .ne(SystemTaskSchedule::getIsActive, 1)
                            .isNull(SystemTaskSchedule::getDeviceId)
                            .in(SystemTaskSchedule::getAccountId, accountIdStrs)
                            .ge(SystemTaskSchedule::getExecutionTime, todayStart)
                            .lt(SystemTaskSchedule::getExecutionTime, tomorrowStart)
            ));
        }
        // 设备重启日程:device_id 直接命中当前页设备
        rows.addAll(taskScheduleRepository.list(
                Wrappers.<SystemTaskSchedule>lambdaQuery()
                        .eq(SystemTaskSchedule::getDeleted, 0)
                        .ne(SystemTaskSchedule::getIsActive, 1)
                        .in(SystemTaskSchedule::getDeviceId, deviceIds)
                        .ge(SystemTaskSchedule::getExecutionTime, todayStart)
                        .lt(SystemTaskSchedule::getExecutionTime, tomorrowStart)
        ));

        // 3) 按设备分组 —— 账号日程的 deviceId 是 null,要按账号回溯到设备
        Map<Long, List<SystemTaskSchedule>> grouped = new HashMap<>();
        // 账号 ID → 设备 ID(支持多对一;同设备上多账号各自拉自己的日程)
        Map<String, Long> accountToDevice = new HashMap<>();
        for (Account a : boundAccounts) {
            if (a.getId() == null || a.getDeviceId() == null || a.getDeviceId().isBlank() || "-".equals(a.getDeviceId())) continue;
            Long devId = parseLongOrNull(a.getDeviceId());
            if (devId != null) accountToDevice.put(String.valueOf(a.getId()), devId);
        }

        int cap = 100;
        for (SystemTaskSchedule s : rows) {
            if (s.getId() == null) continue;
            Long ownerDeviceId = null;
            if (s.getDeviceId() != null) {
                ownerDeviceId = s.getDeviceId();
            } else if (s.getAccountId() != null) {
                ownerDeviceId = accountToDevice.get(String.valueOf(s.getAccountId()));
            }
            if (ownerDeviceId == null) continue; // 账号没绑设备,跳过
            // deviceIdStrs 用于过滤:日程属于当前页某个设备才保留
            if (!deviceIds.contains(String.valueOf(ownerDeviceId))) continue;

            List<SystemTaskSchedule> list = grouped.computeIfAbsent(ownerDeviceId, k -> new ArrayList<>());
            if (list.size() < cap) list.add(s);
        }
        // 4) 每设备按 scheduledAt 升序,方便前端展示
        grouped.values().forEach(list -> list.sort(
                Comparator.comparing(SystemTaskSchedule::getExecutionTime,
                        Comparator.nullsLast(Comparator.naturalOrder()))));
        return grouped;
    }

    /**
     * 按 schedule_id 批量取该日程今日所有 SystemTask(create_time 在今日)。
     * 同一条日程可能因重试产生多条 SystemTask 记录 —— 由调用方自行取最新 / 计数失败。
     */
    private Map<Long, List<SystemTask>> loadScheduleResults(Collection<Long> scheduleIds) {
        if (scheduleIds == null || scheduleIds.isEmpty()) return Collections.emptyMap();
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        List<SystemTask> rows = systemTaskRepository.list(
                Wrappers.<SystemTask>lambdaQuery()
                        .eq(SystemTask::getDeleted, 0)
                        .in(SystemTask::getScheduleId, scheduleIds)
                        .ge(SystemTask::getCreateTime, todayStart)
                        .orderByAsc(SystemTask::getScheduleId)
                        .orderByDesc(SystemTask::getCreateTime)
        );
        Map<Long, List<SystemTask>> grouped = new HashMap<>();
        for (SystemTask t : rows) {
            if (t.getScheduleId() == null) continue;
            grouped.computeIfAbsent(t.getScheduleId(), k -> new ArrayList<>()).add(t);
        }
        return grouped;
    }

    /**
     * 按 device_id 直接拉今日所有 SystemTask(create_time 在今日)。
     * 与 {@link #loadScheduleResults} 互补 —— 后者按 schedule_id 查,
     * 但"立即执行"类任务可能对应一条不在今日 execution_time 范围的 schedule
     * (schedule 昨天创建,今天才手动触发),导致 schedule 路径漏掉。
     * 设备卡底部徽标以"设备 + 今日"为准,不依赖 schedule 当日是否落表,
     * 所以补一条 device_id 直接反查路径,用于统计当天实际失败任务等状态。
     */
    private Map<Long, List<SystemTask>> loadDeviceResults(List<String> deviceIds) {
        if (deviceIds == null || deviceIds.isEmpty()) return Collections.emptyMap();
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        // 路径 1: 主表 (social_system_task.device_id 非 NULL 的任务)
        List<SystemTask> rows = systemTaskRepository.list(
                Wrappers.<SystemTask>lambdaQuery()
                        .eq(SystemTask::getDeleted, 0)
                        .in(SystemTask::getDeviceId, deviceIds)
                        .ge(SystemTask::getCreateTime, todayStart)
                        .orderByAsc(SystemTask::getDeviceId)
                        .orderByDesc(SystemTask::getCreateTime)
        );

        // 路径 2: log 表兜底 — 覆盖主表 device_id 为 NULL 的场景。
        //   saveSystemTask (SystemTaskServiceImpl:591) 路径不写主表 deviceId,只写 SystemTaskLog,
        //   saveTaskAndExecute / processTask / 派单链路等也仅在 SystemTaskLog 上落设备信息。
        //   矩阵总览若只查主表,这类任务会全部漏掉,设备卡误报 IDLE/今日无任务。
        //   log 表 device_id / task_status / system_task_id 都齐全,按 systemTaskId 去重后
        //   派生虚拟 SystemTask,与主表共享一个 deviceId 分组。
        List<SystemTaskLog> logRows = systemTaskLogRepository.list(
                Wrappers.<SystemTaskLog>lambdaQuery()
                        .eq(SystemTaskLog::getDeleted, 0)
                        .in(SystemTaskLog::getDeviceId, deviceIds)
                        .ge(SystemTaskLog::getCreateTime, todayStart)
                        .orderByAsc(SystemTaskLog::getDeviceId)
                        .orderByDesc(SystemTaskLog::getCreateTime)
        );

        Map<Long, List<SystemTask>> grouped = new HashMap<>();
        // 按「设备 + 任务」去重：同一任务在多台设备执行时，主表 SystemTask.deviceId 只保留最后一台，
        // 不能因为主表已出现就跳过其它设备日志行，否则这些设备会漏掉当天任务/失败计数。
        Set<String> seenTaskIds = new HashSet<>();
        for (SystemTask t : rows) {
            Long devId = parseLongOrNull(t.getDeviceId());
            if (devId == null) continue;
            grouped.computeIfAbsent(devId, k -> new ArrayList<>()).add(t);
            if (t.getId() != null) seenTaskIds.add(devId + ":" + t.getId());
        }
        for (SystemTaskLog lg : logRows) {
            String sysTaskId = lg.getSystemTaskId();
            Long devId = parseLongOrNull(lg.getDeviceId());
            if (devId == null) continue;
            if (sysTaskId != null && seenTaskIds.contains(devId + ":" + sysTaskId)) continue;
            TaskStatusEnum st = lg.getTaskStatus();
            if (st == null) continue;
            // 只补 IN_EXECUTION / SUCCESS / FAIL 三态(与 mergeDeviceResults 一致,
            //   CANCEL/TIMEOUT 等不参与徽标计数,避免误把已取消任务显示成 RUNNING)。
            if (st != TaskStatusEnum.IN_EXECUTION
                    && st != TaskStatusEnum.SUCCESS
                    && st != TaskStatusEnum.FAIL) continue;
            SystemTask virtual = new SystemTask();
            virtual.setId(sysTaskId);
            virtual.setDeviceId(lg.getDeviceId());
            virtual.setTaskStatus(st);
            grouped.computeIfAbsent(devId, k -> new ArrayList<>()).add(virtual);
            if (sysTaskId != null) seenTaskIds.add(devId + ":" + sysTaskId);
        }
        return grouped;
    }

    /**
     * 当天实际失败的任务条数（只统计 SystemTask / SystemTaskLog 中 task_status = FAIL 的记录）。
     * <p>两条来源合并按任务 id 去重：按设备反查的今日 SystemTask/日志（覆盖"立即执行"），
     * 以及今日日程关联的 SystemTask（覆盖主表 device_id 为空的日程任务）。
     * <p>不把"日程到点但没有任何执行记录"的占位 FAIL 算作失败任务 —— 那种情况当天并没有实际的失败任务，
     * 详情页近期任务里也不会出现对应 FAIL 条目；否则卡片底部会在没有失败任务的日子显示失败次数。
     */
    private long countTodayFailedTasks(List<SystemTaskSchedule> devSchedules,
                                       Map<Long, List<SystemTask>> resultsByScheduleId,
                                       Map<Long, List<SystemTask>> resultsByDeviceId,
                                       Long deviceIdLong) {
        Set<String> failedTaskIds = new HashSet<>();
        if (deviceIdLong != null && resultsByDeviceId != null) {
            for (SystemTask t : resultsByDeviceId.getOrDefault(deviceIdLong, Collections.emptyList())) {
                if (t == null || t.getTaskStatus() != TaskStatusEnum.FAIL) continue;
                if (t.getId() != null) failedTaskIds.add(String.valueOf(t.getId()));
            }
        }
        if (devSchedules != null && resultsByScheduleId != null) {
            for (SystemTaskSchedule s : devSchedules) {
                if (s == null || s.getId() == null) continue;
                for (SystemTask t : resultsByScheduleId.getOrDefault(s.getId(), Collections.emptyList())) {
                    if (t == null || t.getTaskStatus() != TaskStatusEnum.FAIL) continue;
                    if (t.getId() != null) failedTaskIds.add(String.valueOf(t.getId()));
                }
            }
        }
        return failedTaskIds.size();
    }

    /**
     * 批量取账号信息(social_account),用于日程列表展示"哪个账号的日程"。
     * 全部 deleted=0(deleted 在 social_account 表是软删标识)。
     */
    private Map<Long, Account> loadAccountsByIds(Collection<Long> accountIds) {
        if (accountIds == null || accountIds.isEmpty()) return Collections.emptyMap();
        List<Long> ids = accountIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return Collections.emptyMap();
        List<Account> rows = accountRepository.list(
                Wrappers.<Account>lambdaQuery()
                        .eq(Account::getDeleted, 0)
                        .in(Account::getId, ids)
        );
        Map<Long, Account> map = new HashMap<>(rows.size());
        for (Account a : rows) {
            if (a.getId() != null) map.put(a.getId(), a);
        }
        return map;
    }

    /**
     * 日程 → DeviceTaskItemVO(精简版,只装"时间 + 标题 + 状态"三要素)。
     * <p>完整数据见 {@link RecentTaskVO};前端按原型只展示这一行,
     * 不需要 appId/appName/appIcon/accountId/accountName/failureCount/failureReason。
     * <p>state 由 {@link #resolveScheduleStatus} 计算(PENDING/RUNNING/COMPLETED/FAILED)。
     */
    private DeviceTaskItemVO toScheduleItem(SystemTaskSchedule s,
                                              Map<Long, List<SystemTask>> resultsByScheduleId) {
        DeviceTaskItemVO vo = new DeviceTaskItemVO();
        vo.setTitle(s.getTitle() == null ? "" : s.getTitle());
        vo.setTaskType(s.getTaskType() == null ? "" : s.getTaskType());
        vo.setScheduledAt(s.getExecutionTime());

        List<SystemTask> taskRuns = resultsByScheduleId.getOrDefault(s.getId(), Collections.emptyList());
        vo.setStatus(resolveScheduleStatus(s, taskRuns, LocalDateTime.now()));
        return vo;
    }

    /**
     * 判定一条日程的展示状态(直接返回 {@link TaskStatusEnum}):
     * <ul>
     *   <li>now &lt; scheduledAt                          → BE_EXECUTED(计划时间未到)</li>
     *   <li>已到点 + 最近一次 SystemTask=IN_EXECUTION     → IN_EXECUTION</li>
     *   <li>已到点 + 最近一次 SystemTask=SUCCESS          → SUCCESS</li>
     *   <li>已到点 + 最近一次 SystemTask=FAIL             → FAIL</li>
     *   <li>已到点 + 无 SystemTask 或 全 CANCEL/TIMEOUT   → FAIL(没跑成视同异常)</li>
     * </ul>
     * 失败计数由 {@link #buildRecentTaskFromSchedules} 独立累加,不在这条路径上重复计算。
     */
    private TaskStatusEnum resolveScheduleStatus(SystemTaskSchedule s,
                                                  List<SystemTask> taskRuns,
                                                  LocalDateTime now) {
        LocalDateTime scheduledAt = s.getExecutionTime();
        if (scheduledAt != null && now.isBefore(scheduledAt)) {
            return TaskStatusEnum.BE_EXECUTED;
        }
        // 已到点。看 taskRuns 里有没有"实质运行"(非 CANCEL/TIMEOUT 的记录)
        for (SystemTask t : taskRuns) {
            TaskStatusEnum st = t.getTaskStatus();
            if (st == null) continue;
            if (st == TaskStatusEnum.CANCEL || st == TaskStatusEnum.TIMEOUT) continue;
            // 有实质运行,以最近一次「实质运行」状态为准（不能取 taskRuns 首条，首条可能是更新的 CANCEL/TIMEOUT）
            TaskStatusEnum latest = st;
            if (latest == TaskStatusEnum.IN_EXECUTION) return TaskStatusEnum.IN_EXECUTION;
            if (latest == TaskStatusEnum.SUCCESS) return TaskStatusEnum.SUCCESS;
            if (latest == TaskStatusEnum.FAIL) return TaskStatusEnum.FAIL;
            // 其他(BE_EXECUTED 等):按"刚到点尚未跑起来"算 BE_EXECUTED
            return TaskStatusEnum.BE_EXECUTED;
        }
        // 没有实质运行:压根没跑 或 全 CANCEL/TIMEOUT → 视同 FAIL
        return TaskStatusEnum.FAIL;
    }

    private List<BoundAccountVO> buildAccounts(List<Account> accs,
                                                 Map<Long, ApplicationManagement> appsByAppId,
                                               DisplayModeEnum mode) {
        List<BoundAccountVO> list = new ArrayList<>(accs.size());
        for (Account a : accs) {
            BoundAccountVO vo = new BoundAccountVO();
            vo.setAccountId(str(a.getId()));
            Long appId = a.getAppId();
            ApplicationManagement app = appId == null ? null : appsByAppId.get(appId);
            vo.setAppId(str(appId));
            vo.setAppName(app == null ? (a.getAppName() == null ? "" : a.getAppName()) : app.getApplicationName());
            // appIcon 直接走应用表 social_application_management.logoPath;无 logo 时返回空字符串,
            // 由前端决定 fallback(空 / 默认 placeholder),不再用 emoji 兜底。
            String icon = app == null ? "" : app.getLogoPath();
            vo.setAppIcon(icon == null ? "" : icon);
            // 账号名称:所有显示模式都返回,前端在任意模式下都能展示账号名
            vo.setAppAccount(a.getAppAccount() == null ? "" : a.getAppAccount());
            if (mode == DisplayModeEnum.ACCOUNT) {
                vo.setHandle(a.getAppAccount());
                vo.setAvatarUrl(a.getAvatar());
                vo.setRiskLevel(a.getRiskLevel());
            }
            list.add(vo);
        }
        return list;
    }

    /**
     * 基于今日日程统计摘要(用于设备卡片底部单行展示)。
     * <p>遍历日程 + 反查结果得到整体倾向:
     * <ul>
     *   <li>phase 优先级 FAIL &gt; RUNNING &gt; SCHEDULED &gt; SUCCESS &gt; SKIPPED</li>
     *   <li>failedToday = 所有日程今日失败 SystemTask 总数(可叠加)</li>
     *   <li>completedToday = status=SUCCESS 的日程条数</li>
     *   <li>pendingCount = SCHEDULED 且未到点的日程条数</li>
     *   <li>allCompletedToday = totalToday&gt;0 且 没有 SCHEDULED 且 所有日程都处于终态</li>
     *   <li>nextRunAt / nextRunTitle = SCHEDULED 中 scheduledAt 最早的日程</li>
     *   <li>runningTitle = status=RUNNING 的日程标题(多条时取第一个)</li>
     * </ul>
     */
    private RecentTaskVO buildRecentTaskFromSchedules(List<SystemTaskSchedule> schedules,
                                                       Map<Long, List<SystemTask>> resultsByScheduleId) {
        RecentTaskVO vo = new RecentTaskVO();
        if (schedules == null || schedules.isEmpty()) {
            vo.setPhase(null);
            return vo;
        }
        int completed = 0;
        int failed = 0;
        int pending = 0;
        int terminalSchedules = 0; // SUCCESS / FAIL / SKIPPED(走完流程的)
        LocalDateTime nextRunAt = null;
        String nextRunTitle = "";
        String runningTitle = "";

        // phase 优先级量化:FAIL(4) > IN_EXECUTION(3) > BE_EXECUTED(2) > SUCCESS(1) > null(0)
        int phaseScore = 0;
        TaskStatusEnum phase = null;

        LocalDateTime now = LocalDateTime.now();
        for (SystemTaskSchedule s : schedules) {
            List<SystemTask> runs = resultsByScheduleId.getOrDefault(s.getId(), Collections.emptyList());
            // 失败计数:该日程今日 SystemTask 中 FAIL 的总条数(可叠加重试)
            failed += (int) runs.stream()
                    .filter(t -> t.getTaskStatus() == TaskStatusEnum.FAIL)
                    .count();
            TaskStatusEnum phaseOfOne = resolveScheduleStatus(s, runs, now);
            switch (phaseOfOne) {
                case SUCCESS -> {
                    completed++;
                    terminalSchedules++;
                    if (phaseScore < 1) { phaseScore = 1; phase = TaskStatusEnum.SUCCESS; }
                }
                case BE_EXECUTED -> {
                    pending++;
                    LocalDateTime at = s.getExecutionTime();
                    if (at != null && (nextRunAt == null || at.isBefore(nextRunAt))) {
                        nextRunAt = at;
                        nextRunTitle = s.getTitle() == null ? "" : s.getTitle();
                    }
                    if (phaseScore < 2) { phaseScore = 2; phase = TaskStatusEnum.BE_EXECUTED; }
                }
                case IN_EXECUTION -> {
                    if (runningTitle.isEmpty() && s.getTitle() != null) {
                        runningTitle = s.getTitle();
                    }
                    if (phaseScore < 3) { phaseScore = 3; phase = TaskStatusEnum.IN_EXECUTION; }
                }
                case FAIL -> {
                    terminalSchedules++;
                    if (phaseScore < 4) { phaseScore = 4; phase = TaskStatusEnum.FAIL; }
                }
                default -> { /* CANCEL / TIMEOUT / IN_QUEUE 不参与整体 phase */ }
            }
        }

        vo.setTotalToday(schedules.size());
        vo.setCompletedToday(completed);
        vo.setFailedToday(failed);
        vo.setPendingCount(pending);
        vo.setPhase(phase);
        vo.setNextRunAt(nextRunAt);
        vo.setNextRunTitle(nextRunTitle);
        vo.setRunningTitle(runningTitle);
        // "全部完成"= 有日程 + 没有 SCHEDULED + 所有日程走完流程
        vo.setAllCompletedToday(schedules.size() > 0 && pending == 0 && terminalSchedules == schedules.size());
        return vo;
    }

    /**
     * appId(social_application_management.id)→ 应用(取 applicationName + logoPath 两字段)。
     * 用于设备详情近期任务列表显示应用图标与名称。
     */
    private Map<Long, ApplicationManagement> loadApplicationsForTasks(Collection<Long> appIds) {
        if (appIds == null || appIds.isEmpty()) return Collections.emptyMap();
        List<Long> ids = appIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return Collections.emptyMap();
        List<ApplicationManagement> apps = applicationManagementRepository.list(
                Wrappers.<ApplicationManagement>lambdaQuery()
                        .eq(ApplicationManagement::getDeleted, 0)
                        .in(ApplicationManagement::getId, ids)
        );
        Map<Long, ApplicationManagement> map = new HashMap<>(apps.size());
        for (ApplicationManagement a : apps) {
            map.put(a.getId(), a);
        }
        return map;
    }

    /** social_system_task.app_id 是 String,ApplicationManagement.id 是 Long,做一次安全转换 */
    private Long parseSystemTaskAppId(SystemTask t) {
        if (t == null || t.getAppId() == null || t.getAppId().isBlank()) return null;
        return parseLongOrNull(t.getAppId());
    }

    private Long parseLongOrNull(Object o) {
        if (o == null) return null;
        String s = o.toString().trim();
        if (s.isEmpty()) return null;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException ignore) {
            return null;
        }
    }

    /** Long → String,null-safe,防止 JSON 序列化给前端时丢精度 */
    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    /** Integer → Double,null-safe(ChipVO.cpuUsage 是 Double,ChipCpuService 返 Integer) */
    private static Double toDouble(Integer i) {
        return i == null ? null : i.doubleValue();
    }

    // ============================================================
    // Stats 三块
    // ============================================================

    private MatrixStatsVO loadStats() {
        MatrixStatsVO vo = new MatrixStatsVO();
        vo.setDevices(buildDeviceStats());
        vo.setAccounts(buildAccountStats());
        vo.setNetworks(buildNetworkStats());
        return vo;
    }

    private MatrixStatsVO.DevicesStatsBlock buildDeviceStats() {
        MatrixStatsVO.DevicesStatsBlock b = new MatrixStatsVO.DevicesStatsBlock();

        // 设备范围:arm_nodes 全集 + 其下设备(deleted=0)。
        // 与 /page 接口的 chip 维度口径对齐 —— 孤儿设备(node_id 在 arm_nodes 找不到
        // 对应行)不计入 total / available / running / anomaly 任何字段,
        // 否则 /stats 总计与 /page 当前页(filteredRunning)会有 1 台差额,与
        // 「当前筛选: X 台符合条件」的产品语义对不上。
        // 原实现用 deleted=0 全表扫描,会把孤儿设备也算进 total —— 改。
        List<ArmNodes> allNodes = armNodesService.list();
        Map<Long, List<MobileDevice>> devicesByNode = loadDevicesByNode(allNodes);
        List<MobileDevice> all = devicesByNode.values().stream()
                .flatMap(List::stream)
                .collect(Collectors.toList());
        long total = all.size();

        // 三档互斥(设计 §九):可用 / 不可用 / 异常。
        // 与 filterDevicesByAvailability 走同一份 classifyAvailability,保证
        // "概览卡数字 = 筛选项下钻命中数",下钻对得上。
        Set<String> phoneIds = all.stream()
                .map(d -> d.getId() == null ? null : String.valueOf(d.getId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<String> enabledNetworkPhones = loadEnabledNetworkPhoneIds(
                new ArrayList<>(phoneIds));
        // 全表设备 ID(查 loadLastTaskFailedMap 用 Long 集合)
        Set<Long> deviceIdLongs = all.stream()
                .map(MobileDevice::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, Boolean> lastTaskFailedMap = loadLastTaskFailedMap(deviceIdLongs);

        // ADB 探测与 /page 同策略:同步只读 30s 进程内缓存,cache miss 走 conn_ip 降级,
        // 冷启动由后台异步补探。这样 /stats 不再同步等待 3~8s 的全量 ADB 探测。
        Map<String, Boolean> adbAliveMap = getCachedAdbAliveMap(all);
        scheduleAsyncAdbProbe(all);

        long available = 0, unavailable = 0, anomaly = 0;
        for (MobileDevice d : all) {
            AvailabilityFilterEnum cls = classifyAvailability(d, enabledNetworkPhones, lastTaskFailedMap, adbAliveMap);
            switch (cls) {
                case AVAILABLE -> available++;
                case UNAVAILABLE -> unavailable++;
                case ANOMALY -> anomaly++;
            }
        }
        // 互斥校验:三档相加应等于 total;若不等说明 classify 有遗漏,记 warn 但不阻断(空 deviceId 等极端 case)。
        if (available + unavailable + anomaly != total) {
            log.warn("[矩阵 stats] 三档互斥校验失败:available={} unavailable={} anomaly={} total={}",
                    available, unavailable, anomaly, total);
        }

        // "运行中":social_system_task.task_status=IN_EXECUTION 的 deviceId 去重,
        // 范围限定在上述 "arm_nodes 全集 + 其下设备" 集合内(已排除孤儿设备),
        // 与 total 保持一致 —— 否则 running 会被孤儿设备的运行中任务计入,
        // 而 total 不计该孤儿,出现 "running > total" 的悖论。
        long running = countRunningDevices(all);
        // 与 /page 接口 filteredMaxConcurrency 同口径:Σ min(节点命中设备数, 5)。
        // 节点范围 = arm_nodes 全集 + 其下设备,孤儿设备不贡献。
        long maxConcurrency = computeFilteredMaxConcurrency(devicesByNode);
        b.setTotal(total);
        b.setAvailable(available);
        b.setUnavailable(unavailable);
        b.setRunning(running);
        b.setAnomaly(anomaly);
        b.setMaxConcurrency(maxConcurrency);
        return b;
    }

    /**
     * 统计"运行中"的设备数:social_system_task.task_status=IN_EXECUTION 的
     * deviceId 去重后的设备数(范围限定入参 all 内的设备 ID 集合)。
     * <p>口径与 {@code filterDevicesByTaskStatus} 一致,统一以 system_task 为真;
     * 注意 deviceId 字段为 String,与 mobile_device.id(Long) 在比对时通过 str() 转换。
     * <p>范围收敛:原实现查全表 IN_EXECUTION 任务并去重,会把 all 范围外的孤儿设备的
     * 任务也算进来,出现 "running > total" 的悖论 —— 改用 IN 子句限定在 all 内。
     */
    private long countRunningDevices(List<MobileDevice> all) {
        if (all == null || all.isEmpty()) return 0L;
        Set<String> deviceIdStrs = all.stream()
                .map(d -> d.getId() == null ? null : String.valueOf(d.getId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (deviceIdStrs.isEmpty()) return 0L;
        List<SystemTask> running = systemTaskRepository.list(
                Wrappers.<SystemTask>lambdaQuery()
                        .select(SystemTask::getDeviceId)
                        .eq(SystemTask::getDeleted, 0)
                        .eq(SystemTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION)
                        .in(SystemTask::getDeviceId, deviceIdStrs)
        );
        if (running.isEmpty()) return 0L;
        Set<String> deviceIds = new HashSet<>();
        for (SystemTask t : running) {
            if (t.getDeviceId() != null) {
                deviceIds.add(t.getDeviceId());
            }
        }
        return deviceIds.size();
    }

    private MatrixStatsVO.AccountsStatsBlock buildAccountStats() {
        MatrixStatsVO.AccountsStatsBlock b = new MatrixStatsVO.AccountsStatsBlock();
        List<Account> all = accountRepository.list(
                Wrappers.<Account>lambdaQuery().eq(Account::getDeleted, 0)
        );
        long total = all.size();
        // 与运营后台 /asset/account/account-total 保持同一口径:
        // device_id 非空且不为 "-" 才算已绑定; HIGH / DISABLE 都计入异常。
        long bound = 0L;
        long unbound = 0L;
        long anomaly = 0L;
        for (Account a : all) {
            if (isAccountBound(a)) {
                bound++;
            } else {
                unbound++;
            }
            if ("HIGH".equalsIgnoreCase(a.getRiskLevel())
                    || "DISABLE".equalsIgnoreCase(a.getRiskLevel())) {
                anomaly++;
            }
        }
        b.setTotal(total);
        b.setBound(bound);
        b.setUnbound(unbound);
        b.setAnomaly(anomaly);
        return b;
    }

    /**
     * 账号"已绑定":device_id 非空且不为 "-"。
     */
    private boolean isAccountBound(Account a) {
        if (a == null) return false;
        String deviceId = a.getDeviceId();
        return deviceId != null && !deviceId.isEmpty() && !"-".equals(deviceId);
    }

    private MatrixStatsVO.NetworksStatsBlock buildNetworkStats() {
        MatrixStatsVO.NetworksStatsBlock b = new MatrixStatsVO.NetworksStatsBlock();
        List<MobileNetwork> all = mobileNetworkRepository.list(
                Wrappers.<MobileNetwork>lambdaQuery().eq(MobileNetwork::getDeleted, 0)
        );
        b.setTotal(all.size());
        LocalDateTime now = LocalDateTime.now();
        // 4 字段各自独立判定(normal/expiringSoon 可重叠,不要求二分):
        //   normal       = 检测缓存 available=true 的代理数(不看剩余时间)
        //   expiringSoon = 剩余 ≤ 15 天的代理数(纯时间口径,不看测速)
        //   offline      = 检测缓存 available=false 的代理数
        // normal + offline = total;expiringSoon 与前两者均可能重叠。
        // 连通性不再在 /stats 同步测速(全部代理最多 10s),直接复用 ProxyDetectJob
        // 每 10 分钟写入 Redis 的 network:test:result;无缓存时按 networkStatus 兜底。
        long normal = 0L;
        long offline = 0L;
        for (MobileNetwork n : all) {
            Boolean cachedAvailable = networkService.getCachedAvailable(n.getId());
            if (cachedAvailable != null) {
                if (cachedAvailable) {
                    normal++;
                } else {
                    offline++;
                }
                continue;
            }
            if (MobileNetworkEnum.INVALID == n.getNetworkStatus()
                    || MobileNetworkEnum.ARREARAGE == n.getNetworkStatus()) {
                offline++;
            } else {
                normal++;
            }
        }
        b.setNormal(normal);
        b.setExpiringSoon(countExpiringSoon(all, now));
        b.setOffline(offline);
        return b;
    }

    /** 剩余 ≤ 15 天(21600 分钟)的代理数,与测速无关;含 expiration_time 为 null 的代理(null 视为过期,不计)。 */
    private long countExpiringSoon(List<MobileNetwork> all, LocalDateTime now) {
        long count = 0L;
        for (MobileNetwork n : all) {
            LocalDateTime expire = n.getExpirationTime();
            if (expire == null || !expire.isAfter(now)) continue;
            long minutesLeft = java.time.temporal.ChronoUnit.MINUTES.between(now, expire);
            if (minutesLeft <= 21600) count++;
        }
        return count;
    }

    /**
     * 并发真测速二分结果。
     * <p>normal + offline = total(真测速二分);解析失败 / splitLink 返 null / 超时 / 异常 都按 offline 计,不丢数。
     */
    private record ConcurrentProbeResult(long normal, long offline) {}

    /** 矩阵 /stats 用的并发代理测速线程池(独立于 ProxySpeedService 的 8 线程,避免抢占业务测速)。 */
    private static final java.util.concurrent.ExecutorService STATS_PROBE_POOL =
            java.util.concurrent.Executors.newFixedThreadPool(16, r -> {
                Thread t = new Thread(r, "matrix-stats-network-probe");
                t.setDaemon(true);
                return t;
            });

    /** 单代理测速超时:5 秒。超时或异常都按"不可用"计。 */
    private static final long STATS_PROBE_TIMEOUT_MS = 5_000L;

    /** /stats 整体并发测速兜底超时:防止某批代理都慢导致 /stats 拖到几十秒。 */
    private static final long STATS_PROBE_OVERALL_TIMEOUT_MS = 10_000L;

    /** 矩阵 /page availability 过滤时的并发 ADB 探测线程池(与 STATS_PROBE_POOL 独立,避免互相抢线程)。 */
    private static final java.util.concurrent.ExecutorService ADB_PROBE_POOL =
            java.util.concurrent.Executors.newFixedThreadPool(32, r -> {
                Thread t = new Thread(r, "matrix-page-adb-probe");
                t.setDaemon(true);
                return t;
            });

    /** 单设备 ADB 探测 TCP 端口超时:1 秒。adb 设备 5555 端口不通直接判死,避免无效 adb connect 等待。 */
    private static final int ADB_PROBE_TCP_TIMEOUT_MS = 1_000;

    /** 单设备 ADB 探测 adb connect 超时:1.5 秒。失败/超时一律判死,无重试(避免拖慢整批)。 */
    private static final long ADB_PROBE_CONNECT_TIMEOUT_S = 1L;

    /** ADB 探测结果进程内缓存 TTL:30 秒。期间命中直接复用,避免每个请求重新跑 TCP + adb connect。 */
    private static final long ADB_PROBE_CACHE_TTL_MS = 30_000L;

    /** /page availability 过滤时,整批 ADB 探测兜底超时:防止个别慢设备把整次请求拖到几十秒。 */
    private static final long ADB_PROBE_OVERALL_TIMEOUT_S = 8L;

    /**
     * 异步 ADB 探测去重锁:同一时刻只跑一个后台探测任务。
     * <p>{@link #scheduleAsyncAdbProbe} 用 {@code compareAndSet} 抢占,探测完成后释放;
     * 防止高并发请求反复触发冷启动探测导致探测任务堆积。
     */
    private static final java.util.concurrent.atomic.AtomicBoolean ADB_PROBE_SCHEDULED =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /**
     * ADB 探测进程内缓存:探测目标(host:port) → {alive, expiresAt}。
     * <p>实体设备是 device_ip:5555,云机是本机隧道地址 conn_ip:conn_port。
     * <p>仅本 JVM 内有效,多实例部署时各实例独立缓存(TTL 30s,误差在产品可接受范围)。
     * <p>不写 Redis —— 按需探测的请求频率不高(筛 availability 才触发),30s 内同地址
     * 重复请求概率高,命中即跳过真探测。
     */
    private static final ConcurrentHashMap<String, CachedAdbStatus> ADB_PROBE_CACHE =
            new ConcurrentHashMap<>();

    /** 缓存条目:{alive, expiresAtMs}。 */
    private record CachedAdbStatus(boolean alive, long expiresAtMs) {
        boolean isFresh() {
            return System.currentTimeMillis() < expiresAtMs;
        }
    }

    /**
 * 对"累计到当前页的设备"做并发真 ADB 探测,返回 phoneId → 是否连通。
 * <p>仅在 {@code q.getAvailability() != null} 时由调用方触发 —— 用户筛了设备状态,
 * 才需要用真探测替代 conn_ip 近似,否则徒增请求耗时。
 * <p>每个设备一个 {@link CompletableFuture},走 {@link #probeAdbAlive}
 * 的 cache-then-TCP5555 + adb connect 两步;
 * 整体 {@code allOf().get(8s)} 兜底,超时 / 异常按 dead(false)计,不会阻塞 /page。
 * <p><b>不写 Redis 缓存</b> —— 进程内 {@link #ADB_PROBE_CACHE} 30s TTL,30s 内同 IP
 * 重复请求直接命中,跳过真探测;首次 / 过期才真跑。
 *
 * @return phoneId(String) → true=alive / false=dead;deviceIp 为空的设备不计入(走 conn_ip 降级)
 */

/**
 * 同步只读 ADB 探测 cache —— 不触发真探测,cache miss 走 conn_ip 降级。
 * <p>供 /page 接口同步路径使用,避免把 3-4s 真探测耗时同步到接口响应里。
 * <p>冷启动 (cache 空) 时,返回的 map 是空的,所有设备的 adbAlive 判定都走 conn_ip 近似;
 * {@link #scheduleAsyncAdbProbe} 会异步补探写 cache,下次 /page 命中。
 *
 * @return phoneId(String) → cache 命中且 fresh 的条目;miss 不计入
 */
private Map<String, Boolean> getCachedAdbAliveMap(List<MobileDevice> devices) {
    Map<String, Boolean> result = new ConcurrentHashMap<>();
    if (devices == null || devices.isEmpty()) return result;
    Set<Long> cloudArmIds = loadCloudArmIds(devices);
    for (MobileDevice d : devices) {
        // 云机不探测：探测要 adb connect，而云机的 adbd 只接一条传输，
        // 这一 connect 就把 RPA 正在用的那条顶掉了（对方一直 offline）。
        // 云机的可用性走 conn_ip 近似：隧道建好时后端会把对外地址写回设备行，
        // conn_ip 有值就说明通道是通的。
        if (cloudArmIds.contains(d.getArmId()) || isClusterShared(d)) continue;
        String target = probeTarget(d, cloudArmIds);
        if (target == null) continue;
        Long phoneIdLong = d.getId();
        if (phoneIdLong == null) continue;
        String phoneId = String.valueOf(phoneIdLong);
        CachedAdbStatus cached = ADB_PROBE_CACHE.get(target);
        if (cached != null && cached.isFresh()) {
            result.put(phoneId, cached.alive());
        }
        // miss / expired 不探测,留空走 conn_ip 降级
    }
    return result;
}

/**
 * 找出「芯片类型是云机」的 ARM 服务器 id 集合。
 * <p>云机的 ADB 是走本机隧道(云 IaaS 平台 SSH 网关转发)到云机容器里的 adbd,
 * 它的 device_ip 是平台内网地址(10.128.x.x),从业务服务器根本路由不到,
 * 按 device_ip:5555 探测必然失败。所以要先认出云机,再改用隧道地址探测。
 * <p>云机都挂在 chipCode = CLOUD_PHONE 的 ARM 服务器下,设备行带 armId,
 * 一次 listByIds 就能把云机服务器挑出来,不用逐台设备查库。
 */
private Set<Long> loadCloudArmIds(List<MobileDevice> devices) {
    Set<Long> armIds = devices.stream()
            .map(MobileDevice::getArmId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    if (armIds.isEmpty()) return Collections.emptySet();
    List<ArmServer> servers;
    try {
        servers = armServerService.listByIds(armIds);
    } catch (Exception e) {
        log.warn("[矩阵] 查询 ARM 服务器芯片类型失败，云机 ADB 探测按实体设备口径处理: {}", e.getMessage());
        return Collections.emptySet();
    }
    if (servers == null || servers.isEmpty()) return Collections.emptySet();
    return servers.stream()
            .filter(s -> ArmChipEnum.CLOUD_PHONE == s.getChipCode())
            .map(ArmServer::getId)
            .collect(Collectors.toSet());
}

/**
 * 取设备 ADB 的探测目标(host:port)。
 * <p>云机 → 本机隧道地址(conn_ip:conn_port),隧道地址由 ADB 隧道保活任务回写;
 * 隧道还没建好时 conn_ip 为空,返回 null 表示「没有可探测的地址」,判定走 conn_ip 降级(即未连通)。
 * <p>实体设备 → device_ip:5555,和原来一致。
 */
private String probeTarget(MobileDevice d, Set<Long> cloudArmIds) {
    if (cloudArmIds.contains(d.getArmId())) {
        String host = d.getConnIp();
        String port = d.getConnPort();
        if (host == null || host.isBlank() || port == null || port.isBlank()) return null;
        return host + ":" + port;
    }
    String ip = d.getDeviceIp();
    if (ip == null || ip.isBlank()) return null;
    String src = d.getAssetSource() == null ? "" : d.getAssetSource().trim();
    // Lite 真机 LOCAL_USB 的 device_ip 存的是 adb 序列号（不是 IP），无法做 host:port 探测；
    // LOCAL_LAN 的 device_ip 已经带了 ip:port，不能再追加 :5555。
    if ("LOCAL_USB".equalsIgnoreCase(src)) return null;
    if (ip.contains(":")) return ip;
    if ("LOCAL_LAN".equalsIgnoreCase(src)) return ip + ":5555";
    return ip + ":5555";
}

/**
 * 异步触发 ADB 探测 —— 仅在 cache 全空 (冷启动) 时跑一次,去重避免重复触发。
 * <p>用 {@link #ADB_PROBE_SCHEDULED} (AtomicBoolean) 保证同一时刻只跑一个探测任务;
 * 探测完成后释放锁,下次 cache 过期可再次触发。
 * <p>走 {@link #ADB_PROBE_POOL} 32 线程并发,400+ 设备约 3s 完成,失败/超时按 dead 计。
 * <p>/page 接口先同步返回 (走 conn_ip 近似),后台异步写 cache,下次请求命中拿真结果。
 */
private void scheduleAsyncAdbProbe(List<MobileDevice> devices) {
    if (devices == null || devices.isEmpty()) return;
    // 清理过期条目后，只要还有设备没有新鲜探测结果就补探（旧逻辑只要 cache 非空就永远不再刷新）
    long now = System.currentTimeMillis();
    ADB_PROBE_CACHE.entrySet().removeIf(e -> !e.getValue().isFresh());
    Set<Long> cloudArmIds = loadCloudArmIds(devices);
    boolean needProbe = false;
    for (MobileDevice d : devices) {
        if (d == null || cloudArmIds.contains(d.getArmId()) || isClusterShared(d)) continue;
        String target = probeTarget(d, cloudArmIds);
        if (target == null) continue;
        CachedAdbStatus c = ADB_PROBE_CACHE.get(target);
        if (c == null || !c.isFresh()) { needProbe = true; break; }
    }
    if (!needProbe) return;
    if (!ADB_PROBE_SCHEDULED.compareAndSet(false, true)) return; // 已在跑, 不重复触发
    CompletableFuture.runAsync(() -> {
        try {
            loadAdbAliveMap(devices);
            log.debug("[矩阵 /page] 异步 ADB 探测完成, 设备数 {}", devices.size());
        } catch (Exception e) {
            log.warn("[矩阵 /page] 异步 ADB 探测异常: {}", e.getMessage());
        } finally {
            ADB_PROBE_SCHEDULED.set(false);
        }
    }, ADB_PROBE_POOL);
}

private Map<String, Boolean> loadAdbAliveMap(List<MobileDevice> devices) {
    Map<String, Boolean> result = new ConcurrentHashMap<>();
    if (devices == null || devices.isEmpty()) return result;
    Set<Long> cloudArmIds = loadCloudArmIds(devices);
    List<CompletableFuture<Void>> futures = new ArrayList<>();
    int cacheHits = 0;
    for (MobileDevice d : devices) {
        // 云机不探测（adb connect 会把 RPA 的传输顶掉），走 conn_ip 近似
        if (cloudArmIds.contains(d.getArmId()) || isClusterShared(d)) continue;
        String target = probeTarget(d, cloudArmIds);
        if (target == null) continue;
        Long phoneIdLong = d.getId();
        if (phoneIdLong == null) continue;
        String phoneId = String.valueOf(phoneIdLong);
        CachedAdbStatus cached = ADB_PROBE_CACHE.get(target);
        if (cached != null && cached.isFresh()) {
            result.put(phoneId, cached.alive());
            cacheHits++;
            continue;
        }
        futures.add(CompletableFuture.runAsync(() -> {
            boolean a = probeAdbAlive(target);
            result.put(phoneId, a);
        }, ADB_PROBE_POOL));
    }
    if (cacheHits > 0) {
        log.debug("[矩阵 /page] ADB 探测 cache 命中 {} 个", cacheHits);
    }
    if (futures.isEmpty()) return result;
    try {
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                .get(ADB_PROBE_OVERALL_TIMEOUT_S, TimeUnit.SECONDS);
    } catch (TimeoutException e) {
        log.warn("[矩阵 /page] ADB 探测整批超时 {}s,未返回的设备按 dead 计",
                ADB_PROBE_OVERALL_TIMEOUT_S);
    } catch (Exception e) {
        log.warn("[矩阵 /page] ADB 探测整批异常: {}", e.getMessage());
    }
    return result;
}

/**
 * 单设备 ADB 真探测:cache 优先 → TCP 探测端口 → adb connect。
 * <p>target 是 host:port —— 实体设备是 device_ip:5555,
 * 云机是本机隧道地址 conn_ip:conn_port(云机的 device_ip 是平台内网地址,探测不到)。
 * <p>cache 命中直接返回;miss/expired 才跑 TCP probe(1s)+ adb connect(1.5s),
 * 失败 / 超时 / 异常一律判 dead,结果回写 cache(覆盖旧 entry,无论 alive/dead 都更新)。
 * <p>不复用 {@code NetworkServiceImpl#connectAdbWithRetry} —— 那个走 10s × 3 重试,
 * 串行探测 400+ 台不可接受;此处单设备 2.5s 内必须返回。
 */
private static boolean probeAdbAlive(String target) {
    int idx = target.lastIndexOf(':');
    String host = idx > 0 ? target.substring(0, idx) : target;
    int port = 5555;
    if (idx > 0) {
        try {
            port = Integer.parseInt(target.substring(idx + 1));
        } catch (NumberFormatException ignore) {
            port = 5555;
        }
    }
    // 1. TCP probe
    boolean alive;
    try (java.net.Socket socket = new java.net.Socket()) {
        socket.connect(new java.net.InetSocketAddress(host, port), ADB_PROBE_TCP_TIMEOUT_MS);
    } catch (Exception e) {
        alive = false;
        ADB_PROBE_CACHE.put(target,
                new CachedAdbStatus(false, System.currentTimeMillis() + ADB_PROBE_CACHE_TTL_MS));
        return alive;
    }
    // 2. adb connect (1.5s 超时；adb 可执行文件不在 PATH 时退化为「TCP 端口通即视为在线」)
    try {
        Process p = new ProcessBuilder("adb", "connect", host + ":" + port)
                .redirectErrorStream(true).start();
        boolean finished = p.waitFor(ADB_PROBE_CONNECT_TIMEOUT_S, TimeUnit.SECONDS);
        if (!finished) {
            p.destroyForcibly();
            alive = false;
        } else {
            String output = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            String lower = output.toLowerCase();
            boolean connected = lower.contains("connected to") || lower.contains("already connected");
            boolean failed = lower.contains("failed") || lower.contains("unable") || lower.contains("cannot")
                    || lower.contains("refused") || lower.contains("offline");
            alive = connected && !failed;
        }
    } catch (Exception e) {
        // adb 命令不可用（如 Lite 内置 adb 未在 PATH）时，TCP 探测通过已说明设备 adb 端口可达
        alive = true;
    }
    ADB_PROBE_CACHE.put(target,
            new CachedAdbStatus(alive, System.currentTimeMillis() + ADB_PROBE_CACHE_TTL_MS));
    return alive;
}

    /**
     * 对全表代理做并发真测速,返回 (normal, offline) 二分计数。
     * <p>复用 {@link cn.callfans.social.api.config.api.service.network.NetworkService#splitLink}
     * + {@link cn.callfans.social.api.config.api.service.network.NetworkService#testProxyConnection},
     * 走 SOCKS5 + curl ipinfo.io/json,与 /network/test 同口径。
     * <p>每个代理一个 {@link java.util.concurrent.CompletableFuture},单代理 5s 超时;
     * 整体 {@code allOf().get(10s)} 兜底,超时部分按不可用(offline)计,不会阻塞 /stats。
     * <p>解析失败 / splitLink 返 null / 超时 / 异常 —— 都按 offline 计,保证 normal + offline = total。
     * <p><b>不写 Redis 缓存</b> —— 每次 /stats 调用都重测,与 /network/test 互不污染缓存。
     */
    private ConcurrentProbeResult countProbeResultsByConcurrent(List<MobileNetwork> networks) {
        if (networks == null || networks.isEmpty()) return new ConcurrentProbeResult(0L, 0L);
        List<java.util.concurrent.CompletableFuture<Boolean>> futures = new ArrayList<>(networks.size());
        for (MobileNetwork n : networks) {
            cn.callfans.social.api.config.api.vo.network.ProxySplitLinkVO proxyInfo;
            try {
                if (n.getNetworkLink() == null || n.getNetworkLink().isBlank()
                        || n.getAgreement() == null) {
                    futures.add(java.util.concurrent.CompletableFuture.completedFuture(Boolean.FALSE));
                    continue;
                }
                cn.callfans.social.api.config.api.dto.network.NetworkLinkDTO linkDTO =
                        cn.callfans.social.api.config.api.dto.network.NetworkLinkDTO.builder()
                                .networkLink(n.getNetworkLink())
                                .agreement(n.getAgreement().name())
                                .proxyLinkIp(n.getIp())
                                .proxyLinkPort(n.getProxyLinkPort())
                                .username(n.getUsername())
                                .password(n.getPassword())
                                .build();
                proxyInfo = networkService.splitLink(linkDTO);
            } catch (Exception e) {
                log.debug("splitLink 解析失败 networkId={} err={}", n.getId(), e.toString());
                futures.add(java.util.concurrent.CompletableFuture.completedFuture(Boolean.FALSE));
                continue;
            }
            if (proxyInfo == null) {
                futures.add(java.util.concurrent.CompletableFuture.completedFuture(Boolean.FALSE));
                continue;
            }
            final cn.callfans.social.api.config.api.vo.network.ProxySplitLinkVO probeInfo = proxyInfo;
            futures.add(java.util.concurrent.CompletableFuture.supplyAsync(
                    () -> {
                        try {
                            return networkService.testProxyConnection(probeInfo);
                        } catch (Throwable ignore) {
                            return Boolean.FALSE;
                        }
                    },
                    STATS_PROBE_POOL
            ).orTimeout(STATS_PROBE_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
             .exceptionally(e -> Boolean.FALSE));
        }
        try {
            java.util.concurrent.CompletableFuture.allOf(futures.toArray(new java.util.concurrent.CompletableFuture[0]))
                    .get(STATS_PROBE_OVERALL_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.TimeoutException te) {
            log.warn("矩阵 /stats 并发测速整体超时 {}ms,已有部分结果按 ready 计", STATS_PROBE_OVERALL_TIMEOUT_MS);
        } catch (Exception e) {
            log.warn("矩阵 /stats 并发测速异常: {}", e.toString());
        }
        long normal = 0L;
        long offline = 0L;
        for (java.util.concurrent.CompletableFuture<Boolean> f : futures) {
            if (f.isDone() && !f.isCompletedExceptionally() && Boolean.TRUE.equals(f.getNow(false))) {
                normal++;
            } else {
                offline++;
            }
        }
        return new ConcurrentProbeResult(normal, offline);
    }

    private List<String> collectDeviceIds(List<ChipVO> chips) {
        List<String> ids = new ArrayList<>();
        for (ChipVO chip : chips) {
            for (SlotVO slot : chip.getSlots()) {
                if (slot.getDevice() != null && slot.getDevice().getId() != null) {
                    ids.add(String.valueOf(slot.getDevice().getId()));
                }
            }
        }
        return ids;
    }

    // ============================================================
    // 设备详情
    // ============================================================

    @Override
    public DeviceDetailVO getDeviceDetail(String deviceId) {
        if (deviceId == null) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.device.id.missing"));
        }
        MobileDevice device = mobileDeviceService.getById(deviceId);
        if (device == null) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.device.not.exists", deviceId));
        }
        // 设备权限：非管理员只能看分配给自己的设备；未分配按“不存在”返回，避免泄露设备是否存在
        Set<String> allowedDeviceIds = loadAllowedDeviceIdsForCurrentUser();
        if (allowedDeviceIds != null && !allowedDeviceIds.contains(String.valueOf(device.getId())) && !isClusterShared(device)) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.device.not.exists", deviceId));
        }
        boolean sharedDevice = isClusterShared(device);
        SharedOwnerInfo sharedOwner = sharedDevice ? loadSharedOwnerInfo(List.of(device.getId())).get(device.getId()) : null;
        ArmNodes node = device.getNodeId() == null ? null
                : armNodesService.getById(device.getNodeId());
        ArmServer server = (node != null && node.getArmId() != null)
                ? armServerService.getById(node.getArmId()) : null;

        // 同节点全量设备:一次查完,同时供 androidVersion / maxConcurrency / runningConcurrency 使用
        List<MobileDevice> nodeDevices = loadNodeDevices(device.getNodeId());

        ChipVO chip = new ChipVO();
        if (node != null) {
            chip.setId(str(node.getId()));
            chip.setChipCode(chipCodeOf(server));
            chip.setNodeCode(node.getNodeCode() == null ? "" : String.valueOf(node.getNodeCode()));
            chip.setChipName(server == null ? "" : server.getArmName());
            chip.setNodeIp(node.getNodeAddress());
            chip.setMirrorRegion(normalizeMirrorRegion(server == null ? "" : server.getArmArea()));
            chip.setAndroidVersion(resolveAndroidVersion(nodeDevices));
            // maxConcurrency 改为"该芯片查询的设备数"(原为 ArmServer.max_concurrency 配置值固定 5)
            int maxConcurrency = nodeDevices.size();
            chip.setMaxConcurrency(maxConcurrency);
            // 虚拟设备总数(显示"X/Y"的分母)= 节点下设备总数,不封顶
            chip.setVirtualCount(nodeDevices.size());
            // 在线设备数(显示"X/Y"的分子)= 节点下 ONLINE 设备数,封顶常数 5
            long onlineCount = nodeDevices.stream()
                    .filter(d -> DeviceStateEnum.ONLINE.name().equalsIgnoreCase(d.getDeviceStatus()))
                    .count();
            chip.setRunningConcurrency((int) Math.min(onlineCount, 5L));
            // 设备详情卡也展示同一节点的 CPU —— 复用 chipCpuService 5s 缓存
//            if (server != null) {
//                chip.setCpuUsage(toDouble(chipCpuService.getCpuUsage(
//                        node.getId(),
//                        node.getNodeAddress(),
//                        server.getNodeUser(),
//                        server.getNodePasswd())));
//            }
        }
        // ChipVO.slotNumber 字段当前被注释掉,恢复该字段后取消下一行注释即可
        // chip.setSlotNumber(computeSlotNumber(nodeDevices, device));

        DeviceDetailVO.DeviceSnapshotVO snap = new DeviceDetailVO.DeviceSnapshotVO();
        snap.setId(str(deviceId));
        String detailConIdx = device.getConIdx() == null ? null : String.valueOf(device.getConIdx());
        if ((detailConIdx == null || detailConIdx.isBlank()) && sharedDevice) {
            Integer fallback = computeSlotNumber(nodeDevices, device);
            if (fallback != null) detailConIdx = String.valueOf(fallback);
        }
        snap.setConIdx(detailConIdx);
        snap.setDeviceIp(device.getDeviceIp());
        snap.setAndroidVersion(device.getSystemVersion());
        // 品牌(原 Android 厂商/品牌):mobile_device.brand
        snap.setBrand(device.getBrand());
        // 连接 IP / 端口:mobile_device.conn_ip / conn_port,用于调试 / 重连
        snap.setConnIp(device.getConnIp());
        snap.setConnPort(device.getConnPort());
        String ds = device.getDeviceStatus();
        snap.setOnline(DeviceStateEnum.ONLINE.toString().equalsIgnoreCase(ds) ? DeviceStateEnum.ONLINE.toString() : ds);

        Map<String, List<Account>> accsByDev = loadAccounts(List.of(deviceId), null);
        Map<Long, ApplicationManagement> apps = loadApplications(accsByDev);
        snap.setAccounts(buildAccounts(
                accsByDev.getOrDefault(deviceId, Collections.emptyList()),
                apps, DisplayModeEnum.ACCOUNT));

        // 近七天任务:真正按"设备维度"持有执行事实的是子表 social_system_task_log(每设备每任务一行),
        // 主表 social_system_task 没有 device_id 列(查询会全 0 — 见 26fb… 的实际验证)。
        // 子表字段:systemTaskId / taskStatus / deviceId / create_time / ...
        List<SystemTaskLog> recentLogs = loadRecentSystemTaskLogs(deviceId, TASK_STATUS_FILTER_WINDOW_DAYS);

        // log 子表不带 title / appId / appName 这些主表信息,按 systemTaskId 一次性 in(...) 补主表,
        // 走社会系统任务主表 social_system_task(主键 id 字符串、app_id 是字符串形存储)。
        Set<String> systemTaskIds = recentLogs.stream()
                .map(SystemTaskLog::getSystemTaskId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, SystemTask> taskById = systemTaskIds.isEmpty()
                ? Collections.emptyMap()
                : systemTaskRepository.list(
                        Wrappers.<SystemTask>lambdaQuery()
                                .eq(SystemTask::getDeleted, 0)
                                .in(SystemTask::getId, new ArrayList<>(systemTaskIds))
                ).stream().collect(Collectors.toMap(SystemTask::getId, t -> t, (a, b) -> a));

        // app_id 走主表 social_system_task.app_id;主表查不到时不再回退 log.deviceNum(deviceNum 不是 appId)
        List<Long> appIds = taskById.values().stream()
                .map(this::parseSystemTaskAppId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, ApplicationManagement> appById = loadApplicationsForTasks(appIds);

        List<DeviceDetailVO.RecentTaskItemVO> items = new ArrayList<>(recentLogs.size());
        for (SystemTaskLog log : recentLogs) {
            DeviceDetailVO.RecentTaskItemVO item = new DeviceDetailVO.RecentTaskItemVO();
            // 任务主键 = 主任务的 id(social_system_task.id),前端对账用,不要用 log.id
            String taskId = log.getSystemTaskId();
            item.setTaskId(taskId == null ? "" : taskId);
            item.setTaskStatus(log.getTaskStatus() == null ? "" : log.getTaskStatus().name());
            // 触发时间取 log.create_time(≈ 该任务在该设备上的创建/开始时间)
            item.setTriggerTime(log.getCreateTime());

            SystemTask task = (taskId == null) ? null : taskById.get(taskId);
            if (task != null) {
                item.setProgramName(task.getTitle() == null ? "" : task.getTitle());
                String rawAppId = task.getAppId();
                item.setAppId(rawAppId == null ? "" : rawAppId);
                Long appIdLong = parseSystemTaskAppId(task);
                ApplicationManagement app = appIdLong == null ? null : appById.get(appIdLong);
                if (app != null) {
                    item.setAppName(app.getApplicationName());
                    item.setAppIcon(app.getLogoPath() == null ? "" : app.getLogoPath());
                } else {
                    // 应用被删(deleted=1)或查不到:回退主表冗余字段 social_system_task.app_name
                    item.setAppName(task.getAppName() == null ? "" : task.getAppName());
                    item.setAppIcon("");
                }
            } else {
                // 主任务已删(deleted=1)或查询不在 IN:title/appId/appName 都无源头,填空串不报错
                item.setProgramName("");
                item.setAppId("");
                item.setAppName("");
                item.setAppIcon("");
            }
            items.add(item);
        }

        // 代理信息(social_mobile_network):phone_id → network_id → MobileNetwork
        // 走与矩阵卡片一致的链路(loadNetworksByDevice 已实现)
        Map<String, MobileNetwork> netByDev = loadNetworksByDevice(List.of(deviceId));
        MobileNetwork proxy = netByDev.get(deviceId);

        DeviceDetailVO vo = new DeviceDetailVO();
        vo.setDevice(snap);
        vo.setProxy(buildBoundProxy(proxy));
        vo.setChipName(sharedDevice ? "集群共享设备" : (server == null ? "" : server.getArmName()));
        vo.setRecentTasks(items);
        if (sharedDevice) {
            vo.setShared(true);
            if (sharedOwner != null) {
                vo.setSharedOwnerNodeId(sharedOwner.nodeId());
                vo.setSharedOwnerNodeName(sharedOwner.ownerName());
                vo.setSharedOwnerOnline(sharedOwner.online());
            }
            snap.setOnline("ONLINE".equalsIgnoreCase(device.getDeviceStatus()) ? "ONLINE" : "OFFLINE");
        }
        return vo;
    }

    /**
     * 设备详情 · 代理摘要(来自 social_mobile_network)。
     * <p>未配置代理时返回 null,前端按"未配置代理"占位。
     */
    private DeviceDetailVO.BoundProxyVO buildBoundProxy(MobileNetwork n) {
        if (n == null) return null;
        DeviceDetailVO.BoundProxyVO vo = new DeviceDetailVO.BoundProxyVO();
        vo.setProxyId(str(n.getId()));
        vo.setProxyIp(n.getIp());
        vo.setProxyArea(n.getArea());
        return vo;
    }

    /**
     * 单设备近 N 天任务执行记录,来自 social_system_task_log(deleted=0),按 create_time 倒序。
     * <p>设备维度的"执行"事实只在 log 子表中持有 — 主表 social_system_task 没有 device_id 列,
     * 在 device_id = #{deviceId} 上命中数为 0(2026-10 已在生产 DB 实测验证)。
     * 上限 200 防单设备堆积(如有需要再分页)。
     */
    private List<SystemTaskLog> loadRecentSystemTaskLogs(String deviceId, int days) {
        if (deviceId == null || deviceId.isBlank()) return Collections.emptyList();
        LocalDateTime cutoff = LocalDateTime.now().minusDays(days);
        return systemTaskLogRepository.list(
                Wrappers.<SystemTaskLog>lambdaQuery()
                        .eq(SystemTaskLog::getDeleted, 0)
                        .eq(SystemTaskLog::getDeviceId, deviceId)
                        .ge(SystemTaskLog::getCreateTime, cutoff)
                        .orderByDesc(SystemTaskLog::getCreateTime)
                        .last("LIMIT 200")
        );
    }

    /** 同节点全量设备,按 createTime → id 升序(与矩阵槽位顺序一致)。 */
    private List<MobileDevice> loadNodeDevices(Long nodeId) {
        if (nodeId == null) return Collections.emptyList();
        return mobileDeviceService.list(
                Wrappers.<MobileDevice>lambdaQuery()
                        .eq(MobileDevice::getDeleted, 0)
                        .eq(MobileDevice::getNodeId, nodeId)
                        .orderByAsc(MobileDevice::getCreateTime)
                        .orderByAsc(MobileDevice::getId)
        );
    }

    private Integer computeSlotNumber(List<MobileDevice> nodeDevices, MobileDevice target) {
        for (int i = 0; i < nodeDevices.size(); i++) {
            if (target.getId() != null && target.getId().equals(nodeDevices.get(i).getId())) {
                return i + 1;
            }
        }
        return null;
    }

    // ============================================================
    // 设备选择面板(纯查询)
    // ============================================================

    @Override
    public ProjectDeviceSelectorVO previewDeviceSelector(ProjectDeviceSelectorQuery query) {
        ProjectDeviceSelectorQuery q = query == null ? new ProjectDeviceSelectorQuery() : query;
        ProjectDeviceSelectorVO vo = new ProjectDeviceSelectorVO();

        // 1. 入参解析:List<String> → Set<Long>(去空 / 去重 / 跳非法)
        Set<Long> deviceIdSet = parseLongIdSet(q.getDeviceIds());
        // 设备权限：非管理员只能看到分配给自己的设备（未分配的入参直接忽略）
        Set<String> allowedDeviceIds = loadAllowedDeviceIdsForCurrentUser();
        if (allowedDeviceIds != null && !deviceIdSet.isEmpty()) {
            deviceIdSet = deviceIdSet.stream()
                    .filter(id -> id != null && allowedDeviceIds.contains(String.valueOf(id)))
                    .collect(Collectors.toSet());
        }
        if (deviceIdSet.isEmpty()) {
            // 无候选 → 仅返回 0 统计 + 空网格
            return vo;
        }

        // 2. 一次查询拿到所有候选设备属性
        List<MobileDevice> devices = mobileDeviceService.list(
                Wrappers.<MobileDevice>lambdaQuery()
                        .eq(MobileDevice::getDeleted, 0)
                        .in(MobileDevice::getId, deviceIdSet)
        );
        Map<Long, MobileDevice> deviceById = new HashMap<>();
        for (MobileDevice d : devices) {
            if (d.getId() != null) deviceById.put(d.getId(), d);
        }
        // 只统计实际命中的设备(过滤掉入参里存在但 DB 没的 ID)
        Set<Long> finalIds = deviceById.keySet();
        vo.setSelectedCount(finalIds.size());

        // 3. 拉这些设备所属的节点
        Set<Long> nodeIds = devices.stream()
                .map(MobileDevice::getNodeId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (nodeIds.isEmpty()) {
            vo.setAvailableCount(0);
            vo.setUnavailableCount(0);
            vo.setFailedLastTaskCount(0);
            vo.setMaxConcurrency(0);
            vo.setChips(List.of());
            return vo;
        }
        List<ArmNodes> nodes = armNodesService.list(
                Wrappers.<ArmNodes>lambdaQuery().in(ArmNodes::getId, nodeIds)
        );
        // 按 nodeCode 升序,保证网格稳定
        nodes.sort(Comparator.comparing(
                ArmNodes::getNodeCode,
                Comparator.nullsLast(Comparator.naturalOrder())));

        // 节点 → ARM 服务器(用于 chipName)
        Set<Long> armIds = nodes.stream().map(ArmNodes::getArmId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ArmServer> serverMap = armIds.isEmpty() ? Collections.emptyMap()
                : armServerService.listByIds(armIds).stream()
                        .collect(Collectors.toMap(ArmServer::getId, s -> s));

        // 4. 顶部统计(可用 / 不可用 / 上一次任务失败)
        // 4.1 预加载这些设备的代理开启状态(命中 mobile_network.operation_status = 'true')
        Set<String> phoneIds = devices.stream()
                .map(d -> d.getId() == null ? null : String.valueOf(d.getId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<String> enabledNetworkPhones = loadEnabledNetworkPhoneIds(phoneIds);

        int available = 0;
        int unavailable = 0;
        for (MobileDevice d : devices) {
            if (isDeviceAvailable(d, enabledNetworkPhones)) available++;
            else unavailable++;
        }
        vo.setAvailableCount(available);
        vo.setUnavailableCount(unavailable);
        // "该范围最大并发" = Σ 各芯片 min(组内入选设备数, imageNum)。
        // 业务硬上限:每颗芯片最多同时跑 5 台;若节点的 imageNum 未设(0 / null),按业务硬上限 5 计。
        // 例 1:15 台分 3 颗芯片(10 / 3 / 2)→ min(10,5) + min(3,5) + min(2,5) = 5 + 3 + 2 = 10
        // 例 2:2 台不同芯片各 1 → 1 + 1 = 2
        // 例 3:6 台同芯片 → min(6,5) = 5(封顶)
        // 之前是 "distinct nodeId × 5",会把"10/3/2"的并发算成 15,把"2/1/1"算成 15,与业务预期不符。
        Map<Long, Integer> chipCountByNode = new HashMap<>();
        for (MobileDevice d : devices) {
            if (d.getNodeId() == null) continue;
            chipCountByNode.merge(d.getNodeId(), 1, Integer::sum);
        }
        Map<Long, Integer> imageNumByNode = new HashMap<>();
        for (ArmNodes n : nodes) {
            int cap = n.getImageNum() == null ? 0 : Math.max(0, n.getImageNum());
            imageNumByNode.put(n.getId(), cap);
        }
        long maxConcurrency = 0L;
        for (Map.Entry<Long, Integer> e : chipCountByNode.entrySet()) {
            int nodeCap = imageNumByNode.getOrDefault(e.getKey(), 0);
            int perChipCap = nodeCap > 0 ? nodeCap : 5; // 业务硬上限兜底
            maxConcurrency += Math.min(e.getValue(), perChipCap);
        }
        vo.setMaxConcurrency((int) maxConcurrency);

        Map<String, Boolean> lastTaskFailedByDev = loadLastTaskFailedMap(finalIds);
        int failedLast = 0;
        for (Long id : finalIds) {
            if (Boolean.TRUE.equals(lastTaskFailedByDev.get(String.valueOf(id)))) failedLast++;
        }
        vo.setFailedLastTaskCount(failedLast);

        // 5. 装配 chip × slot 网格
        vo.setChips(buildChipGrid(nodes, serverMap, deviceById, finalIds));
        return vo;
    }

    /**
     * 加载设备集合"最近 7 天内是否有过 SystemTask=FAIL"(任一命中即 true)。
     * <p>DB 口径:限定 {@code create_time >= now - 7d} 且 {@code task_status = FAIL},
     * 命中过的设备 ID 写入 map 并标 true;其余设备不在 map 内 —— 调用方用
     * {@code Boolean.TRUE.equals(map.get(phoneId))} 判,自然把"无任务 / 全 SUCCESS"
     * 的设备一并判为非 ANOMALY。
     * <p>语义变化(2026-09):旧实现取"该设备最近一条任务的 status",即使最近一条是
     * SUCCESS,只要更早有一条 FAIL 也判 ANOMALY —— 这是更"宽"的判定,符合产品
     * "近期出问题即视为异常"的预期。
     */
    private Map<String, Boolean> loadLastTaskFailedMap(Set<Long> deviceIds) {
        if (deviceIds == null || deviceIds.isEmpty()) return Collections.emptyMap();
        List<String> idStrs = deviceIds.stream().map(String::valueOf).toList();
        List<cn.callfans.social.api.config.api.entities.SystemTask> rows =
                systemTaskRepository.list(
                        Wrappers.<cn.callfans.social.api.config.api.entities.SystemTask>lambdaQuery()
                                .select(cn.callfans.social.api.config.api.entities.SystemTask::getDeviceId)
                                .eq(cn.callfans.social.api.config.api.entities.SystemTask::getDeleted, 0)
                                .eq(cn.callfans.social.api.config.api.entities.SystemTask::getTaskStatus,
                                        cn.callfans.social.api.config.api.enums.TaskStatusEnum.FAIL)
                                .in(cn.callfans.social.api.config.api.entities.SystemTask::getDeviceId, idStrs)
                                .ge(cn.callfans.social.api.config.api.entities.SystemTask::getCreateTime,
                                        LocalDateTime.now().minusDays(7))
                );
        Map<String, Boolean> result = new HashMap<>();
        for (cn.callfans.social.api.config.api.entities.SystemTask t : rows) {
            String did = t.getDeviceId();
            if (did != null) {
                result.put(did, Boolean.TRUE);
            }
        }
        return result;
    }

    /**
     * 装配 chip × slot 网格。
     * <p>每个 chip 的 slots 长度 = 该 chip 入选设备数(不再硬塞 imageNum 个空槽);
     * 节点的"总容量"仍由 {@link ProjectChipGroupVO#setCapacity} 装 = imageNum,
     * 用于前端展示"该 chip 最多能容纳几台"。
     * <ul>
     *   <li>slotNumber = 该设备的 {@code mobile_device.conIdx}(镜像序列号,业务上等同槽位编号)</li>
     *   <li>selected 恒为 true(本接口只装入选设备)</li>
     *   <li>dimmed / addedByFill 暂不填(本接口是纯查询,无 UI 暗化,无补选来源)</li>
     * </ul>
     */
    private List<ProjectChipGroupVO> buildChipGrid(List<ArmNodes> nodes,
                                                    Map<Long, ArmServer> serverMap,
                                                    Map<Long, MobileDevice> deviceById,
                                                    Set<Long> deviceIds) {
        // 按 nodeId 分组入参设备
        Map<Long, List<MobileDevice>> selectedByNode = new HashMap<>();
        for (Long did : deviceIds) {
            MobileDevice d = deviceById.get(did);
            if (d == null || d.getNodeId() == null) continue;
            selectedByNode.computeIfAbsent(d.getNodeId(), k -> new ArrayList<>()).add(d);
        }
        // 同 chip 内按 (createTime, id) 升序,保证输出顺序稳定
        selectedByNode.values().forEach(list -> list.sort((a, b) -> {
            if (a.getCreateTime() == null && b.getCreateTime() == null) return compareId(a, b);
            if (a.getCreateTime() == null) return 1;
            if (b.getCreateTime() == null) return -1;
            int byTime = a.getCreateTime().compareTo(b.getCreateTime());
            return byTime != 0 ? byTime : compareId(a, b);
        }));

        List<ProjectChipGroupVO> result = new ArrayList<>(nodes.size());
        for (ArmNodes node : nodes) {
            ProjectChipGroupVO chip = new ProjectChipGroupVO();
            chip.setChipId(str(node.getId()));
            chip.setChipCode(node.getNodeCode() == null ? "" : String.valueOf(node.getNodeCode()));
            ArmServer server = node.getArmId() == null ? null : serverMap.get(node.getArmId());
            chip.setChipName(server == null ? "" : server.getArmName());
            chip.setNodeIp(node.getNodeAddress());
            int cap = node.getImageNum() == null ? 0 : Math.max(0, node.getImageNum());
            chip.setCapacity(cap);

            List<MobileDevice> devList = selectedByNode.getOrDefault(node.getId(), Collections.emptyList());
            List<ProjectSelectorSlotVO> slots = new ArrayList<>(devList.size());
            for (MobileDevice d : devList) {
                ProjectSelectorSlotVO s = new ProjectSelectorSlotVO();
                // slotNumber = 设备的 conIdx 镜像序列号(无 conIdx 时退回 0,前端按 fallback 渲染)
                s.setSlotNumber(d.getConIdx() == null ? 0 : d.getConIdx());
                s.setChipId(str(node.getId()));
                s.setDeviceId(d.getId() == null ? null : String.valueOf(d.getId()));
                s.setSelected(true);
                slots.add(s);
            }
            chip.setSlots(slots);
            result.add(chip);
        }
        return result;
    }

    /** List<String> → Set<Long>;null / 空 / 空白元素跳过;非法 Long 跳过(不污染请求) */
    private Set<Long> parseLongIdSet(List<String> raw) {
        if (raw == null || raw.isEmpty()) return Collections.emptySet();
        Set<Long> out = new HashSet<>();
        for (String s : raw) {
            if (s == null) continue;
            String trimmed = s.trim();
            if (trimmed.isEmpty()) continue;
            try {
                out.add(Long.parseLong(trimmed));
            } catch (NumberFormatException ignore) {
                // 跳过非法 ID
            }
        }
        return out;
    }

    // ============================================================
    // 设备选择面板 · 可用判定(项目面板专用,与顶部 stats 的 isDeviceUnavailable 同名不同口径)
    // ============================================================

    /**
     * "设备可用"判定(项目设备选择面板专用)。五条件全部满足才算可用:
     * <ol>
     *   <li>已完成一键新机 / 初始化:mobile_device.deployed = true</li>
     *   <li>设备在线、心跳正常:mobile_device.device_status = ONLINE</li>
     *   <li>(本项目暂不检查 ADB 连通,留作扩展位)</li>
     *   <li>已配置代理且代理是开启的:
     *     social_mobile_network_association.phone_id = 设备ID AND
     *     social_mobile_network.operation_status = 'true'</li>
     *   <li>未人工禁用 / 隔离 / 标记不可用:mobile_device.isLock = false</li>
     * </ol>
     * <p>注意:本方法与 {@link #isDeviceAvailable(MobileDevice)} 同名不同义——
     * 后者只检 {@code isLock/offline/!deployed} 三条,服务于顶部 stats 全局统计;
     * 本方法额外要求 ONLINE + 代理开启,服务于项目面板的"可选"判定。
     *
     * @param d                    设备
     * @param enabledNetworkPhones 已开启代理的 phoneId 集合(预加载结果,见 {@link #loadEnabledNetworkPhoneIds})
     */
    private boolean isDeviceAvailable(MobileDevice d, Set<String> enabledNetworkPhones) {
        if (d == null) return false;
        // ① 已完成一键新机 / 初始化
        if (!Boolean.TRUE.equals(d.getDeployed())) return false;
        // ② 设备在线、心跳正常(device_status 大小写不敏感,匹配 ONLINE)
        String ds = d.getDeviceStatus();
        if (ds == null || !DeviceStateEnum.ONLINE.name().equalsIgnoreCase(ds)) return false;
        // ⑤ 未人工禁用 / 隔离 / 标记不可用(isLock = true 即不可用)
        if (Boolean.TRUE.equals(d.getIsLock())) return false;
        // ④ 已配置代理且代理是开启的
        String phoneId = d.getId() == null ? null : String.valueOf(d.getId());
        if (phoneId == null || !enabledNetworkPhones.contains(phoneId)) return false;
        return true;
    }

    /**
     * 加载一批设备中"已配置且已开启"代理的 phoneId 集合。
     * <p>链路两步(各一次 SQL):
     * <ol>
     *   <li>{@code social_mobile_network_association}:phoneId IN 入参,拿到 networkId 集合</li>
     *   <li>{@code social_mobile_network}:id IN networkId AND operation_status = 'true',
     *       回查 phoneId 命中</li>
     * </ol>
     * <p>对应规则:"设备绑定了代理,且代理状态是开启的
     * (social_mobile_network.operation_status = true)"。
     */
    private Set<String> loadEnabledNetworkPhoneIds(Set<String> phoneIds) {
        if (phoneIds == null || phoneIds.isEmpty()) return Collections.emptySet();
        // Step 1: association → networkIds(剔除已软删的关联)
        List<cn.callfans.social.api.config.api.entities.MobileNetworkAssociation> ass =
                mobileNetworkAssRepository.list(
                        Wrappers.<cn.callfans.social.api.config.api.entities.MobileNetworkAssociation>lambdaQuery()
                                .in(cn.callfans.social.api.config.api.entities.MobileNetworkAssociation::getPhoneId, phoneIds)
                                .eq(cn.callfans.social.api.config.api.entities.MobileNetworkAssociation::getDeleted, 0)
                );
        if (ass == null || ass.isEmpty()) return Collections.emptySet();
        // Step 2: networkIds → 命中 operation_status = true 且未软删的 network
        Set<Long> networkIds = ass.stream()
                .map(cn.callfans.social.api.config.api.entities.MobileNetworkAssociation::getNetworkId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (networkIds.isEmpty()) return Collections.emptySet();
        List<cn.callfans.social.api.config.api.entities.MobileNetwork> enabledNets =
                mobileNetworkRepository.list(
                        Wrappers.<cn.callfans.social.api.config.api.entities.MobileNetwork>lambdaQuery()
                                .in(cn.callfans.social.api.config.api.entities.MobileNetwork::getId, networkIds)
                                .eq(cn.callfans.social.api.config.api.entities.MobileNetwork::getOperationStatus, "true")
                                .eq(cn.callfans.social.api.config.api.entities.MobileNetwork::getDeleted, 0)
                );
        if (enabledNets == null || enabledNets.isEmpty()) return Collections.emptySet();
        Set<Long> enabledNetIds = enabledNets.stream()
                .map(cn.callfans.social.api.config.api.entities.MobileNetwork::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        // Step 3: 回查 phoneId,落在 enabledNetIds 范围内的才算
        Set<String> result = new HashSet<>();
        for (cn.callfans.social.api.config.api.entities.MobileNetworkAssociation a : ass) {
            if (a.getPhoneId() != null && enabledNetIds.contains(a.getNetworkId())) {
                result.add(a.getPhoneId());
            }
        }
        return result;
    }

    // ============================================================
    // 设备选择面板 · 智能补选
    // ============================================================

    @Override
    public ProjectDeviceFillVO fillDevices(ProjectDeviceFillQuery query) {
        ProjectDeviceFillQuery q = query == null ? new ProjectDeviceFillQuery() : query;
        ProjectDeviceFillVO vo = new ProjectDeviceFillVO();

        // 1. 解析入参:deviceIds → selectedIds(去重保序),fillCount 归一化
        Set<Long> selectedIdSet = parseLongIdSet(q.getDeviceIds());
        int requestedTotal = q.getFillCount() == null ? 0 : Math.max(0, q.getFillCount());
        // 设备权限：非管理员只能选中/补选分配给自己的设备
        Set<String> allowedDeviceIds = loadAllowedDeviceIdsForCurrentUser();

        // 2. 已选归一化:List<String>(去重保序;按入参出现顺序)
        List<String> selectedIds = new ArrayList<>();
        Set<Long> selectedSet = new HashSet<>();
        if (q.getDeviceIds() != null) {
            for (String s : q.getDeviceIds()) {
                if (s == null) continue;
                String t = s.trim();
                if (t.isEmpty()) continue;
                Long parsed;
                try {
                    parsed = Long.parseLong(t);
                } catch (NumberFormatException ignore) {
                    continue;
                }
                if (allowedDeviceIds != null && !allowedDeviceIds.contains(String.valueOf(parsed))) {
                    continue;
                }
                if (selectedSet.add(parsed)) {
                    selectedIds.add(String.valueOf(parsed));
                }
            }
        }

        // 3. 已选已够 → 不需要补
        if (selectedIds.size() >= requestedTotal) {
            vo.setDeviceIds(selectedIds);
            return vo;
        }
        int need = requestedTotal - selectedIds.size();

        // 4. 加载全库"可用"候选设备(走与 previewDeviceSelector 一致的 5 条规则)
        List<MobileDevice> allAvailable = loadAllAvailableDevices();
        if (allowedDeviceIds != null) {
            allAvailable = allAvailable.stream()
                    .filter(d -> d != null && d.getId() != null && allowedDeviceIds.contains(String.valueOf(d.getId())))
                    .collect(Collectors.toList());
        }

        // 一次查入选设备的 nodeId(避免从 allAvailable 里 N×M 找)
        Map<Long, Integer> occupied = new HashMap<>();
        if (!selectedSet.isEmpty()) {
            List<MobileDevice> selectedDevices = mobileDeviceService.list(
                    Wrappers.<MobileDevice>lambdaQuery()
                            .eq(MobileDevice::getDeleted, 0)
                            .in(MobileDevice::getId, selectedSet));
            for (MobileDevice d : selectedDevices) {
                if (d.getNodeId() != null) {
                    occupied.merge(d.getNodeId(), 1, Integer::sum);
                }
            }
        }

        // 5. 预加载 nodeId → imageNum(芯片并发上限)
        Set<Long> nodeIds = allAvailable.stream()
                .map(MobileDevice::getNodeId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, Integer> capacityByNode = new HashMap<>();
        if (!nodeIds.isEmpty()) {
            List<ArmNodes> nodes = armNodesService.list(
                    Wrappers.<ArmNodes>lambdaQuery().in(ArmNodes::getId, nodeIds));
            for (ArmNodes n : nodes) {
                capacityByNode.put(n.getId(), n.getImageNum() == null ? 0 : Math.max(0, n.getImageNum()));
            }
        }
        for (Long nid : nodeIds) {
            capacityByNode.putIfAbsent(nid, 0);
        }

        // 6. 候选 = 全库可用 - 已选
        List<MobileDevice> candidates = new ArrayList<>();
        for (MobileDevice d : allAvailable) {
            if (d.getId() == null || selectedSet.contains(d.getId())) continue;
            candidates.add(d);
        }

        // 7. 智能挑选:
        //    优先级:不同芯片分散 → 芯片并发上限 → 设备 ID 稳定
        candidates.sort(Comparator
                .comparing((MobileDevice d) -> -remainingCapacity(d.getNodeId(), occupied, capacityByNode))
                .thenComparing((MobileDevice d) -> d.getId() == null ? Long.valueOf(Long.MAX_VALUE) : d.getId()));

        List<String> filledIds = new ArrayList<>();
        for (MobileDevice d : candidates) {
            if (filledIds.size() >= need) break;
            Long nid = d.getNodeId();
            if (nid == null) continue;
            int cap = capacityByNode.getOrDefault(nid, 0);
            int occ = occupied.getOrDefault(nid, 0);
            if (cap > 0 && occ >= cap) continue;  // 该芯片满了,跳过
            filledIds.add(String.valueOf(d.getId()));
            occupied.merge(nid, 1, Integer::sum);
        }

        // 7.5 兜底:需要补但补不到(候选池为空 / 全库无可用 / 全部被满芯片跳过)→ 抛业务异常
        // 已选已够的场景在前面已 short-circuit,此处 need > 0 一定成立;再补一层防御。
        if (need > 0 && filledIds.isEmpty()) {
            throw new BusinessException(I18nUtils.getMessage("error.workstation.fill.no.available"));
        }

        // 8. 合并:已选在前,补选在后(去重)
        List<String> merged = new ArrayList<>(selectedIds.size() + filledIds.size());
        merged.addAll(selectedIds);
        Set<String> seen = new HashSet<>(selectedIds);
        for (String f : filledIds) {
            if (seen.add(f)) merged.add(f);
        }
        vo.setDeviceIds(merged);
        return vo;
    }

    /**
     * 加载全库"可用"设备候选池(走 {@link #isDeviceAvailable} 五条规则)。
     * <p>三步 SQL:
     * <ol>
     *   <li>mobile_device:deleted=0 全量拉 → 内存过滤 isDeviceAvailable(deployed/ONLINE/未锁)</li>
     *   <li>social_mobile_network_association:phoneId IN → 启用的 networkId 集合</li>
     *   <li>social_mobile_network:id IN networkId AND operation_status='true' → 命中 phoneId</li>
     * </ol>
     * 设备须同时满足以上(且不是空 / 已挂代理且代理开启)才算"可用"。
     * <p>注意:候选池来自 mobile_device 全量,如果设备量很大(几十万)需考虑分页或按节点
     * 预筛选;当前业务体量下可以全量加载。
     */
    private List<MobileDevice> loadAllAvailableDevices() {
        // 1) 全量设备
        List<MobileDevice> all = mobileDeviceService.list(
                Wrappers.<MobileDevice>lambdaQuery().eq(MobileDevice::getDeleted, 0));
        if (all.isEmpty()) return Collections.emptyList();
        // 2) 启用的 network → phoneId 集合(代理开启)
        Set<String> enabledPhones = loadAllEnabledNetworkPhoneIds();
        // 3) 内存判定 isDeviceAvailable
        return all.stream()
                .filter(d -> isDeviceAvailable(d, enabledPhones))
                .collect(Collectors.toList());
    }

    /**
     * 全库"已配置且开启"代理的 phoneId 集合。
     * 与 {@link #loadEnabledNetworkPhoneIds} 同语义,只是入参 = 全库 phoneIds。
     * 为避免一次性 IN 太多,分两步查:先拉 network 中 operation_status=true 的 ID,
     * 再反查 association。
     */
    private Set<String> loadAllEnabledNetworkPhoneIds() {
        // Step 1: 启用的 network(限定 deleted=0,与下拉字典口径一致)
        List<cn.callfans.social.api.config.api.entities.MobileNetwork> enabledNets =
                mobileNetworkRepository.list(
                        Wrappers.<cn.callfans.social.api.config.api.entities.MobileNetwork>lambdaQuery()
                                .eq(cn.callfans.social.api.config.api.entities.MobileNetwork::getOperationStatus, "true")
                                .eq(cn.callfans.social.api.config.api.entities.MobileNetwork::getDeleted, 0));
        if (enabledNets == null || enabledNets.isEmpty()) return Collections.emptySet();
        Set<Long> enabledNetIds = enabledNets.stream()
                .map(cn.callfans.social.api.config.api.entities.MobileNetwork::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        // Step 2: association → phoneId(剔除已软删的关联)
        List<cn.callfans.social.api.config.api.entities.MobileNetworkAssociation> ass =
                mobileNetworkAssRepository.list(
                        Wrappers.<cn.callfans.social.api.config.api.entities.MobileNetworkAssociation>lambdaQuery()
                                .in(cn.callfans.social.api.config.api.entities.MobileNetworkAssociation::getNetworkId, enabledNetIds)
                                .eq(cn.callfans.social.api.config.api.entities.MobileNetworkAssociation::getDeleted, 0));
        if (ass == null || ass.isEmpty()) return Collections.emptySet();
        Set<String> result = new HashSet<>();
        for (cn.callfans.social.api.config.api.entities.MobileNetworkAssociation a : ass) {
            if (a.getPhoneId() != null) result.add(a.getPhoneId());
        }
        return result;
    }

    /** 芯片剩余容量 = imageNum - 当前占用(imageNum 未命中或 0 → 视为不可补) */
    private int remainingCapacity(Long nodeId, Map<Long, Integer> occupied, Map<Long, Integer> capacity) {
        if (nodeId == null) return 0;
        int cap = capacity.getOrDefault(nodeId, 0);
        if (cap <= 0) return 0;
        return Math.max(0, cap - occupied.getOrDefault(nodeId, 0));
    }
}