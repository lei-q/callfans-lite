package cn.callfans.social.api.config.server.job;

import cn.callfans.social.api.config.api.entities.SystemTask;
import cn.callfans.social.api.config.api.entities.SystemTaskLog;
import cn.callfans.social.api.config.api.enums.TaskStatusEnum;
import cn.callfans.social.api.config.api.repository.SystemTaskLogRepository;
import cn.callfans.social.api.config.api.repository.SystemTaskRepository;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Component
public class ScanTaskStatusJob {

    @Resource
    private SystemTaskRepository systemTaskRepository;

    @Resource
    private SystemTaskLogRepository systemTaskLogRepository;

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    // 一级缓存 key
    private static final String ONE_CACHE_KEY = "task" + StrUtil.C_SLASH;

//        @Scheduled(cron = "0 0/10 * * * ?")
//    @Scheduled(cron = "0/5 * * * * ?")
    public void execute() {
        List<SystemTask> systemTasks = systemTaskRepository.getService().list(new LambdaQueryWrapper<SystemTask>().eq(SystemTask::getTaskStatus, TaskStatusEnum.IN_EXECUTION));
        if (ObjectUtil.isEmpty(systemTasks)) {
            return;
        }
        List<String> taskIds = systemTasks.stream()
                .map(SystemTask::getId)
                .toList();

        // 使用 systemTaskLogRepository 查询关联的日志记录
        List<SystemTaskLog> systemTaskLogs = systemTaskLogRepository.getService().list(
                new LambdaQueryWrapper<SystemTaskLog>()
                        .in(SystemTaskLog::getSystemTaskId, taskIds)
                        .eq(SystemTaskLog::getTaskStatus, TaskStatusEnum.IN_EXECUTION)
        );

        if (ObjectUtil.isEmpty(systemTaskLogs)) {
            return;
        }

        // 判断任务时间如果大于30分钟，则任务直接为失败
        ArrayList<SystemTaskLog> logs = new ArrayList<>();
        systemTaskLogs.forEach(systemTaskLog -> {
            if (systemTaskLog.getCreateTime().plusMinutes(30).isBefore(LocalDateTime.now())) {
                systemTaskLog.setTaskStatus(TaskStatusEnum.FAIL);
                systemTaskLog.setFailReason("TimeoutError");
                systemTaskLog.setEndTime(LocalDateTime.now());
                logs.add(systemTaskLog);
            }
        });
        systemTaskLogRepository.getService().updateBatchById(logs);

        // 主任务状态更新
        ArrayList<SystemTask> tasks = new ArrayList<>();
        systemTasks.forEach(task -> {
            if (task.getCreateTime().plusMinutes(30).isBefore(LocalDateTime.now())) {
                task.setTaskStatus(TaskStatusEnum.FAIL);
                tasks.add(task);
            }
        });
        systemTaskRepository.getService().updateBatchById(tasks);

        // 清除一级缓存
        systemTaskLogs.forEach(systemTaskLog -> {
            redisTemplate.delete(ONE_CACHE_KEY + systemTaskLog.getDeviceIp());
        });
    }

}
