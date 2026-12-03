package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.service.dispatch.DispatchCoreService;
import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 项目自动启动：每分钟（与 {@link ProjectAutoTerminateJob} 同为 Spring {@code @Scheduled}，非 XXL-Job）
 * 扫描 {@code autoStart=true && projectStatus=CONFIGURING && startTime<=now} 的项目，调用与手动一致的
 * {@link DispatchCoreService#start(String)}。
 * <p>
 * 仅处理 autoStart=true 的项目，历史项目 auto_start 默认 0，不会被误启动；start() 自带状态守卫，天然幂等。
 * <p>
 * 失败重试取舍：同一项目启动失败最多尝试 {@link #MAX_ATTEMPTS} 次（内存计数，不新增表字段，避免为一个瞬时状态加列）。
 * 代价：应用重启后计数清零（最多再多试几次，不会死循环）；达到上限后只打 error 日志不再自动重试，
 * 用户可手动点「开始」（手动 start 不受计数影响）。成功启动或项目离开待启动集合后计数自动清除。
 */
@Slf4j
@Component
public class ProjectAutoStartJob {

    static final int MAX_ATTEMPTS = 3;

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private DispatchCoreService dispatchCoreService;

    /** projectId -> 已失败次数 */
    private final Map<Long, Integer> failures = new ConcurrentHashMap<>();

    @Scheduled(cron = "0 * * * * ?")
    public void execute() {
        scan(LocalDateTime.now());
    }

    void scan(LocalDateTime now) {
        List<DispatchProject> projects = dispatchProjectRepository.getService().list(
                new LambdaQueryWrapper<DispatchProject>()
                        .eq(DispatchProject::getAutoStart, true)
                        .eq(DispatchProject::getProjectStatus, ProjectStatusEnum.CONFIGURING)
                        .isNotNull(DispatchProject::getStartTime)
                        .le(DispatchProject::getStartTime, now));
        if (CollUtil.isEmpty(projects)) {
            failures.clear();
            return;
        }
        // 已不在待启动集合里的项目（已启动/被改状态）清掉计数，避免泄漏
        java.util.Set<Long> live = new java.util.HashSet<>();
        for (DispatchProject p : projects) {
            live.add(p.getId());
        }
        failures.keySet().retainAll(live);

        for (DispatchProject project : projects) {
            Long projectId = project.getId();
            // 防御：即便查询条件被放宽，也只处理 autoStart=true 且 CONFIGURING 的项目
            if (!Boolean.TRUE.equals(project.getAutoStart())
                    || project.getProjectStatus() != ProjectStatusEnum.CONFIGURING
                    || project.getStartTime() == null || project.getStartTime().isAfter(now)) {
                continue;
            }
            int tried = failures.getOrDefault(projectId, 0);
            if (tried >= MAX_ATTEMPTS) {
                continue;
            }
            try {
                log.info("项目到达开始时间，自动启动, projectId={}, startTime={}, attempt={}",
                        projectId, project.getStartTime(), tried + 1);
                dispatchCoreService.start(String.valueOf(projectId));
                failures.remove(projectId);
            } catch (Exception e) {
                int n = tried + 1;
                failures.put(projectId, n);
                if (n >= MAX_ATTEMPTS) {
                    log.error("项目自动启动连续失败 {} 次，不再自动重试, projectId={}", n, projectId, e);
                } else {
                    log.error("项目自动启动失败({}/{}), projectId={}", n, MAX_ATTEMPTS, projectId, e);
                }
            }
        }
    }
}
