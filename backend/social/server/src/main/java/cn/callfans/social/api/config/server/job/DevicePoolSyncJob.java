package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.server.impl.dispatch.DeviceStatusService;
import cn.callfans.mobile.api.entities.MobileDevice;
import cn.callfans.mobile.api.service.device.IMobileDeviceService;
import cn.callfans.social.api.config.api.entities.Account;
import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.enums.RiskLevel;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@Slf4j
public class DevicePoolSyncJob {

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private DeviceStatusService deviceStatusService;

    @Resource
    private AccountRepository accountRepository;

    @Resource
    private IMobileDeviceService mobileDeviceService;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private cn.callfans.social.api.config.server.impl.dispatch.DeviceDisableCacheService deviceDisableCacheService;

    @Scheduled(cron = "0/30 * * * * ?")
    public void syncDisabledStatus() {

        List<DispatchProject> dispatchProjects = dispatchProjectRepository.getService().list(new LambdaQueryWrapper<DispatchProject>().eq(DispatchProject::getProjectStatus, ProjectStatusEnum.EXECUTING));
        if (CollUtil.isEmpty(dispatchProjects)) {
            return;
        }
        List<String> projectIds = dispatchProjects.stream().map(DispatchProject::getId).map(String::valueOf).toList();
        List<DispatchDevicePool> allPools = dispatchDevicePoolRepository.getService().list(new LambdaQueryWrapper<DispatchDevicePool>().in(DispatchDevicePool::getProjectId, projectIds));
        if (CollUtil.isEmpty(allPools)) {
            return;
        }

        Set<String> accountDisabledIds = syncDisabledAccounts(allPools, projectIds);
        syncLockedDevices(allPools, projectIds, accountDisabledIds);
    }

    private Set<String> syncDisabledAccounts(List<DispatchDevicePool> allPools, List<String> projectIds) {
        Set<String> poolAccountIds = allPools.stream()
                .map(DispatchDevicePool::getAccountId)
                .filter(StrUtil::isNotBlank)
                .collect(Collectors.toSet());
        if (CollUtil.isEmpty(poolAccountIds)) {
            return new java.util.HashSet<>();
        }

        List<Long> accountIdLongs = poolAccountIds.stream()
                .map(id -> {
                    try {
                        return Long.parseLong(id);
                    } catch (NumberFormatException e) {
                        return null;
                    }
                })
                .filter(Objects::nonNull)
                .toList();
        if (CollUtil.isEmpty(accountIdLongs)) {
            return new java.util.HashSet<>();
        }

        // 查询当前被禁用/风控的账号
        List<Account> disabledAccounts = accountRepository.getService().list(
                new LambdaQueryWrapper<Account>()
                        .in(Account::getId, accountIdLongs)
                        .and(w -> w.eq(Account::getIsLock, true)
                                .or()
                                .eq(Account::getRiskLevel, RiskLevel.DISABLE.name())));

        Set<String> disabledAccountIds = CollUtil.isNotEmpty(disabledAccounts)
                ? disabledAccounts.stream().map(a -> String.valueOf(a.getId())).collect(Collectors.toSet())
                : new java.util.HashSet<>();

        // 同步禁用：账号已锁定/风控 → 设备池 DISABLED
        if (CollUtil.isNotEmpty(disabledAccountIds)) {
            deviceStatusService.disable(
                    DeviceStatusService.Scope.accounts(disabledAccountIds, projectIds), "accountSync");
            log.info("账号禁用同步设备池完成, accountIds={}", disabledAccountIds);
        }

        // 同步解除禁用：设备池中 DISABLED 的账号已不再锁定/风控，按失败次数决定恢复为 IDLE 或 EXCEPTION
        // ★ 同时排除"人工调度禁用"的设备，避免 SyncJob 误恢复人工禁用
        LambdaQueryWrapper<DispatchDevicePool> unblockQuery = new LambdaQueryWrapper<DispatchDevicePool>()
                .in(DispatchDevicePool::getAccountId, accountIdLongs)
                .eq(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.DISABLED);
        if (CollUtil.isNotEmpty(disabledAccountIds)) {
            unblockQuery.notIn(DispatchDevicePool::getAccountId, disabledAccountIds);
        }
        // 排除人工调度禁用的设备（项目级 + 全局）
        Set<String> manualDisabledIds = new java.util.HashSet<>();
        manualDisabledIds.addAll(deviceDisableCacheService.getGlobalDisabledDeviceIds());
        for (String pid : projectIds) {
            try {
                manualDisabledIds.addAll(deviceDisableCacheService.getManualDisabledDeviceIds(Long.parseLong(pid)));
            } catch (NumberFormatException ignored) {
            }
        }
        if (CollUtil.isNotEmpty(manualDisabledIds)) {
            unblockQuery.notIn(DispatchDevicePool::getDeviceId, manualDisabledIds);
        }
        List<DispatchDevicePool> toUnblock = dispatchDevicePoolRepository.getService().list(unblockQuery);
        if (CollUtil.isNotEmpty(toUnblock)) {
            List<Long> toException = new java.util.ArrayList<>();
            List<Long> toIdle = new java.util.ArrayList<>();
            for (DispatchDevicePool pool : toUnblock) {
                long failCount = countDeviceFailures(pool.getDeviceId(), pool.getProjectId());
                (DeviceStatusService.targetByFailCount(failCount) == ProjectAccountStatusEnum.EXCEPTION ? toException : toIdle)
                        .add(pool.getId());
            }
            // 解除禁用：只作用于仍是 DISABLED 的行，按失败次数分两条 SQL 恢复为 EXCEPTION / IDLE
            deviceStatusService.enable(DeviceStatusService.Scope.poolRows(toException), ProjectAccountStatusEnum.EXCEPTION, "accountSync");
            deviceStatusService.enable(DeviceStatusService.Scope.poolRows(toIdle), ProjectAccountStatusEnum.IDLE, "accountSync");
            log.info("账号解除禁用同步设备池完成, 数量={}", toUnblock.size());
        }

        return disabledAccountIds;
    }

    private void syncLockedDevices(List<DispatchDevicePool> allPools, List<String> projectIds, Set<String> accountDisabledIds) {
        Set<String> poolDeviceIds = allPools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (CollUtil.isEmpty(poolDeviceIds)) {
            return;
        }

        List<Long> deviceIdLongs = poolDeviceIds.stream()
                .map(id -> {
                    try {
                        return Long.parseLong(id);
                    } catch (NumberFormatException e) {
                        return null;
                    }
                })
                .filter(Objects::nonNull)
                .toList();
        if (CollUtil.isEmpty(deviceIdLongs)) {
            return;
        }

        List<MobileDevice> lockedDevices = mobileDeviceService.list(
                new LambdaQueryWrapper<MobileDevice>()
                        .in(MobileDevice::getId, deviceIdLongs)
                        .eq(MobileDevice::getIsLock, true));

        Set<String> lockedDeviceIds = CollUtil.isNotEmpty(lockedDevices)
                ? lockedDevices.stream().map(d -> String.valueOf(d.getId())).collect(Collectors.toSet())
                : new java.util.HashSet<>();

        // 同步禁用：设备锁定 → 设备池 DISABLED
        if (CollUtil.isNotEmpty(lockedDeviceIds)) {
            deviceStatusService.disable(
                    DeviceStatusService.Scope.devicesInProjects(lockedDeviceIds, projectIds), "deviceLockSync");
            log.info("设备锁定同步设备池完成, deviceIds={}", lockedDeviceIds);
        }

        // 同步解除禁用：设备池中 DISABLED 的设备已不再锁定 → IDLE（排除因账号维度被禁用的）
        // ★ 同时排除"人工调度禁用"的设备（Redis Set 标记），避免 SyncJob 误恢复人工禁用
        LambdaQueryWrapper<DispatchDevicePool> unblockQuery = new LambdaQueryWrapper<DispatchDevicePool>()
                .in(DispatchDevicePool::getDeviceId, poolDeviceIds)
                .eq(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.DISABLED);
        if (CollUtil.isNotEmpty(lockedDeviceIds)) {
            unblockQuery.notIn(DispatchDevicePool::getDeviceId, lockedDeviceIds);
        }
        if (CollUtil.isNotEmpty(accountDisabledIds)) {
            unblockQuery.notIn(DispatchDevicePool::getAccountId, accountDisabledIds);
        }
        // 排除人工调度禁用的设备（这些设备应由用户手动"取消禁用"恢复，SyncJob 不自动恢复）
        // 遍历所有执行中项目聚合项目级禁用 ID，并合并全局禁用 ID（全局禁用跨项目不可恢复）
        Set<String> manualDisabledIds = new java.util.HashSet<>();
        manualDisabledIds.addAll(deviceDisableCacheService.getGlobalDisabledDeviceIds());
        for (String pid : projectIds) {
            try {
                manualDisabledIds.addAll(deviceDisableCacheService.getManualDisabledDeviceIds(Long.parseLong(pid)));
            } catch (NumberFormatException ignored) {
            }
        }
        if (CollUtil.isNotEmpty(manualDisabledIds)) {
            unblockQuery.notIn(DispatchDevicePool::getDeviceId, manualDisabledIds);
        }
        List<DispatchDevicePool> toUnblock = dispatchDevicePoolRepository.getService().list(unblockQuery);
        if (CollUtil.isNotEmpty(toUnblock)) {
            deviceStatusService.enable(
                    DeviceStatusService.Scope.poolRows(toUnblock.stream().map(DispatchDevicePool::getId).toList()),
                    ProjectAccountStatusEnum.IDLE, "deviceLockSync");
            log.info("设备解除锁定同步设备池完成, 数量={}", toUnblock.size());
        }
    }

    private long countDeviceFailures(String deviceId, Long projectId) {
        return dispatchJobTaskRepository.getService().count(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, projectId)
                        .eq(DispatchJobTask::getDeviceId, Long.valueOf(deviceId))
                        .and(w -> w.eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.FAIL)
                                .or().eq(DispatchJobTask::getTaskStatus, TaskStatusEnum.TIMEOUT)));
    }
}
