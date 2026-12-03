package cn.callfans.social.api.config.server.job;

import cn.callfans.framework.job.CallfansJobService;
import cn.callfans.framework.job.req.JobInfo;
import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.ProjectBusinessEnum;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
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
 * 直播线索转化 XXL-Job 生命周期管理器（每项目独立 XXL-Job）。
 * <p>
 * 与 {@link LiveRoomViewerMonitorJob} 同形态，业务逻辑由 {@link ClueConvertDispatchJob} 承担。
 * 本类负责该 XXL-Job 的生命周期管理：
 * <ul>
 *     <li>{@link #startClueJob(Long)}：注册 XXL-Job（CRON 表达式 = {@link #CRON_EXPR}，默认每分钟一次）并启动；
 *         若已注册过则直接 start；由 {@code DispatchCoreServiceImpl.start()} 在项目开始时调用；</li>
 *     <li>{@link #pauseClueJob(Long)}：stop XXL-Job；由 {@code DispatchCoreServiceImpl.pauseProjectAsync()} 调用；</li>
 *     <li>{@link #resumeClueJob(Long)}：start 已注册的 XXL-Job；由 {@code DispatchCoreServiceImpl.continueProjectAsync()} 调用；</li>
 *     <li>{@link #removeClueJob(Long)}：stop + remove XXL-Job，清空 {@code clueConvertJobId}（用于项目终止 / 删除）。</li>
 * </ul>
 * <p>
 * jobId 持久化在 {@code social_dispatch_project.clue_convert_job_id}，确保重启后可恢复。
 * <p>
 * 应用启动时（{@link PostConstruct}）恢复处于 EXECUTING 状态的项目监控。
 */
@Slf4j
@Component
public class ClueConvertJobLifecycleManager {

    /** XXL-Job 执行器 Handler 名称（对应 {@code @XxlJob("clueConvertDispatchJob")}） */
    public static final String HANDLER_NAME = "clueConvertDispatchJob";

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

    @Value("${callfans.job.groupId}")
    private Integer jobGroup;

    /**
     * 应用启动时恢复处于 EXECUTING 状态的项目的线索转化 Job（重启/重新部署后内存状态丢失，需重建）。
     */
    @PostConstruct
    public void init() {
        // 线索转化为直播间专属能力，仅恢复直播间运营类项目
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
                if (project.getClueConvertJobId() != null) {
                    callfansJobService.start(project.getClueConvertJobId());
                    log.info("线索转化 Job 启动恢复: start 已有job, projectId={}, jobId={}",
                            project.getId(), project.getClueConvertJobId());
                } else {
                    Integer newJobId = registerJob(project.getId());
                    if (newJobId != null) {
                        callfansJobService.start(newJobId);
                    }
                }
                recovered++;
            } catch (Exception e) {
                log.error("线索转化 Job 启动恢复异常, projectId={}", project.getId(), e);
            }
        }
        log.info("线索转化 Job 启动恢复完成, 恢复项目数={}", recovered);
    }

    /**
     * 启动项目线索转化 Job。
     * <p>
     * 由 {@code DispatchCoreServiceImpl.start()} 调用：项目状态置 EXECUTING 之后，
     * 注册并启动该项目的 CLUE XXL-Job。
     * <p>
     * 若项目已有 clueConvertJobId（已注册过 XXL-Job），直接 start；
     * 否则按新增流程 add + start。
     */
    public void startClueJob(Long projectId) {
        if (projectId == null) {
            return;
        }
        DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
        if (project == null) {
            log.warn("线索转化 Job 启动跳过, 项目不存在, projectId={}", projectId);
            return;
        }
        try {
            if (project.getClueConvertJobId() != null) {
                callfansJobService.start(project.getClueConvertJobId());
                log.info("线索转化 Job 已启动, projectId={}, jobId={}",
                        projectId, project.getClueConvertJobId());
                return;
            }
            Integer newJobId = registerJob(projectId);
            if (newJobId != null) {
                callfansJobService.start(newJobId);
            }
        } catch (Exception e) {
            log.error("线索转化 Job 启动异常, projectId={}", projectId, e);
        }
    }

    /**
     * 暂停项目线索转化 Job：stop XXL-Job，jobId 保留（暂停期间不调度，但恢复时可继续 start）。
     * <p>
     * 由 {@code DispatchCoreServiceImpl.pauseProjectAsync()} 调用。
     */
    public void pauseClueJob(Long projectId) {
        if (projectId == null) {
            return;
        }
        Integer jobId = getClueConvertJobId(projectId);
        if (jobId == null) {
            log.info("线索转化 Job 暂停跳过, 项目无 clueConvertJobId, projectId={}", projectId);
            return;
        }
        try {
            callfansJobService.stop(jobId);
            log.info("线索转化 Job 已暂停, projectId={}, jobId={}", projectId, jobId);
        } catch (Exception e) {
            log.error("线索转化 Job 暂停异常, projectId={}, jobId={}", projectId, jobId, e);
        }
    }

    /**
     * 恢复项目线索转化 Job：start 已注册的 XXL-Job。
     * <p>
     * 由 {@code DispatchCoreServiceImpl.continueProjectAsync()} 调用。
     */
    public void resumeClueJob(Long projectId) {
        if (projectId == null) {
            return;
        }
        Integer jobId = getClueConvertJobId(projectId);
        if (jobId == null) {
            log.info("线索转化 Job 恢复跳过, 项目无 clueConvertJobId, projectId={}", projectId);
            return;
        }
        try {
            callfansJobService.start(jobId);
            log.info("线索转化 Job 已恢复, projectId={}, jobId={}", projectId, jobId);
        } catch (Exception e) {
            log.error("线索转化 Job 恢复异常, projectId={}, jobId={}", projectId, jobId, e);
        }
    }

    /**
     * 停止项目线索转化 Job：stop + remove XXL-Job，清空 clueConvertJobId。
     * <p>
     * 用于项目紧急终止 / 删除 / 主动结束。多次调用幂等（jobId 已清空则跳过）。
     */
    public void removeClueJob(Long projectId) {
        if (projectId == null) {
            return;
        }
        Integer jobId = getClueConvertJobId(projectId);
        // 清空 clueConvertJobId（无论后续 stop/remove 是否成功，避免脏数据残留）
        try {
            dispatchProjectRepository.getService().update(
                    new LambdaUpdateWrapper<DispatchProject>()
                            .eq(DispatchProject::getId, projectId)
                            .set(DispatchProject::getClueConvertJobId, null));
        } catch (Exception ex) {
            log.warn("线索转化 Job 清理 clueConvertJobId 异常, projectId={}", projectId, ex);
        }
        if (jobId == null) {
            log.info("线索转化 Job 停止跳过, 项目无 clueConvertJobId, projectId={}", projectId);
            return;
        }
        try {
            callfansJobService.stop(jobId);
        } catch (Exception e) {
            log.warn("线索转化 Job stop 异常, projectId={}, jobId={}", projectId, jobId, e);
        }
        // 只停止 不删除
//        try {
//            callfansJobService.remove(jobId);
//            log.info("线索转化 Job 已停止, projectId={}, jobId={}", projectId, jobId);
//        } catch (Exception e) {
//            log.error("线索转化 Job remove 异常, projectId={}, jobId={}", projectId, jobId, e);
//        }
    }

    /**
     * 注册 XXL-Job（CRON = {@link #CRON_EXPR}）并把返回的 jobId 写入 social_dispatch_project.clue_convert_job_id。
     */
    private Integer registerJob(Long projectId) {
        try {
            JobInfo jobInfo = JobInfo.builder()
                    .jobGroup(jobGroup)
                    .jobDesc("clueConvertDispatchJob-" + projectId)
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
                log.error("注册线索转化 XXL-Job 失败, projectId={}, result={}", projectId, result);
                return null;
            }
            int newJobId = Integer.parseInt(result.getContent());
            // 持久化 jobId
            dispatchProjectRepository.getService().update(
                    new LambdaUpdateWrapper<DispatchProject>()
                            .eq(DispatchProject::getId, projectId)
                            .set(DispatchProject::getClueConvertJobId, newJobId));
            log.info("线索转化 XXL-Job 已注册, projectId={}, jobId={}, cron={}",
                    projectId, newJobId, CRON_EXPR);
            return newJobId;
        } catch (Exception e) {
            log.error("注册线索转化 XXL-Job 异常, projectId={}", projectId, e);
            return null;
        }
    }

    private Integer getClueConvertJobId(Long projectId) {
        try {
            DispatchProject project = dispatchProjectRepository.getService().getById(projectId);
            return project != null ? project.getClueConvertJobId() : null;
        } catch (Exception e) {
            log.warn("查询 clueConvertJobId 异常, projectId={}", projectId, e);
            return null;
        }
    }
}