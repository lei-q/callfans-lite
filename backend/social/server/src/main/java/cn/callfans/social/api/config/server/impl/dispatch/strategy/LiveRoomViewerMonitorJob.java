package cn.callfans.social.api.config.server.impl.dispatch.strategy;

import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.framework.job.req.JobInfo;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.ProjectBusinessEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.server.job.LiveRoomViewerMonitorJobHandler;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.xxl.job.core.biz.model.ReturnT;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 直播间人数监控 Job 管理器（基于 XXL-Job）。
 * <p>
 * 业务逻辑参见 {@link cn.callfans.social.api.config.server.job.LiveRoomViewerMonitorJobHandler}。
 * 本类负责该 XXL-Job 的生命周期管理：
 * <ul>
 *     <li>{@link #startMonitoring(Long)}：注册 XXL-Job（CRON 表达式 = {@link #CRON_EXPR}，默认每分钟一次）并启动；
 *         若已注册过则直接 start；</li>
 *     <li>{@link #pauseMonitoring(Long)}：stop XXL-Job；</li>
 *     <li>{@link #resumeMonitoring(Long)}：start XXL-Job；</li>
 *     <li>{@link #stopMonitoring(Long)}：stop + remove XXL-Job。</li>
 * </ul>
 * <p>
 * 注册时一次性写入默认 cron 表达式（每分钟一次）作为初始值。
 * <strong>代码不控制 XXL-Job 的调度频率 / 时间</strong>，后续如需调整，请直接在 XXL-Job 管理后台修改。
 * <p>
 * jobId 持久化在 {@code social_dispatch_project.monitor_job_id}，确保重启后可恢复。
 */
@Slf4j
@Component
public class LiveRoomViewerMonitorJob {

    /** XXL-Job 执行器 Handler 名称（对应 {@code @XxlJob("liveRoomViewerMonitorJob")}） */
    public static final String HANDLER_NAME = "liveRoomViewerMonitorJob";

    /**
     * 注册 XXL-Job 时使用的默认 cron 表达式（每分钟一次，第 0 秒触发）。
     * <p>
     * 仅作为注册初始值；代码不参与后续调度，XXL-Job admin 可在后台调整该 cron。
     */
    public static final String CRON_EXPR = "0 * * * * ?";

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private CallfansJobService callfansJobService;

    @Resource
    private LiveRoomViewerMonitorJobHandler liveRoomViewerMonitorJobHandler;

    @Value("${callfans.job.groupId}")
    private Integer jobGroup;

    /**
     * 应用启动时恢复处于 EXECUTING 状态的项目的监控（重启/重新部署后内存状态丢失，需重建）。
     * <p>
     * 若项目已有 monitorJobId（已注册过 XXL-Job），直接 start；否则按新增流程 add + start。
     */
    @PostConstruct
    public void init() {
        // 仅恢复直播间运营类项目，口碑维护等其他业务不再有直播间人数监控
        List<DispatchProject> executingProjects = dispatchProjectRepository.getService().list(
                new LambdaQueryWrapper<DispatchProject>()
                        .eq(DispatchProject::getProjectStatus, ProjectStatusEnum.EXECUTING)
                        .in(DispatchProject::getBusiness, ProjectBusinessEnum.LIVE_ROOM_OPERATION));
        if (CollUtil.isEmpty(executingProjects)) {
            return;
        }
        int recovered = 0;
        for (DispatchProject project : executingProjects) {
            try {
                if (project.getMonitorJobId() != null) {
                    // 已注册过的 job 直接 start；不再调用 update 修改调度配置
                    callfansJobService.start(project.getMonitorJobId());
                    log.info("直播间人数监控启动恢复: start 已有job, projectId={}, jobId={}",
                            project.getId(), project.getMonitorJobId());
                } else {
                    Integer newJobId = registerJob(project.getId());
                    if (newJobId != null) {
                        callfansJobService.start(newJobId);
                    }
                }
                recovered++;
            } catch (Exception e) {
                log.error("直播间人数监控启动恢复异常, projectId={}", project.getId(), e);
            }
        }
        log.info("直播间人数监控启动恢复完成, 恢复项目数={}", recovered);
    }

    /**
     * 启动项目监控。
     * <p>
     * 若项目已有 monitorJobId（已注册过 XXL-Job），直接 start；
     * 否则按新增流程 add + start。
     * <p>
     * 调度频率由 XXL-Job admin 控制，代码不修改 scheduleConf。
     */
    public void startMonitoring(Long projectId) {
        if (projectId == null) {
            return;
        }
        DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
        if (project == null) {
            log.warn("直播间人数监控启动跳过, 项目不存在, projectId={}", projectId);
            return;
        }
        try {
            if (project.getMonitorJobId() != null) {
                // 已注册过的 job 直接 start；不在代码中修改调度配置
                callfansJobService.start(project.getMonitorJobId());
                log.info("直播间人数监控已启动, projectId={}, jobId={}",
                        projectId, project.getMonitorJobId());
                return;
            }
            Integer newJobId = registerJob(projectId);
            if (newJobId != null) {
                callfansJobService.start(newJobId);
            }
        } catch (Exception e) {
            log.error("直播间人数监控启动异常, projectId={}", projectId, e);
        }
    }

    /**
     * 项目启动立即触发一次（不校验时间戳，直接派一次 RC 入场脚本）。
     * <p>
     * 调用方：{@code DispatchCoreServiceImpl.start()}。
     * <p>
     * 与 XXL-Job 周期调度的区别：本方法跳过"水位时间戳偏差"的判定，
     * 直接派一次入场；周期调度的入口（{@link LiveRoomViewerMonitorJobHandler#(Long)}）
     * 仍按原逻辑只在偏差 ≥ 1 分钟时才派单。
     */
    public void triggerImmediately(Long projectId) {
        if (projectId == null) {
            return;
        }
        try {
            liveRoomViewerMonitorJobHandler.triggerEntryDirectly(projectId);
            log.info("直播间人数监控已立即触发一次, projectId={}", projectId);
        } catch (Exception e) {
            log.error("直播间人数监控立即触发异常, projectId={}", projectId, e);
        }
    }

    /**
     * 暂停项目监控：stop XXL-Job，jobId 保留（暂停期间不调度，但恢复时可继续 start）。
     */
    public void pauseMonitoring(Long projectId) {
        if (projectId == null) {
            return;
        }
        Integer jobId = getMonitorJobId(projectId);
        if (jobId == null) {
            log.info("直播间人数监控暂停跳过, 项目无 monitorJobId, projectId={}", projectId);
            return;
        }
        try {
            callfansJobService.stop(jobId);
            log.info("直播间人数监控已暂停, projectId={}, jobId={}", projectId, jobId);
        } catch (Exception e) {
            log.error("直播间人数监控暂停异常, projectId={}, jobId={}", projectId, jobId, e);
        }
    }

    /**
     * 恢复项目监控：start 已注册的 XXL-Job。
     */
    public void resumeMonitoring(Long projectId) {
        if (projectId == null) {
            return;
        }
        Integer jobId = getMonitorJobId(projectId);
        if (jobId == null) {
            log.info("直播间人数监控恢复跳过, 项目无 monitorJobId, projectId={}", projectId);
            return;
        }
        try {
            callfansJobService.start(jobId);
            log.info("直播间人数监控已恢复, projectId={}, jobId={}", projectId, jobId);
        } catch (Exception e) {
            log.error("直播间人数监控恢复异常, projectId={}, jobId={}", projectId, jobId, e);
        }
    }

    /**
     * 停止项目监控：stop + remove XXL-Job，清空 monitorJobId（用于项目终止 / 删除）。
     */
    public void stopMonitoring(Long projectId) {
        if (projectId == null) {
            return;
        }
        Integer jobId = getMonitorJobId(projectId);
        // 清空 monitorJobId（无论后续 stop/remove 是否成功，避免脏数据残留）
        try {
            dispatchProjectRepository.getService().update(
                    new LambdaUpdateWrapper<DispatchProject>()
                            .eq(DispatchProject::getId, projectId)
                            .set(DispatchProject::getMonitorJobId, null));
        } catch (Exception ex) {
            log.warn("直播间人数监控清理 monitorJobId 异常, projectId={}", projectId, ex);
        }
        if (jobId == null) {
            log.info("直播间人数监控停止跳过, 项目无 monitorJobId, projectId={}", projectId);
            return;
        }
        try {
            callfansJobService.stop(jobId);
        } catch (Exception e) {
            log.warn("直播间人数监控 stop 异常, projectId={}, jobId={}", projectId, jobId, e);
        }
        try {
            callfansJobService.remove(jobId);
            log.info("直播间人数监控已停止, projectId={}, jobId={}", projectId, jobId);
        } catch (Exception e) {
            log.error("直播间人数监控 remove 异常, projectId={}, jobId={}", projectId, jobId, e);
        }
    }

    /**
     * 注册 XXL-Job（CRON = {@link #CRON_EXPR}）并把返回的 jobId 写入 social_dispatch_project.monitor_job_id。
     * <p>
     * 调度频率由 XXL-Job admin 控制；本方法仅写入注册初始值。
     */
    private Integer registerJob(Long projectId) {
        try {
            JobInfo jobInfo = JobInfo.builder()
                    .jobGroup(jobGroup)
                    .jobDesc("liveRoomViewerMonitorJob-" + projectId)
                    .scheduleType("CRON")
                    .scheduleConf(CRON_EXPR)
                    .glueType("BEAN")
                    .executorHandler(HANDLER_NAME)
                    .executorParam(String.valueOf(projectId))
                    .executorRouteStrategy("FIRST")
                    .misfireStrategy("DO_NOTHING")
                    .executorBlockStrategy("SERIAL_EXECUTION")
                    .author("callfans")
                    .build();
            ReturnT<String> result = callfansJobService.add(jobInfo);
            if (result == null || result.getCode() != ReturnT.SUCCESS_CODE) {
                log.error("注册直播间人数监控 XXL-Job 失败, projectId={}, result={}", projectId, result);
                return null;
            }
            int newJobId = Integer.parseInt(result.getContent());
            // 持久化 jobId
            dispatchProjectRepository.getService().update(
                    new LambdaUpdateWrapper<DispatchProject>()
                            .eq(DispatchProject::getId, projectId)
                            .set(DispatchProject::getMonitorJobId, newJobId));
            log.info("直播间人数监控 XXL-Job 已注册, projectId={}, jobId={}, cron={}",
                    projectId, newJobId, CRON_EXPR);
            return newJobId;
        } catch (Exception e) {
            log.error("注册直播间人数监控 XXL-Job 异常, projectId={}", projectId, e);
            return null;
        }
    }

    private Integer getMonitorJobId(Long projectId) {
        try {
            DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
            return project != null ? project.getMonitorJobId() : null;
        } catch (Exception e) {
            log.warn("查询 monitorJobId 异常, projectId={}", projectId, e);
            return null;
        }
    }
}