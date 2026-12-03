package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.dispatch.model.behavior.BehaviorConfig;
import cn.callfans.social.api.config.api.dispatch.model.behavior.OperationFrequencyConfig;
import cn.callfans.social.api.config.api.entities.*;
import cn.callfans.social.api.config.api.enums.*;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.repository.*;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * 设备分配：为事件选设备（绑定设备 / 话题设备 / 设备池）并把选中的设备置 ACTIVE。
 * <p>
 * 第 2 阶段整理：{@link #assignDevices} 只做「选候选来源」分流，三个来源各一个方法；
 * 排序 / 过滤 / 抽取 / 冷却计算等纯逻辑在 {@link DeviceSelectionPolicy}，
 * 进程内冷却缓存在 {@link DeviceCooldownRegistry}，本类只保留 DB 查询与状态写回。行为与整理前一致。
 */
@Slf4j
@Service
@DS(DB.CS)
public class DeviceAssignmentService {

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    @Resource
    private DispatchEventDeviceRepository dispatchEventDeviceRepository;

    @Resource
    private EventStrategyRepository eventStrategyRepository;

    @Resource
    private DispatchTopicDeviceRepository dispatchTopicDeviceRepository;

    @Resource
    private DeviceBusyPolicy deviceBusyPolicy;

    @Resource
    private DeviceStatusService deviceStatusService;

    /** R19：RC 入场保留设备（事件选设备设备池分支排除）。 */
    @Resource
    private RcReservedDeviceRegistry rcReservedDeviceRegistry;

    /** 进程内冷却记录：DB 查询之外的最后一道防线，严格防止频率间隔内重复分配。 */
    private final DeviceCooldownRegistry cooldownRegistry = new DeviceCooldownRegistry();

    /** ROUND_ROBIN 游标（进程内，重启后从头开始；事件结束 {@link #clearRoundRobinCursor} 或 24 小时过期清理）。 */
    private final DeviceRoundRobinCursorRegistry roundRobinCursors = new DeviceRoundRobinCursorRegistry();

    private static Random random() {
        return ThreadLocalRandom.current();
    }

    private static boolean isRandomDeviceMode(String extractMode) {
        return DeviceAssignModeEnum.RANDOM_DEVICE.name().equals(extractMode);
    }

    // ====================================================================== 对外入口

    /**
     * 为事件选择并分配设备。候选来源优先级：事件绑定设备 > 话题设备 > 设备池。
     *
     * @param event       当前事件
     * @param project     当前项目
     * @param count       需要分配的设备数（话题分支不受此限制）
     * @param extractMode 抽取模式 RANDOM / WEIGHTED / ROUND_ROBIN，或 RANDOM_DEVICE（设备池候选语义，抽取按 RANDOM）
     * @return 分配的设备ID列表
     */
    @Transactional
    public List<String> assignDevices(DispatchEvent event, DispatchProject project, int count, String extractMode, OperationFrequencyConfig operationFreq) {
        // 1. 事件绑定了设备：只用绑定设备
        List<String> boundDeviceIds = getEventBoundDeviceIds(event.getId());
        if (CollUtil.isNotEmpty(boundDeviceIds)) {
            return assignFromSpecified(event, project, boundDeviceIds, count);
        }

        // 2. 话题事件：独立分配，不受 totalDevices(count) 限制，由操作频率控制
        List<String> topicDeviceIds = getTopicPoolDeviceIds(event.getId());
        if (CollUtil.isNotEmpty(topicDeviceIds)) {
            return assignFromTopicDevices(event, project, topicDeviceIds, operationFreq);
        }

        // 3. 无指定设备，从设备池选择
        List<String> deviceIds = assignFromPool(event, project, count, Collections.emptySet(), extractMode, operationFreq);
        log.info("设备分配完成, eventId={}, count={}, extractMode={}, deviceIds={}",
                event.getId(), deviceIds.size(), extractMode, deviceIds);
        return deviceIds;
    }

    /**
     * 内容策略派单专用：仅从项目设备池随机抽（不走事件绑定/话题强绑定分支），可排除已指定的设备 ID。
     * <p>
     * 与 {@link #assignDevices} 的关键差异：
     * <ul>
     *     <li>不走路径 1（事件绑定）和路径 2（话题强绑定）</li>
     *     <li>支持传入 {@code excludeDeviceIds}，保证与外部指定的设备不重复</li>
     *     <li>复用路径 3 的全部过滤逻辑（EXCEPTION、操作频率、本事件已分配过滤等）</li>
     * </ul>
     */
    @Transactional
    public List<String> assignRandomDevices(DispatchEvent event, DispatchProject project,
                                            int count, Set<String> excludeDeviceIds,
                                            String extractMode, OperationFrequencyConfig operationFreq) {
        List<String> deviceIds = assignFromPool(event, project, count, excludeDeviceIds, extractMode, operationFreq);
        log.info("内容策略派单-随机设备分配完成, eventId={}, count={}, extractMode={}, deviceIds={}",
                event.getId(), deviceIds.size(), extractMode, deviceIds);
        return deviceIds;
    }

    // ====================================================================== 候选来源 1：事件绑定设备

    // ====================================================================== 指定设备（SPECIFIED）

    /**
     * 按指定设备列表分配（SPECIFIED 模式）
     *
     * @param event           当前事件
     * @param project         当前项目
     * @param specifiedIds    指定的设备ID列表
     * @return 实际分配的（空闲的）设备ID列表
     */
    @Transactional
    public List<String> assignSpecifiedDevices(DispatchEvent event, DispatchProject project, List<Long> specifiedIds) {
        if (CollUtil.isEmpty(specifiedIds)) {
            log.warn("指定设备列表为空, eventId={}", event.getId());
            return Collections.emptyList();
        }

        List<DispatchDevicePool> poolDevices = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, project.getId())
                        .ne(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.DISABLED)
                        .in(DispatchDevicePool::getDeviceId, specifiedIds.stream().map(String::valueOf).toList()));

        if (CollUtil.isEmpty(poolDevices)) {
            log.warn("指定设备在项目设备池中不存在或已禁用, eventId={}, specifiedCount={}", event.getId(), specifiedIds.size());
            return Collections.emptyList();
        }

        // B4：指定设备同样排除 DISABLED（查询已过滤）、忙设备（任何项目/事件下有 IN_EXECUTION 任务）；
        // EXCEPTION 设备遵循风控「排除异常设备」配置（与设备池路径同口径，水位任务不做）。
        poolDevices = deviceBusyPolicy.excludeBusy(poolDevices);
        if (EventTypeEnum.WATER_LEVEL != event.getTriggerType() && resolveExcludeException(event)) {
            poolDevices = DeviceSelectionPolicy.removeExceptionStatus(poolDevices);
        }
        if (CollUtil.isEmpty(poolDevices)) {
            log.warn("指定设备均为忙/异常，本轮无可分配, eventId={}, specifiedCount={}", event.getId(), specifiedIds.size());
            return Collections.emptyList();
        }

        // 按执行次数排序（组内打散）后返回
        List<String> deviceIds = DeviceSelectionPolicy.sortByOperationNumWithShuffle(poolDevices, random()).stream()
                .map(DispatchDevicePool::getDeviceId)
                .collect(Collectors.toList());

        log.info("指定设备分配完成, eventId={}, assigned={}/{}", event.getId(), deviceIds.size(), specifiedIds.size());

        return deviceIds;
    }

    /**
     * 获取事件绑定的设备ID列表
     */
    private List<String> getEventBoundDeviceIds(Long eventId) {
        List<DispatchEventDevice> bindings = dispatchEventDeviceRepository.getService().list(
                new LambdaQueryWrapper<DispatchEventDevice>().eq(DispatchEventDevice::getEventId, eventId));
        if (CollUtil.isEmpty(bindings)) {
            return Collections.emptyList();
        }
        return bindings.stream()
                .map(b -> String.valueOf(b.getDeviceId()))
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
    }

    private List<String> getTopicPoolDeviceIds(Long eventId) {
        // 改用新表 social_dispatch_topic_device：按 eventId 拉所有绑设备 ID
        List<DispatchTopicDevice> topicDevices = dispatchTopicDeviceRepository.getService().list(
                new LambdaQueryWrapper<DispatchTopicDevice>()
                        .eq(DispatchTopicDevice::getEventId, eventId)
                        .isNotNull(DispatchTopicDevice::getDeviceId));
        if (CollUtil.isEmpty(topicDevices)) {
            return Collections.emptyList();
        }
        return topicDevices.stream()
                .map(DispatchTopicDevice::getDeviceId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toList());
    }

    /**
     * 事件绑定设备：排除 DISABLED / 忙设备 / 按风控排除异常设备（B4）；排除本事件已分配过的；按 count 截取；仅把实际分配的置 ACTIVE。
     */
    private List<String> assignFromSpecified(DispatchEvent event, DispatchProject project,
                                              List<String> specifiedIds, int count) {
        List<Long> longIds = specifiedIds.stream()
                .map(id -> { try { return Long.valueOf(id); } catch (NumberFormatException e) { return null; } })
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
        List<String> assigned = assignSpecifiedDevices(event, project, longIds);

        Set<String> alreadyAssignedForEvent = assignedDeviceIdsOf(loadEventTasks(event.getId()));
        if (CollUtil.isNotEmpty(alreadyAssignedForEvent)) {
            assigned = assigned.stream()
                    .filter(id -> !alreadyAssignedForEvent.contains(id))
                    .collect(Collectors.toList());
        }

        if (assigned.size() > count) {
            assigned = assigned.subList(0, count);
        }
        if (CollUtil.isNotEmpty(assigned)) {
            updateDeviceStatus(assigned, project.getId());
        }
        return assigned;
    }

    // ====================================================================== 候选来源 2：话题设备

    /**
     * 话题设备：设备独立分配（不受 count 限制）。排序为「ACTIVE 且无 IN_EXECUTION」优先，其余在后，
     * 各组按 operationNum 升序并随机打散；再经频率冷却过滤。话题设备不在池里 / 已全部分配过时返回空，不回落设备池。
     */
    private List<String> assignFromTopicDevices(DispatchEvent event, DispatchProject project,
                                                List<String> topicDeviceIds, OperationFrequencyConfig operationFreq) {
        List<DispatchDevicePool> poolDevices = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, project.getId())
                        .in(DispatchDevicePool::getDeviceId, topicDeviceIds));
        if (CollUtil.isEmpty(poolDevices)) {
            return Collections.emptyList();
        }

        // A) 排除本事件已分配过的设备（同一事件每台设备只分配一次）
        List<DispatchJobTask> sameEventTasks = loadEventTasks(event.getId());
        poolDevices = DeviceSelectionPolicy.excludeAssigned(poolDevices,
                assignedDeviceIdsOf(sameEventTasks), assignedDeviceIpsOf(sameEventTasks));
        if (CollUtil.isEmpty(poolDevices)) {
            return Collections.emptyList();
        }

        // B) 这些设备是否忙（任何项目/事件下有 IN_EXECUTION 任务），仅用于分组排序：不忙的 ACTIVE 在前
        Set<String> executingDeviceIds = deviceBusyPolicy.findBusyDeviceIds(
                poolDevices.stream().map(DispatchDevicePool::getDeviceId).collect(Collectors.toList()));

        // C) 排序
        List<DispatchDevicePool> sorted = DeviceSelectionPolicy.activeThenRest(poolDevices, executingDeviceIds, random());

        // D) 单台操作频率过滤：operationFreq 为 null 则从策略兜底加载
        OperationFrequencyConfig freq = resolveOperationFreq(event, operationFreq);
        List<String> result = applyCooldown(sorted, project.getId(), event.getId(), freq).stream()
                .map(DispatchDevicePool::getDeviceId).collect(Collectors.toList());
        if (CollUtil.isNotEmpty(result)) {
            updateDeviceStatus(result, project.getId());
            cooldownRegistry.record(result);
        }
        return result;
    }

    // ====================================================================== 候选来源 3：设备池

    /**
     * 设备池分配：候选 → （复用已完成任务的 ACTIVE）→ 排除外部指定 → 排除本事件已分配 → 频率冷却 →
     * 异常设备过滤 → 抽取 → 置 ACTIVE → 记录冷却。{@link #assignDevices} 路径 3 与
     * {@link #assignRandomDevices} 共用，区别仅是后者可传入 excludeDeviceIds。
     */
    private List<String> assignFromPool(DispatchEvent event, DispatchProject project, int count,
                                        Set<String> excludeDeviceIds, String extractMode,
                                        OperationFrequencyConfig operationFreq) {
        List<DispatchDevicePool> available = isRandomDeviceMode(extractMode)
                ? findAvailableDevicesPrioritizingWaterLevel(project, event)
                : findAvailableDevices(project);

        if (available.size() < count) {
            log.warn("项目[{}]可用空闲设备不足，当前需要 {} 台，实际空闲 {} 台，尝试复用已完成任务的活跃设备",
                    project.getProjectName(), count, available.size());
        }

        available = mergeReusableActiveDevices(available, project, event, extractMode);

        // RANDOM_DEVICE 模式：按风控「排除异常设备」处理 EXCEPTION 设备；水位任务不做（水位入场可用 EXCEPTION 设备）。
        // ★ 放在所有过滤之前：允许异常设备时，EXCEPTION 设备作为普通候选并入，与其他设备一样经过
        //   「外部排除 / 本事件已分配 / 冷却 / 忙」过滤后再抽取，不再绕过。
        if (isRandomDeviceMode(extractMode) && EventTypeEnum.WATER_LEVEL != event.getTriggerType()) {
            available = applyExceptionPolicy(event, project, available);
        }

        // R19：RC 入场（直播间人数脚本）保留设备不被事件选走；水位入场不受此限
        if (rcReservedDeviceRegistry != null && EventTypeEnum.WATER_LEVEL != event.getTriggerType()) {
            Set<String> reserved = rcReservedDeviceRegistry.reservedIds(project.getId());
            if (!reserved.isEmpty()) {
                int before = available.size();
                available = available.stream()
                        .filter(d -> d.getDeviceId() == null || !reserved.contains(d.getDeviceId()))
                        .collect(Collectors.toList());
                if (available.size() < before) {
                    log.info("RC入场保留设备排除: eventId={}, 排除{}台, 剩余{}台", event.getId(), before - available.size(), available.size());
                }
            }
        }

        // 排除外部传入的设备 ID（如话题强绑定的设备，避免重复）
        if (CollUtil.isNotEmpty(excludeDeviceIds)) {
            int before = available.size();
            available = DeviceSelectionPolicy.excludeDeviceIds(available, excludeDeviceIds);
            if (available.size() < before) {
                log.info("内容策略派单-排除指定设备: eventId={}, 排除{}台, 剩余{}台",
                        event.getId(), before - available.size(), available.size());
            }
        }

        // 排除本事件已分配过的设备（同一事件每台设备只分配一次，不重复选择）
        List<DispatchJobTask> eventTasks = loadEventTasks(event.getId());
        Set<String> assignedIds = assignedDeviceIdsOf(eventTasks);
        Set<String> assignedIps = assignedDeviceIpsOf(eventTasks);
        if (CollUtil.isNotEmpty(assignedIds) || CollUtil.isNotEmpty(assignedIps)) {
            int before = available.size();
            available = DeviceSelectionPolicy.excludeAssigned(available, assignedIds, assignedIps);
            if (available.size() < before) {
                log.info("同一事件已分配设备排除: eventId={}, 排除{}台, 剩余{}台",
                        event.getId(), before - available.size(), available.size());
            }
        }

        // 单台操作频率过滤；调用方未传入时从事件策略兜底加载
        OperationFrequencyConfig freq = resolveOperationFreq(event, operationFreq);
        if (freq != null) {
            available = applyCooldown(available, project.getId(), event.getId(), freq);
        }

        int targetCount = Math.min(count, available.size());
        List<DispatchDevicePool> picked;
        String rrKey = null;
        if (DeviceSelectionPolicy.ExtractMode.parse(extractMode) == DeviceSelectionPolicy.ExtractMode.ROUND_ROBIN) {
            // 真正的轮转：按设备 ID 升序，从上次选到的设备之后开始取，到末尾回绕
            rrKey = DeviceRoundRobinCursorRegistry.key(project.getId(), event.getId());
            picked = DeviceSelectionPolicy.selectRoundRobin(available, targetCount, roundRobinCursors.last(rrKey));
        } else {
            picked = DeviceSelectionPolicy.select(available, targetCount, extractMode, random());
        }
        List<String> deviceIds = picked.stream()
                .map(DispatchDevicePool::getDeviceId)
                .collect(Collectors.toList());
        if (rrKey != null && !deviceIds.isEmpty()) {
            roundRobinCursors.record(rrKey, deviceIds.get(deviceIds.size() - 1));
        }

        updateDeviceStatus(deviceIds, project.getId());
        if (freq != null && CollUtil.isNotEmpty(deviceIds)) {
            cooldownRegistry.record(deviceIds);
        }
        return deviceIds;
    }

    /**
     * 复用已完成任务的活跃设备（ACTIVE 但无 IN_EXECUTION 任务）补进候选。
     * RANDOM_DEVICE 模式（只走随机，不降级）与水位任务（保持「找的就是真空闲设备」）不复用。
     */
    private List<DispatchDevicePool> mergeReusableActiveDevices(List<DispatchDevicePool> available, DispatchProject project,
                                                                DispatchEvent event, String extractMode) {
        if (isRandomDeviceMode(extractMode) || EventTypeEnum.WATER_LEVEL == event.getTriggerType()) {
            return available;
        }
        List<DispatchDevicePool> completedActive = findDevicesWithCompletedTasks(project);
        if (CollUtil.isEmpty(completedActive)) {
            return available;
        }
        List<DispatchDevicePool> merged = DeviceSelectionPolicy.appendMissing(available, completedActive);
        log.info("复用已完成任务的活跃设备 {} 台, 现有可用共 {} 台", completedActive.size(), merged.size());
        return merged;
    }

    // ====================================================================== 共用的小步骤（查询 / 兜底配置）

    private List<DispatchJobTask> loadEventTasks(Long eventId) {
        return dispatchJobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>().eq(DispatchJobTask::getEventId, eventId));
    }

    private static Set<String> assignedDeviceIdsOf(List<DispatchJobTask> tasks) {
        return tasks.stream().map(t -> String.valueOf(t.getDeviceId())).collect(Collectors.toSet());
    }

    private static Set<String> assignedDeviceIpsOf(List<DispatchJobTask> tasks) {
        return tasks.stream().map(DispatchJobTask::getDeviceIp).filter(Objects::nonNull).collect(Collectors.toSet());
    }

    /** 调用方未传 operationFreq 时，从事件的 BEHAVIOR_STRATEGY 兜底读取（读不到仍为 null）。 */
    private OperationFrequencyConfig resolveOperationFreq(DispatchEvent event, OperationFrequencyConfig operationFreq) {
        if (operationFreq != null) {
            return operationFreq;
        }
        List<EventStrategy> strategies = eventStrategyRepository.getService().list(
                new LambdaQueryWrapper<EventStrategy>()
                        .eq(EventStrategy::getEventId, event.getId())
                        .eq(EventStrategy::getStrategyType, EventStrategyEnum.BEHAVIOR_STRATEGY));
        if (CollUtil.isNotEmpty(strategies)) {
            return BehaviorConfig.fromMap(strategies.get(0).getContent()).getOperationFrequency();
        }
        return null;
    }

    /** 频率冷却：先按 DB 里最近任务时间过滤，再按进程内冷却记录过滤；freq 为空 / 无间隔时原样返回。 */
    private List<DispatchDevicePool> applyCooldown(List<DispatchDevicePool> candidates, Long projectId, Long eventId,
                                                   OperationFrequencyConfig freq) {
        List<DispatchDevicePool> byDb = filterByOperationFrequency(candidates, projectId, eventId, freq);
        List<String> ids = byDb.stream().map(DispatchDevicePool::getDeviceId).collect(Collectors.toList());
        List<String> keptIds = cooldownRegistry.filterCoolingDown(ids, freq);
        return DeviceSelectionPolicy.retainDeviceIds(byDb, keptIds);
    }

    /**
     * 按风控「排除异常设备」配置处理 EXCEPTION 设备（配置口径见 {@link RiskPolicy#resolveExcludeException}，默认排除）：
     * <ul>
     *     <li>排除：从候选里剔除 EXCEPTION 设备；</li>
     *     <li>允许：把项目下「不忙」的 EXCEPTION 设备并入候选（作为普通候选，后续照常过滤）。</li>
     * </ul>
     * 读配置失败按默认（排除）处理。
     */
    private List<DispatchDevicePool> applyExceptionPolicy(DispatchEvent event, DispatchProject project,
                                                          List<DispatchDevicePool> available) {
        boolean excludeException = resolveExcludeException(event);

        if (!excludeException) {
            List<DispatchDevicePool> exceptionDevices = deviceBusyPolicy.excludeBusy(
                    dispatchDevicePoolRepository.getService().list(
                            new LambdaQueryWrapper<DispatchDevicePool>()
                                    .eq(DispatchDevicePool::getProjectId, project.getId())
                                    .eq(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.EXCEPTION)));
            if (!exceptionDevices.isEmpty()) {
                log.info("风控放行: eventId={}, excludeEnabled=false, 并入异常设备候选 {} 台",
                        event.getId(), exceptionDevices.size());
            }
            return DeviceSelectionPolicy.appendMissing(available, exceptionDevices);
        }
        List<DispatchDevicePool> filtered = DeviceSelectionPolicy.removeExceptionStatus(available);
        int removed = available.size() - filtered.size();
        if (removed > 0) {
            log.info("风控过滤: eventId={}, 移除异常设备 {} 台, 剩余 {} 台",
                    event.getId(), removed, filtered.size());
        }
        return filtered;
    }

    /** 读取事件风控「排除异常设备」配置（口径见 {@link RiskPolicy#resolveExcludeException}，读失败按默认排除）。 */
    private boolean resolveExcludeException(DispatchEvent event) {
        try {
            List<EventStrategy> riskStrategies = eventStrategyRepository.getService().list(
                    new LambdaQueryWrapper<EventStrategy>()
                            .eq(EventStrategy::getEventId, event.getId())
                            .eq(EventStrategy::getStrategyType, EventStrategyEnum.RISK_STRATEGY));
            return RiskPolicy.resolveExcludeException(
                    CollUtil.isNotEmpty(riskStrategies) ? riskStrategies.get(0).getContent() : null);
        } catch (Exception e) {
            log.warn("读取风控「排除异常设备」配置失败, 按默认排除处理, eventId={}", event.getId(), e);
            return RiskPolicy.DEFAULT_EXCLUDE_EXCEPTION;
        }
    }

    /** 事件结束时清理该事件的 ROUND_ROBIN 游标。 */
    public void clearRoundRobinCursor(Long eventId) {
        roundRobinCursors.clearEvent(eventId);
    }

    // ====================================================================== 候选池查询（只负责「查出谁可以参选」）

    /** 候选池：项目内非 DISABLED 设备，ACTIVE（无 IN_EXECUTION）优先，其次 IDLE。 */
    private List<DispatchDevicePool> findAvailableDevices(DispatchProject project) {
        return loadActiveThenIdleCandidates(project);
    }

    /** EVENT 路径候选池：与 {@link #findAvailableDevices} 同口径（现在查忙的参数类型已统一，两者等价）。 */
    private List<DispatchDevicePool> findAvailableDevicesForEvent(DispatchProject project) {
        return loadActiveThenIdleCandidates(project);
    }

    private List<DispatchDevicePool> loadActiveThenIdleCandidates(DispatchProject project) {
        List<DispatchDevicePool> poolDevices = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, project.getId())
                        .ne(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.DISABLED));
        if (CollUtil.isEmpty(poolDevices)) {
            return Collections.emptyList();
        }

        // 忙（任何项目/事件下有 IN_EXECUTION 任务）的设备，ACTIVE 与 IDLE 一视同仁地排除
        Set<String> busyIds = deviceBusyPolicy.findBusyDeviceIds(
                poolDevices.stream().map(DispatchDevicePool::getDeviceId).collect(Collectors.toList()));
        if (!busyIds.isEmpty()) {
            poolDevices = poolDevices.stream()
                    .filter(d -> d.getDeviceId() == null || !busyIds.contains(d.getDeviceId()))
                    .collect(Collectors.toList());
        }

        return DeviceSelectionPolicy.activeThenIdle(poolDevices, Collections.emptySet(), random());
    }

    /**
     * 查找状态为 ACTIVE 但所有任务已完成的设备（任务成功/失败/超时/取消），
     * 仅在空闲设备不足时作为后备使用
     */
    private List<DispatchDevicePool> findDevicesWithCompletedTasks(DispatchProject project) {
        // 查询项目下所有 ACTIVE 设备
        List<DispatchDevicePool> activeDevices = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, project.getId())
                        .eq(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.ACTIVE));
        if (CollUtil.isEmpty(activeDevices)) return Collections.emptyList();

        // 这些设备中仍忙（任何项目/事件下有 IN_EXECUTION 任务）的
        Set<String> executingDeviceIds = deviceBusyPolicy.findBusyDeviceIds(
                activeDevices.stream().map(DispatchDevicePool::getDeviceId).toList());

        // ACTIVE 且不在 IN_EXECUTION 中的设备可以复用
        // ★ 同 opNum 设备组内随机打散，避免稳定排序导致完成快的设备反复入选
        return DeviceSelectionPolicy.sortByOperationNumWithShuffle(
                activeDevices.stream()
                        .filter(d -> !executingDeviceIds.contains(d.getDeviceId()))
                        .collect(Collectors.toList()), random());
    }

    /**
     * RANDOM_DEVICE 模式：按事件类型分支选候选池。
     * <ul>
     *   <li>WATER_LEVEL 任务 → 仅 IDLE/QUEUE/EXCEPTION 等非 ACTIVE 非 DISABLED 设备且无 IN_EXECUTION（水位入场语义）</li>
     *   <li>EVENT 事件 → ACTIVE（无 IN_EXECUTION，可复用）+ IDLE，按 operationNum 升序，见 {@link #findAvailableDevicesForEvent}</li>
     *   <li>其它类型（话题/内容策略） → 走 {@link #findAvailableDevices}</li>
     * </ul>
     * EVENT 路径不做水位补人兜底（水位入场由 {@code WaterLevelTaskManager} 周期任务独立维护）。
     */
    private List<DispatchDevicePool> findAvailableDevicesPrioritizingWaterLevel(DispatchProject project, DispatchEvent event) {
        if (EventTypeEnum.WATER_LEVEL == event.getTriggerType()) {
            return findWaterLevelCandidates(project);
        }
        if (EventTypeEnum.EVENT != event.getTriggerType()) {
            return findAvailableDevices(project);
        }
        return findAvailableDevicesForEvent(project);
    }

    /**
     * 水位入场候选：过滤掉 ACTIVE 与 DISABLED；同时排除「有 IN_EXECUTION 任务」的设备，
     * 防止上一轮水位任务还在执行时下一轮又选到同一台设备（并发下状态可能仍为 IDLE 而任务 IN_EXECUTION）。
     */
    private List<DispatchDevicePool> findWaterLevelCandidates(DispatchProject project) {
        List<DispatchDevicePool> poolDevices = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, project.getId())
                        .ne(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.ACTIVE)
                        .ne(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.DISABLED));
        if (CollUtil.isEmpty(poolDevices)) {
            return Collections.emptyList();
        }
        Set<String> executingDeviceIds = deviceBusyPolicy.findBusyDeviceIds(
                poolDevices.stream().map(DispatchDevicePool::getDeviceId).collect(Collectors.toList()));
        return DeviceSelectionPolicy.sortByOperationNumWithShuffle(
                poolDevices.stream()
                        .filter(d -> !executingDeviceIds.contains(d.getDeviceId()))
                        .collect(Collectors.toList()), random());
    }

    // ====================================================================== 冷却过滤（DB 部分）

    /**
     * 按单台操作频率过滤：剔除在冷却间隔内已有任务的设备。
     * 直接按 deviceId 查所有任务（不限定 eventId/projectId，跨事件也生效），
     * 优先以 finishTime 作为冷却起点，兜底使用 triggerTime；冷却秒数与比较见 {@link DeviceSelectionPolicy#filterByCooldown}。
     */
    private List<DispatchDevicePool> filterByOperationFrequency(List<DispatchDevicePool> candidates, Long projectId, Long eventId, OperationFrequencyConfig freq) {
        if (freq == null || freq.getMinIntervalSeconds() == null || candidates.isEmpty()) return candidates;

        List<String> deviceIdStrs = candidates.stream()
                .map(DispatchDevicePool::getDeviceId)
                .toList();
        List<Long> deviceIdLongs = toLongIds(deviceIdStrs);
        if (deviceIdLongs.isEmpty()) return candidates;

        LocalDateTime cutoff = LocalDateTime.now().minusSeconds(DeviceSelectionPolicy.cooldownLookbackSeconds(freq));
        Map<String, LocalDateTime> lastTimeByDevice = loadLastActivityTimes(deviceIdStrs, deviceIdLongs, cutoff);

        List<DispatchDevicePool> filtered = DeviceSelectionPolicy.filterByCooldown(
                candidates, lastTimeByDevice, LocalDateTime.now(), freq);

        if (filtered.size() < candidates.size()) {
            log.info("单台操作频率过滤: 候选{}台, 剔除{}台, 剩余{}台, frequency={}",
                    candidates.size(), candidates.size() - filtered.size(), filtered.size(), freq.getType());
        }
        return filtered;
    }

    private static List<Long> toLongIds(Collection<String> ids) {
        return ids.stream()
                .map(id -> { try { return Long.valueOf(id); } catch (NumberFormatException e) { return null; } })
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    /** deviceId -> 最近一次任务的结束时间；没有结束时间的（IN_EXECUTION 等）用触发时间兜底。 */
    private Map<String, LocalDateTime> loadLastActivityTimes(List<String> deviceIdStrs, List<Long> deviceIdLongs, LocalDateTime cutoff) {
        Map<String, LocalDateTime> lastTimeByDevice = new HashMap<>();
        // 1. 优先以 finishTime 为准（任务完成时间即冷却期起点）
        for (DispatchJobTask t : dispatchJobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .in(DispatchJobTask::getDeviceId, deviceIdLongs)
                        .isNotNull(DispatchJobTask::getFinishTime)
                        .gt(DispatchJobTask::getFinishTime, cutoff)
                        .orderByDesc(DispatchJobTask::getFinishTime))) {
            lastTimeByDevice.putIfAbsent(String.valueOf(t.getDeviceId()), t.getFinishTime());
        }

        // 2. 无 finishTime 的设备按 triggerTime 兜底
        Set<String> remaining = deviceIdStrs.stream()
                .filter(id -> !lastTimeByDevice.containsKey(id))
                .collect(Collectors.toSet());
        if (!remaining.isEmpty()) {
            List<Long> remainingLongs = toLongIds(remaining);
            if (!remainingLongs.isEmpty()) {
                for (DispatchJobTask t : dispatchJobTaskRepository.getService().list(
                        new LambdaQueryWrapper<DispatchJobTask>()
                                .in(DispatchJobTask::getDeviceId, remainingLongs)
                                .gt(DispatchJobTask::getTriggerTime, cutoff)
                                .orderByDesc(DispatchJobTask::getTriggerTime))) {
                    lastTimeByDevice.putIfAbsent(String.valueOf(t.getDeviceId()), t.getTriggerTime());
                }
            }
        }
        return lastTimeByDevice;
    }

    // ====================================================================== 状态写回

    /**
     * 标记设备为活动中
     */
    @Transactional
    public void markDevicesActive(List<String> deviceIds, Long projectId) {
        updateDeviceStatus(deviceIds, projectId);
    }

    /**
     * 选中的设备置 ACTIVE（走 {@link DeviceStatusService}：允许 EXCEPTION → ACTIVE，DISABLED 保持不动；
     * 一次 SQL 批量更新并推送设备池变更事件）。
     */
    private void updateDeviceStatus(List<String> deviceIds, Long projectId) {
        if (CollUtil.isEmpty(deviceIds)) return;
        deviceStatusService.markActiveIncludingException(projectId, deviceIds);
    }

    /**
     * 设备任务完成后释放回池：状态恢复为空闲
     * 注：长时停留事件不释放设备，由调用方 EventExecutionService 判断；
     *     operation_num 在 SyncTaskStatusListen 任务完成时统一增加，此处不再重复
     */
    @Transactional
    public void releaseDevices(List<String> deviceIds, Long projectId) {
        if (CollUtil.isEmpty(deviceIds)) return;
        // 一次 SQL 批量释放；DISABLED 设备保持 DISABLED（原先逐台 getOne + updateById 会把 DISABLED 也改回 IDLE）
        deviceStatusService.releaseToIdle(projectId, deviceIds);
        log.info("设备释放回池完成, count={}, projectId={}", deviceIds.size(), projectId);
    }
}
