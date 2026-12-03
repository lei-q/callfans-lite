package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.dto.dispatch.DeviceDisableDTO;
import cn.callfans.social.api.config.api.dto.dispatch.DeviceDisableResult;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.event.DispatchEventChangedEvent;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 设备池命令服务（调度禁用/启用）。
 * <p>
 * 提供人工"调度禁用"和"取消禁用"能力：
 * <ul>
 *   <li>禁用：accountStatus=DISABLED + Redis Set 标记人工禁用来源；</li>
 *   <li>启用：仅取消人工禁用的设备（accountStatus=IDLE + SREM），风控/物理锁定禁用不受影响；</li>
 *   <li>在途任务：不主动取消，新任务不再分配（.ne(DISABLED) 已排除），终态时由
 *       SyncTaskStatusListen 判断 Redis Set 保持 DISABLED。</li>
 * </ul>
 * <p>
 * 阿里巴巴规范：单一职责（只做禁用/启用命令）；事务边界；catch 必须有日志；方法 ≤ 50 行。
 *
 * @author lay
 * @since 2026-09-09
 */
@Slf4j
@Service
@DS(DB.CS)
public class DevicePoolCommandService {

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private DeviceStatusService deviceStatusService;

    @Resource
    private DeviceDisableCacheService deviceDisableCacheService;

    @Resource
    private ApplicationEventPublisher eventPublisher;

    /**
     * 人工调度禁用（批量）。
     * <p>
     * 两种作用域：
     * <ul>
     *   <li>{@code projectId != null}：仅在该项目禁用，写项目级 Redis Set + 该项目池行 DISABLED；</li>
     *   <li>{@code projectId == null}：全局禁用，写全局 Redis Set + 扇出该设备所有项目池行 DISABLED，
     *       之后新加入任何项目也默认 DISABLED（入池入口检查全局 Set）。</li>
     * </ul>
     * 在途任务不主动取消（自然完成），新任务不再分配。
     *
     * @param dto      禁用请求（projectId 可空 + deviceIds + reason）
     * @param operator 操作人 userId
     * @return 操作结果（成功数量 + 失败设备列表）
     */
    @Transactional
    public DeviceDisableResult manualDisable(DeviceDisableDTO dto, String operator) {
        if (dto == null || CollUtil.isEmpty(dto.getDeviceIds())) {
            log.warn("manualDisable 参数非法, dto={}", dto);
            return new DeviceDisableResult(0, dto == null ? null : dto.getDeviceIds());
        }
        Set<String> deviceIds = new HashSet<>(dto.getDeviceIds());
        if (dto.getProjectId() == null) {
            return disableGlobally(deviceIds, dto.getReason(), operator);
        }
        return disableInProject(dto.getProjectId(), deviceIds, dto.getReason(), operator);
    }

    /**
     * 项目级禁用：仅作用于指定项目池行。
     */
    private DeviceDisableResult disableInProject(Long projectId, Set<String> requestIds, String reason, String operator) {
        // 1. 查项目设备池中存在的设备（只禁用池内设备）
        List<DispatchDevicePool> pools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, projectId)
                        .in(DispatchDevicePool::getDeviceId, requestIds));
        Set<String> existingIds = pools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .collect(Collectors.toSet());

        // 2. 失败设备 = 请求中但不在池内的设备
        List<String> failed = new ArrayList<>();
        for (String id : requestIds) {
            if (!existingIds.contains(id)) {
                failed.add(id);
            }
        }

        // 3. 批量设置 DISABLED（不区分原状态，统一置为 DISABLED）
        if (CollUtil.isNotEmpty(existingIds)) {
            deviceStatusService.disable(DeviceStatusService.Scope.devices(projectId, existingIds), "manualDisable");
            log.info("人工调度禁用 DB 更新完成, projectId={}, count={}, operator={}, reason={}",
                    projectId, existingIds.size(), operator, reason);
        }

        // 4. 写入项目级 Redis Set 标记人工禁用来源
        deviceDisableCacheService.markManualDisabledBatch(projectId, existingIds);

        // 5. WS 广播刷新设备池
        eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(projectId), null));

        return new DeviceDisableResult(existingIds.size(), failed);
    }

    /**
     * 全局禁用：跨所有项目。写全局 Set（事实源）+ 扇出全部项目池行置 DISABLED。
     * <p>
     * 设备即使当前不在任何项目池，也会写入全局标记；后续被加入项目时由入池入口置 DISABLED。
     */
    private DeviceDisableResult disableGlobally(Set<String> deviceIds, String reason, String operator) {
        // 1. 全局标记（事实源）
        deviceDisableCacheService.markGlobalDisabledBatch(deviceIds);

        // 2. 扇出：该批设备在所有项目的池行统一置 DISABLED
        List<DispatchDevicePool> affectedPools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .in(DispatchDevicePool::getDeviceId, deviceIds)
                        .select(DispatchDevicePool::getProjectId, DispatchDevicePool::getDeviceId));
        if (CollUtil.isNotEmpty(affectedPools)) {
            deviceStatusService.disable(DeviceStatusService.Scope.devicesInAllProjects(deviceIds), "manualDisableGlobal");
            broadcastProjects(affectedPools);
        }
        log.info("全局人工调度禁用完成, count={}, affectedPoolRows={}, operator={}, reason={}",
                deviceIds.size(), affectedPools.size(), operator, reason);
        return new DeviceDisableResult(deviceIds.size(), new ArrayList<>());
    }

    /**
     * 取消调度禁用（批量）。
     * <p>
     * 两种作用域：
     * <ul>
     *   <li>{@code projectId != null}：仅取消该项目的人工禁用，池行恢复 IDLE；</li>
     *   <li>{@code projectId == null}：全局启用，移除全局标记并把各项目池行恢复 IDLE；
     *       若某设备在某项目仍有"项目级禁用"标记，则该项目池行保持 DISABLED 不放开。</li>
     * </ul>
     * 风控禁用和设备物理锁定（isLock=true）不受影响。
     *
     * @param dto      启用请求（projectId 可空）
     * @param operator 操作人 userId
     * @return 操作结果
     */
    @Transactional
    public DeviceDisableResult manualEnable(DeviceDisableDTO dto, String operator) {
        if (dto == null || CollUtil.isEmpty(dto.getDeviceIds())) {
            log.warn("manualEnable 参数非法, dto={}", dto);
            return new DeviceDisableResult(0, dto == null ? null : dto.getDeviceIds());
        }
        Set<String> deviceIds = new HashSet<>(dto.getDeviceIds());
        if (dto.getProjectId() == null) {
            return enableGlobally(deviceIds, operator);
        }
        return enableInProject(dto.getProjectId(), deviceIds, operator);
    }

    /**
     * 项目级启用：仅恢复指定项目中 DISABLED 的人工禁用设备为 IDLE。
     * <p>
     * 全局禁用的设备不在此方法处理范围——需通过不带 projectId 的全局启用才能恢复，
     * 避免项目级启用穿透全局禁用。
     */
    private DeviceDisableResult enableInProject(Long projectId, Set<String> requestIds, String operator) {
        // 1. 查询 DISABLED 状态的池内设备
        List<DispatchDevicePool> disabledPools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, projectId)
                        .in(DispatchDevicePool::getDeviceId, requestIds)
                        .eq(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.DISABLED));
        Set<String> disabledIds = disabledPools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .collect(Collectors.toSet());

        // 2. 失败设备 = 请求中但不在池内、非 DISABLED、或被全局禁用的设备
        List<String> failed = new ArrayList<>();
        for (String id : requestIds) {
            if (!disabledIds.contains(id)) {
                failed.add(id);
            }
        }

        // ★ 过滤掉全局禁用的设备：项目级启用不能穿透全局禁用，需走全局启用（不传 projectId）
        Set<String> globalDisabledIds = new HashSet<>();
        for (String id : disabledIds) {
            if (deviceDisableCacheService.isGlobalDisabled(id)) {
                globalDisabledIds.add(id);
            }
        }
        if (CollUtil.isNotEmpty(globalDisabledIds)) {
            log.warn("项目级启用跳过全局禁用设备, projectId={}, deviceIds={}", projectId, globalDisabledIds);
            disabledIds.removeAll(globalDisabledIds);
            failed.addAll(globalDisabledIds);
        }

        if (CollUtil.isEmpty(disabledIds)) {
            log.info("manualEnable 无可操作的禁用设备, projectId={}", projectId);
            return new DeviceDisableResult(0, failed);
        }

        // 3. 从项目级 Redis Set 移除人工禁用标记（即使是风控禁用，SREM 也无副作用）
        deviceDisableCacheService.unmarkManualDisabledBatch(projectId, disabledIds);

        // 4. 恢复为 IDLE（安全恢复，不恢复 ACTIVE 避免误拉入直播间）
        deviceStatusService.enable(DeviceStatusService.Scope.devices(projectId, disabledIds),
                ProjectAccountStatusEnum.IDLE, "manualEnable");
        log.info("取消调度禁用完成, projectId={}, count={}, operator={}",
                projectId, disabledIds.size(), operator);

        // 5. WS 广播刷新
        eventPublisher.publishEvent(new DispatchEventChangedEvent(String.valueOf(projectId), null));

        return new DeviceDisableResult(disabledIds.size(), failed);
    }

    /**
     * 全局启用：移除全局标记 + 各项目 DISABLED 池行恢复 IDLE。
     * <p>
     * 仍被"项目级禁用"的（项目,设备）保持 DISABLED，避免全局启用把单项目禁用也放开。
     */
    private DeviceDisableResult enableGlobally(Set<String> deviceIds, String operator) {
        // 1. 查这些设备当前所有 DISABLED 池行
        List<DispatchDevicePool> disabledPools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .in(DispatchDevicePool::getDeviceId, deviceIds)
                        .eq(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.DISABLED));

        // 2. 分区：仍有项目级禁用标记的保持 DISABLED，其余恢复 IDLE
        List<Long> restorePoolIds = new ArrayList<>();
        int keptCount = 0;
        for (DispatchDevicePool pool : disabledPools) {
            if (deviceDisableCacheService.isManualDisabled(pool.getProjectId(), pool.getDeviceId())) {
                keptCount++;
            } else {
                restorePoolIds.add(pool.getId());
            }
        }
        if (CollUtil.isNotEmpty(restorePoolIds)) {
            deviceStatusService.enable(DeviceStatusService.Scope.poolRows(restorePoolIds),
                    ProjectAccountStatusEnum.IDLE, "manualEnableGlobal");
        }

        // 3. 移除全局标记
        deviceDisableCacheService.unmarkGlobalDisabledBatch(deviceIds);

        // 4. WS 广播所有受影响项目
        broadcastProjects(disabledPools);
        log.info("全局取消调度禁用完成, count={}, restoreRows={}, keepProjectDisabledRows={}, operator={}",
                deviceIds.size(), restorePoolIds.size(), keptCount, operator);
        return new DeviceDisableResult(deviceIds.size(), new ArrayList<>());
    }

    /**
     * 按池行聚合去重 projectId，逐项目发布设备池变更事件（驱动各项目页面 WS 刷新）。
     */
    private void broadcastProjects(List<DispatchDevicePool> pools) {
        if (CollUtil.isEmpty(pools)) {
            return;
        }
        pools.stream()
                .map(DispatchDevicePool::getProjectId)
                .filter(java.util.Objects::nonNull)
                .distinct()
                .forEach(pid -> eventPublisher.publishEvent(
                        new DispatchEventChangedEvent(String.valueOf(pid), null)));
    }
}
