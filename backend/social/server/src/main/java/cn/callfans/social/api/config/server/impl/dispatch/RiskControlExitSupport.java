package cn.callfans.social.api.config.server.impl.dispatch;

import cn.callfans.social.api.config.api.entities.DispatchDevicePool;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import cn.callfans.social.api.config.api.enums.EventTypeEnum;
import cn.callfans.social.api.config.api.enums.MobileTaskCategory;
import cn.callfans.social.api.config.api.enums.ProjectAccountStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchDevicePoolRepository;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.service.IDynamicFormService;
import cn.callfans.social.api.config.server.forest.RpaClient;
import cn.callfans.social.api.config.server.forest.vo.rpa.GetTasksVo;
import cn.callfans.social.api.config.server.forest.vo.rpa.RunProcessVo;
import cn.callfans.social.api.config.server.impl.dispatch.RpaExecutionService;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 风控熔断 / 事件暂停专用 LC 离场脚本门面。
 * <p>
 * 原本散落在 {@link DispatchCoreServiceImpl} 的 {@code triggerExitScriptByDeviceIds} /
 * {@code snapshotRpaBoundedDeviceIds(ByEvent)} / {@code waitRunningRpaTasksToTerminal(ByEvent)} 抽出到本类,
 * 供风控入口({@link EventExecutionService#pauseEventForRiskControl})复用,
 * 同时 {@code DispatchCoreServiceImpl.stopEvent} / {@code terminateProjectAsync} 改为注入本类。
 * <p>
 * 设计原因: {@code DispatchCoreServiceImpl} 已经有 6800+ 行,继续把风控暂停专用方法塞进去会让该类更难维护;
 * 抽出后本类保持单一职责 —— "风控/终止场景下的 LC 离场脚本触发 + 等 RPA 真终态"。
 *
 * @author Claude
 */
@Slf4j
@Component
public class RiskControlExitSupport {

    /** 等 RPA 任务终态的最大等待时长(毫秒)。超过即 WARN 警告并继续(避免 RPA 不可达时永远阻塞离场)。 */
    private static final long TERMINATE_WAIT_RPA_MAX_MS = DispatchConstants.TERMINATE_WAIT_RPA_MAX_MS;

    /** 等 RPA 任务终态的轮询间隔(毫秒)。 */
    private static final long TERMINATE_WAIT_RPA_POLL_MS = 1_000L;

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private DispatchDevicePoolRepository dispatchDevicePoolRepository;

    @Resource
    private DispatchJobTaskRepository dispatchJobTaskRepository;

    @Resource
    private IDynamicFormService dynamicFormService;

    @Resource
    private RpaClient rpaClient;

    /**
     * LC 离场脚本批量执行 —— 直接注入 {@link RpaExecutionService},不走
     * {@link EventExecutionService#executeScriptsBatch} 包装层,避免循环依赖:
     * {@code EventExecutionService → RiskControlExitSupport → EventExecutionService}。
     * <p>
     * 这里内联 {@code EventExecutionService.executeScriptsBatch} 的两个前置守卫
     * (设备列表非空 + scriptId 非空),与原包装层语义等价,不影响下游行为。
     */
    @Resource
    private RpaExecutionService rpaExecutionService;

    // ============================ 项目级版本 ============================

    /**
     * 项目级快照:紧急终止时项目下所有 {@code account_status = ACTIVE} 的设备 ID 列表(去重 + 转 String)。
     * <p>
     * 用于 {@code terminateProjectAsync} 步骤 ④.5 —— 在等 RPA 真终态之前固化设备列表,
     * 规避等 RPA 期间 {@code SyncTaskStatusListen} 改写 {@code device_pool.account_status} 导致的 ACTIVE 设备丢过滤。
     *
     * @param projectId 项目 ID(字符串形态)
     * @return deviceId 列表(已去重、去空);空集合表示项目当前无 ACTIVE 设备
     */
    public List<String> snapshotRpaBoundedDeviceIds(String projectId) {
        Long pid;
        try {
            pid = Long.parseLong(projectId);
        } catch (NumberFormatException nfe) {
            log.warn("紧急终止: 快照ACTIVE设备 - projectId 解析失败, projectId={}", projectId);
            return Collections.emptyList();
        }
        List<DispatchDevicePool> activePools = dispatchDevicePoolRepository.getService().list(
                new LambdaQueryWrapper<DispatchDevicePool>()
                        .eq(DispatchDevicePool::getProjectId, pid)
                        .eq(DispatchDevicePool::getAccountStatus, ProjectAccountStatusEnum.ACTIVE)
                        .select(DispatchDevicePool::getDeviceId));
        if (CollUtil.isEmpty(activePools)) {
            return Collections.emptyList();
        }
        return activePools.stream()
                .map(DispatchDevicePool::getDeviceId)
                .filter(StrUtil::isNotBlank)
                .map(String::valueOf)
                .filter(StrUtil::isNotBlank)
                .distinct()
                .toList();
    }

    /**
     * 紧急终止场景:等待"项目下还有 rpaJobId 的 DispatchJobTask 关联的 RPA 任务"真正进入终态。
     * <p>
     * 紧急终止会先调 {@code rpaClient.cancelJob}(fire-and-forget),但 RPA 服务从收到取消到
     * 设备上正在执行的任务真正退出,需要几秒到十几秒不等。如果立刻触发离场脚本,
     * 离场脚本会被发到"还在跑原任务"的设备上挤占设备执行槽位,导致离场失败。
     * <p>
     * 通过 {@code rpaClient.getTasks(rpaJobId)} 查询 RPA 真实 {@code state},
     * 等 state 进入终态({@code SUCCESSFUL/FAILED/CANCELED/TIMEOUT})后才放行触发离场脚本。
     * <p>
     * 超时 {@value #TERMINATE_WAIT_RPA_MAX_MS}ms 兜底(best-effort,避免 RPA 不可达时永远阻塞离场)。
     *
     * @param projectId 项目ID
     */
    public void waitRunningRpaTasksToTerminal(String projectId) {
        Long pid;
        try {
            pid = Long.parseLong(projectId);
        } catch (NumberFormatException nfe) {
            log.warn("紧急终止: 等待RPA任务终态 - projectId 解析失败, 跳过, projectId={}", projectId);
            return;
        }
        long start = System.currentTimeMillis();

        // 1) 快照:项目下所有 rpaJobId 非空的任务(按 rpaJobId 去重)
        List<DispatchJobTask> tasksWithRpaJob = dispatchJobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getProjectId, pid)
                        .isNotNull(DispatchJobTask::getRpaJobId)
                        .select(DispatchJobTask::getRpaJobId));
        if (CollUtil.isEmpty(tasksWithRpaJob)) {
            log.info("紧急终止: 等待RPA任务终态 - 项目无rpaJobId关联任务, 直接跳过, projectId={}", pid);
            return;
        }
        Set<String> pending = new LinkedHashSet<>();
        for (DispatchJobTask t : tasksWithRpaJob) {
            if (StrUtil.isNotBlank(t.getRpaJobId())) {
                pending.add(t.getRpaJobId());
            }
        }
        if (pending.isEmpty()) {
            log.info("紧急终止: 等待RPA任务终态 - 项目rpaJobId均为空, 直接跳过, projectId={}", pid);
            return;
        }
        int pendingSize = pending.size();
        log.info("紧急终止: 等待RPA任务终态, projectId={}, 待等待rpaJobId={}", pid, pendingSize);

        // 2) 轮询 RpaClient.getTasks 检查任务真实状态
        Set<String> terminalStates = Set.of(
                RunProcessVo.State.SUCCESSFUL,
                RunProcessVo.State.FAILED,
                RunProcessVo.State.CANCELED,
                RunProcessVo.State.TIMEOUT);
        while (!pending.isEmpty()) {
            long elapsed = System.currentTimeMillis() - start;
            if (elapsed > TERMINATE_WAIT_RPA_MAX_MS) {
                log.warn("紧急终止: 等待RPA任务终态超时({}ms), projectId={}, 剩余未完成rpaJobId={}",
                        TERMINATE_WAIT_RPA_MAX_MS, pid, pending);
                break;
            }
            try {
                Thread.sleep(TERMINATE_WAIT_RPA_POLL_MS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                log.warn("紧急终止: 等待RPA任务被中断, projectId={}", pid);
                break;
            }
            // 迭代 pending 副本,避免 ConcurrentModificationException
            List<String> pendingSnapshot = new ArrayList<>(pending);
            for (String rpaJobId : pendingSnapshot) {
                try {
                    GetTasksVo tasksVo = rpaClient.getTasks(rpaJobId);
                    if (tasksVo == null || CollUtil.isEmpty(tasksVo.getResults())) {
                        // 查询不到(任务已结束 / 已被 RPA 清理),视为完成
                        pending.remove(rpaJobId);
                        continue;
                    }
                    GetTasksVo.RpaTask rpaTask = tasksVo.getResults().get(0);
                    String state = rpaTask.getState();
                    // state 为 null 也视为完成(保守放行,避免 RPA 返回异常格式时永远等)
                    if (state == null || terminalStates.contains(state)) {
                        pending.remove(rpaJobId);
                    }
                } catch (Exception ex) {
                    log.warn("紧急终止: 查询RPA任务状态异常, projectId={}, rpaJobId={}",
                            pid, rpaJobId, ex);
                    // 保持 pending 不变,下一轮再试(异常不应视为完成)
                }
            }
        }
        log.info("紧急终止: 等待RPA任务终态完成, projectId={}, 待等待={}, 已完成={}, 耗时={}ms",
                pid, pendingSize, pendingSize - pending.size(),
                System.currentTimeMillis() - start);
    }

    // ============================ 事件级版本 ============================

    /**
     * 事件级快照:事件下所有有 {@code rpaJobId} 关联任务的设备 ID 列表(去重 + 转 String)。
     * <p>
     * 用于风控熔断 / {@code stopEvent} 末尾 —— 在等 RPA 真终态之前固化设备列表,
     * 规避 {@code pauseEventForRiskControl#adjustQueueDevicesToIdleOrException} +
     * {@code SyncTaskStatusListen} 改写 {@code device_pool.account_status} 导致的 ACTIVE 设备丢过滤。
     *
     * @param eventId 事件 ID(字符串形态)
     * @return deviceId 列表(已去重、去空);空集合表示事件无 rpaJobId 关联任务
     */
    public List<String> snapshotRpaBoundedDeviceIdsByEvent(String eventId) {
        Long eid;
        try {
            eid = Long.parseLong(eventId);
        } catch (NumberFormatException nfe) {
            log.warn("事件暂停: 快照rpaJobId关联设备 - eventId 解析失败, eventId={}", eventId);
            return Collections.emptyList();
        }
        List<DispatchJobTask> tasksWithRpaJob = dispatchJobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getEventId, eid)
                        .isNotNull(DispatchJobTask::getRpaJobId)
                        .select(DispatchJobTask::getDeviceId));
        if (CollUtil.isEmpty(tasksWithRpaJob)) {
            return Collections.emptyList();
        }
        return tasksWithRpaJob.stream()
                .map(DispatchJobTask::getDeviceId)
                .filter(Objects::nonNull)
                .map(String::valueOf)
                .filter(StrUtil::isNotBlank)
                .distinct()
                .toList();
    }

    /**
     * 事件级等待:等待"事件下还有 rpaJobId 的 DispatchJobTask 关联的 RPA 任务"真正进入终态。
     * <p>
     * 与 {@link #waitRunningRpaTasksToTerminal} 同形态,按 {@code eventId} 过滤而非 {@code projectId},
     * 给风控熔断 / {@code stopEvent} 末尾的离场触发使用。
     * <p>
     * 复用同一套超时/轮询/状态判定逻辑({@value #TERMINATE_WAIT_RPA_MAX_MS}ms 兜底)。
     *
     * @param eventId 事件 ID(字符串形态)
     * @param maxMs   最长等待时间(毫秒);<=0 时使用默认 {@value #TERMINATE_WAIT_RPA_MAX_MS}ms
     * @param pollMs  轮询间隔(毫秒);<=0 时使用默认 {@value #TERMINATE_WAIT_RPA_POLL_MS}ms
     */
    public void waitRunningRpaTasksToTerminalByEvent(String eventId, long maxMs, long pollMs) {
        Long eid;
        try {
            eid = Long.parseLong(eventId);
        } catch (NumberFormatException nfe) {
            log.warn("事件暂停: 等待RPA任务终态 - eventId 解析失败, 跳过, eventId={}", eventId);
            return;
        }
        long maxWait = maxMs > 0 ? maxMs : TERMINATE_WAIT_RPA_MAX_MS;
        long pollInterval = pollMs > 0 ? pollMs : TERMINATE_WAIT_RPA_POLL_MS;
        long start = System.currentTimeMillis();

        List<DispatchJobTask> tasksWithRpaJob = dispatchJobTaskRepository.getService().list(
                new LambdaQueryWrapper<DispatchJobTask>()
                        .eq(DispatchJobTask::getEventId, eid)
                        .isNotNull(DispatchJobTask::getRpaJobId)
                        .select(DispatchJobTask::getRpaJobId));
        if (CollUtil.isEmpty(tasksWithRpaJob)) {
            log.info("事件暂停: 等待RPA任务终态 - 事件无rpaJobId关联任务, 直接跳过, eventId={}", eid);
            return;
        }
        Set<String> pending = new LinkedHashSet<>();
        for (DispatchJobTask t : tasksWithRpaJob) {
            if (StrUtil.isNotBlank(t.getRpaJobId())) {
                pending.add(t.getRpaJobId());
            }
        }
        if (pending.isEmpty()) {
            log.info("事件暂停: 等待RPA任务终态 - 事件rpaJobId均为空, 直接跳过, eventId={}", eid);
            return;
        }
        int pendingSize = pending.size();
        log.info("事件暂停: 等待RPA任务终态, eventId={}, 待等待rpaJobId={}", eid, pendingSize);

        Set<String> terminalStates = Set.of(
                RunProcessVo.State.SUCCESSFUL,
                RunProcessVo.State.FAILED,
                RunProcessVo.State.CANCELED,
                RunProcessVo.State.TIMEOUT);
        while (!pending.isEmpty()) {
            long elapsed = System.currentTimeMillis() - start;
            if (elapsed > maxWait) {
                log.warn("事件暂停: 等待RPA任务终态超时({}ms), eventId={}, 剩余未完成rpaJobId={}",
                        maxWait, eid, pending);
                break;
            }
            try {
                Thread.sleep(pollInterval);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                log.warn("事件暂停: 等待RPA任务被中断, eventId={}", eid);
                break;
            }
            List<String> pendingSnapshot = new ArrayList<>(pending);
            for (String rpaJobId : pendingSnapshot) {
                try {
                    GetTasksVo tasksVo = rpaClient.getTasks(rpaJobId);
                    if (tasksVo == null || CollUtil.isEmpty(tasksVo.getResults())) {
                        pending.remove(rpaJobId);
                        continue;
                    }
                    GetTasksVo.RpaTask rpaTask = tasksVo.getResults().get(0);
                    String state = rpaTask.getState();
                    if (state == null || terminalStates.contains(state)) {
                        pending.remove(rpaJobId);
                    }
                } catch (Exception ex) {
                    log.warn("事件暂停: 查询RPA任务状态异常, eventId={}, rpaJobId={}",
                            eid, rpaJobId, ex);
                }
            }
        }
        log.info("事件暂停: 等待RPA任务终态完成, eventId={}, 待等待={}, 已完成={}, 耗时={}ms",
                eid, pendingSize, pendingSize - pending.size(),
                System.currentTimeMillis() - start);
    }

    /**
     * 紧急终止 / 事件暂停通用:对传入的 deviceId 列表统一触发一次 LC 离场脚本。
     * <p>
     * 与水位离场复用 {@code executeScriptsBatch}(triggerType 取
     * {@link EventTypeEnum#WATER_LEVEL} 让 title 走 {@code projectName + "-离场"}),
     * 由调用方在异步线程里跑,不阻塞主流程后续步骤。
     * <p>
     * <b>不依赖 {@code device_pool.account_status}</b>:deviceIds 由调用方在等 RPA 真终态
     * <i>之前</i> 通过 {@link #snapshotRpaBoundedDeviceIds(String)} /
     * {@link #snapshotRpaBoundedDeviceIdsByEvent(String)} 固化。即便等 RPA 期间
     * SyncTaskStatusListen 把设备从 {@code ACTIVE} 改写成 {@code IDLE} / {@code EXCEPTION},
     * 或终止主流程步骤 ⑤ 把设备统一置 IDLE,deviceIds 列表仍生效,离场脚本照样下发。
     * <p>
     * 筛选依据:只下发离场给"曾有 {@code rpaJobId} 关联任务"的设备 —— 这些是真正"在跑被取消"的设备。
     * 未关联 rpaJobId 的设备(如入场脚本刚派单还没回传 jobId 的边界场景)不在本轮范围。
     *
     * @param projectId 项目 ID
     * @param deviceIds 已固化的设备 ID 列表(按 rpaJobId 关联筛选)
     * @param reason    调用来源标记("紧急终止" / "事件暂停" / "风控暂停"),仅用于日志区分
     */
    public void triggerExitScriptByDeviceIds(Long projectId, List<String> deviceIds, String reason) {
        if (projectId == null) {
            log.warn("{}: projectId 为空, 跳过LC离场", reason);
            return;
        }
        if (CollUtil.isEmpty(deviceIds)) {
            log.info("{}: 无rpaJobId关联设备, 无需触发LC离场, projectId={}", reason, projectId);
            return;
        }

        DispatchProject project = dispatchProjectRepository.getById(projectId);
        if (project == null) {
            log.warn("{}: 项目不存在, 跳过LC离场, projectId={}", reason, projectId);
            return;
        }

        // 1) 找 LC 离场脚本(按 appId 限定,与水位离场同源)
        List<DynamicForm> forms = dynamicFormService.list(
                new LambdaQueryWrapper<DynamicForm>()
                        .eq(DynamicForm::getApplicationManagementId, project.getAppId()));
        DynamicForm lcForm = CollUtil.isEmpty(forms) ? null : forms.stream()
                .filter(f -> MobileTaskCategory.LC.equals(f.getProgramCategory()))
                .findFirst().orElse(null);
        if (lcForm == null) {
            log.warn("{}: LC离场脚本未配置, 跳过, projectId={}", reason, projectId);
            return;
        }

        // 2) 批量执行 LC 离场脚本(与水位离场共用一条链路,triggerType=WATER_LEVEL
        //    让 title 走 projectName + "-离场")
        log.info("{}: 触发LC离场脚本, projectId={}, rpaBounded设备数={}",
                reason, projectId, deviceIds.size());
        // 与 EventExecutionService.executeScriptsBatch 的两层前置守卫对齐:
        //   - deviceIds 非空(此方法开头已判,这里兜底)
        //   - scriptId 非空(防止 RpaExecutionService 内部流程 ID 缺失 NPE)
        String processId = lcForm.getScriptId();
        if (StrUtil.isBlank(processId)) {
            log.warn("{}: 离场脚本RPA流程ID为空, 跳过, formId={}, deviceIds.size={}",
                    reason, lcForm.getId(), deviceIds.size());
            return;
        }
        rpaExecutionService.executeScriptsBatch(project, lcForm, deviceIds, EventTypeEnum.WATER_LEVEL, null);
    }
}
