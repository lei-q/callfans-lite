package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.DispatchProject;
import cn.callfans.social.api.config.api.enums.ProjectStatusEnum;
import cn.callfans.social.api.config.api.repository.DispatchProjectRepository;
import cn.callfans.social.api.config.api.service.dispatch.DispatchCoreService;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

import static cn.callfans.social.api.config.api.utils.RedisKeyUtils.PROJECT_LAST_ACTIVE;

@Slf4j
@Component
public class ProjectAutoTerminateJob {

    @Resource
    private DispatchProjectRepository dispatchProjectRepository;

    @Resource
    private DispatchCoreService dispatchCoreService;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Scheduled(cron = "0 * * * * ?")
    public void execute() {
        persistRunningTime();

        // 获取当前时间
        LocalDateTime now = LocalDateTime.now();
        // 同时扫描 EXECUTING 与 PAUSED 状态，过期未结束的项目统一触发终止
        // （SELECT ... WHERE status IN (...) AND end_time <= now）
        List<DispatchProject> projects = dispatchProjectRepository.getService().list(
                new LambdaQueryWrapper<DispatchProject>()
                        .in(DispatchProject::getProjectStatus,
                                ProjectStatusEnum.EXECUTING, ProjectStatusEnum.PAUSED)
                        .isNotNull(DispatchProject::getEndTime)
                        // 结束时间 <= 当前时间：已到期
                        .le(DispatchProject::getEndTime, now)
        );
        if (CollUtil.isEmpty(projects)) {
            return;
        }

        for (DispatchProject project : projects) {
            Long projectId = project.getId();
            try {
                log.info("项目已到达结束时间，自动终止, projectId={}, endTime={}, now={}",
                        projectId, project.getEndTime(), now);
                // 终止项目
                dispatchCoreService.terminate(String.valueOf(projectId));
            } catch (Exception e) {
                // 单个项目失败不影响其他项目，打印完整异常
                log.error("到期项目自动终止失败, projectId={}, endTime={}", projectId, project.getEndTime(), e);
            }
        }
    }

    private void persistRunningTime() {
        List<DispatchProject> running = dispatchProjectRepository.getService().list(
                new LambdaQueryWrapper<DispatchProject>()
                        .eq(DispatchProject::getProjectStatus, ProjectStatusEnum.EXECUTING)
                        .isNotNull(DispatchProject::getExecutionStartTime));
        if (CollUtil.isEmpty(running)) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        for (DispatchProject project : running) {
            String lastActiveKey = PROJECT_LAST_ACTIVE + project.getId();
            Object cached = redisTemplate.opsForValue().get(lastActiveKey);
            LocalDateTime lastActive;
            if (cached instanceof LocalDateTime) {
                lastActive = (LocalDateTime) cached;
            } else if (cached instanceof String s && StrUtil.isNotBlank(s)) {
                lastActive = LocalDateTime.parse(s.replace(" ", "T"));
            } else {
                redisTemplate.opsForValue().set(lastActiveKey, now);
                continue;
            }
            long sessionSeconds = Duration.between(lastActive, now).getSeconds();
            long current = project.getExecutedSeconds() != null ? project.getExecutedSeconds() : 0L;
            project.setExecutedSeconds(current + Math.max(sessionSeconds, 0));
            redisTemplate.opsForValue().set(lastActiveKey, now);
            dispatchProjectRepository.getService().updateById(project);
        }
        log.debug("已持久化 {} 个项目执行时间", running.size());
    }
}
