package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.DynamicFormRepository;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 水位相关的公共口径收口（原先在 WaterLevelTaskManager / EventExecutionService /
 * LiveRoomViewerMonitorJobHandler 各复制一份）。
 *
 * <p>仅依赖 Repository，不依赖 EventExecutionService / WaterLevelTaskManager，避免循环依赖。
 *
 * <p>仍保持独立、<b>未合并</b>的相近实现（口径不同）：
 * {@code ContentScheduleService.pickActiveIdleDevicesNoStatus}（按「本事件下最新任务状态」判定 ACTIVE 空闲，
 * 且含 IDLE / EXCEPTION 三档）、{@code ClueConvertDispatchJob}（按 operationNum 排序、含 EXCEPTION）。
 */
@Slf4j
@Component
public class WaterLevelPolicy {

    @Resource
    private DispatchJobTaskRepository jobTaskRepository;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private DeviceBusyPolicy deviceBusyPolicy;

    @Resource
    private DynamicFormRepository dynamicFormRepository;

    /**
     * 水位入场硬上限 = min(peak, 当前水位)：peak 为空 / ≤0 / ≥ 水位时取水位本身。
     */
    public static int upperBound(int waterLevel, Integer peak) {
        int upperBound = waterLevel;
        if (peak != null && peak > 0 && peak < upperBound) {
            upperBound = peak;
        }
        return upperBound;
    }

    /**
     * peak 是否是「真正的硬上限」（0 &lt; peak &lt; 水位）。
     * 达到上限时：true → 命中 peak（抛/回「已达水位峰值」）；false → 仅是达到目标水位线。
     */
    public static boolean isPeakRealCap(Integer peak, int waterLevel) {
        return peak != null && peak > 0 && peak < waterLevel;
    }

    /** 入场/离场任务计入「进入」判定的状态集合（失败/超时/取消不计）。 */
    private static final List<TaskStatusEnum> ENTRY_LIVE_STATUSES = List.of(
            TaskStatusEnum.SUCCESS, TaskStatusEnum.IN_EXECUTION,
            TaskStatusEnum.BE_EXECUTED, TaskStatusEnum.IN_QUEUE);

    /**
     * 统计"当前仍在水位中的设备数"（R23：与 {@link #countEntryDevices} 同口径，唯一实现）。
     * 保留旧方法名以兼容调用方（EventExecutionService / WaterLevelTaskManager / SyncTaskStatusListen 注释）。
     */
    public long countWaterLevelEntryTasks(Long projectId) {
        return countEntryDevices(projectId);
    }

    /**
     * 项目内「已进入直播间」的设备集合（唯一口径，R10/R23）：
     * <ul>
     *   <li>设备「最近一条」入场（SW，非 CANCEL）任务状态 ∈ SUCCESS / IN_EXECUTION / BE_EXECUTED / IN_QUEUE；</li>
     *   <li>且其后没有离场（LC）任务处于 SUCCESS / IN_EXECUTION / BE_EXECUTED / IN_QUEUE
     *       （正在跑离场脚本的设备不计进入；离场后再次入场的设备会被重新计入）；</li>
     *   <li>FAIL / TIMEOUT 的入场任务不占槽位；CANCEL 任务忽略；</li>
     *   <li>评论 / 在线搜索任务占用的设备本身已入场，不额外计入；</li>
     *   <li>先后以任务触发时间（triggerTime）比较，时间缺失或相同时以主键 id 比较。</li>
     * </ul>
     */
    public Set<Long> findEntryDeviceIds(Long projectId) {
        if (projectId == null) {
            return Set.of();
        }
        try {
            List<DispatchJobTask> tasks = jobTaskRepository.getService().list(
                    new LambdaQueryWrapper<DispatchJobTask>()
                            .eq(DispatchJobTask::getProjectId, projectId)
                            .in(DispatchJobTask::getProgramCategory, MobileTaskCategory.SW, MobileTaskCategory.LC)
                            .isNotNull(DispatchJobTask::getDeviceId));
            if (CollUtil.isEmpty(tasks)) {
                return Set.of();
            }
            java.util.Map<Long, DispatchJobTask> latestSw = new java.util.HashMap<>();
            for (DispatchJobTask t : tasks) {
                if (t.getDeviceId() == null || t.getTaskStatus() == TaskStatusEnum.CANCEL
                        || t.getProgramCategory() != MobileTaskCategory.SW) {
                    continue;
                }
                latestSw.merge(t.getDeviceId(), t, (x, y) -> isAfter(y, x) ? y : x);
            }
            java.util.Set<Long> entered = new java.util.HashSet<>();
            for (java.util.Map.Entry<Long, DispatchJobTask> e : latestSw.entrySet()) {
                if (ENTRY_LIVE_STATUSES.contains(e.getValue().getTaskStatus())) {
                    entered.add(e.getKey());
                }
            }
            for (DispatchJobTask t : tasks) {
                if (t.getProgramCategory() != MobileTaskCategory.LC || !entered.contains(t.getDeviceId())
                        || !ENTRY_LIVE_STATUSES.contains(t.getTaskStatus())) {
                    continue;
                }
                if (isAfter(t, latestSw.get(t.getDeviceId()))) {
                    entered.remove(t.getDeviceId());
                }
            }
            return entered;
        } catch (Exception e) {
            log.error("findEntryDeviceIds 异常, projectId={}", projectId, e);
            return Set.of();
        }
    }

    /** 项目内已进入直播间的设备数（唯一口径，见 {@link #findEntryDeviceIds}）。 */
    public int countEntryDevices(Long projectId) {
        return findEntryDeviceIds(projectId).size();
    }

    /** a 是否晚于 b：先比触发时间，缺失或相同再比 id。 */
    private static boolean isAfter(DispatchJobTask a, DispatchJobTask b) {
        if (a.getTriggerTime() != null && b.getTriggerTime() != null) {
            int c = a.getTriggerTime().compareTo(b.getTriggerTime());
            if (c != 0) {
                return c > 0;
            }
        }
        long ia = a.getId() == null ? 0L : a.getId();
        long ib = b.getId() == null ? 0L : b.getId();
        return ia > ib;
    }

    /** 项目应用下第一个 SW 类型表单；project / appId 为空或无 SW 表单返回 null */
    public DynamicForm findSwForm(DispatchProject project) {
        if (project == null || project.getAppId() == null) return null;
        List<DynamicForm> forms = dynamicFormRepository.getService().list(
                new LambdaQueryWrapper<DynamicForm>()
                        .eq(DynamicForm::getApplicationManagementId, project.getAppId()));
        if (CollUtil.isEmpty(forms)) return null;
        return forms.stream()
                .filter(f -> MobileTaskCategory.SW.equals(f.getProgramCategory()))
                .findFirst().orElse(null);
    }

    /**
     * 取项目下 SW 类型脚本 ID 作为水位入场的 programId；缺 SW 脚本时返回 null，
     * 调用方按"跳过水位补人"处理。
     */
    public String findWaterLevelProgramId(DispatchProject project) {
        DynamicForm swForm = findSwForm(project);
        return swForm != null ? String.valueOf(swForm.getId()) : null;
    }

    /**
     * 水位兜底选设备：当 IDLE/EXCEPTION 都为空时，从 ACTIVE 池里挑「无 IN_EXECUTION 任务」的设备。
     * <p>
     * 设备池 ACTIVE ≠ 真在跑（水位入场 SUCCESS 后池维持 ACTIVE；FAIL/TIMEOUT 后池漏回 IDLE；
     * 历史 RC/EVENT 任务终态后池状态漏改），所以用"该设备在任何项目/事件下是否真有 IN_EXECUTION DispatchJobTask"判定占用。
     *
     * @return 可复用的 ACTIVE 设备；空集合表示无可用
     */
    public List<DispatchDevicePool> findActiveReusableDevices(Long projectId) {
        if (projectId == null) {
            return List.of();
        }
        try {
            List<DispatchDevicePool> activePools = dispatchDevicePoolRepository.getService().list(
                    new LambdaQueryWrapper<DispatchDevicePool>()
                            .eq(DispatchDevicePool::getProjectId, projectId)
                            .eq(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.ACTIVE));
            if (CollUtil.isEmpty(activePools)) {
                return List.of();
            }
            // 忙 = 任何项目/事件下有 IN_EXECUTION 任务（统一入口 DeviceBusyPolicy）
            Set<String> inExecDeviceIds = deviceBusyPolicy.findBusyDeviceIds(
                    activePools.stream().map(DispatchDevicePool::getDeviceId)
                            .filter(StrUtil::isNotBlank).collect(Collectors.toList()));
            return activePools.stream()
                    .filter(p -> p.getDeviceId() != null
                            && !inExecDeviceIds.contains(p.getDeviceId()))
                    .toList();
        } catch (Exception e) {
            log.warn("findActiveReusableDevices 异常, projectId={}", projectId, e);
            return List.of();
        }
    }
}
