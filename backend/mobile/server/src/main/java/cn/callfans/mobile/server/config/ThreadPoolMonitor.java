package cn.callfans.mobile.server.config;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月25日 17:54
 * @Copyright (c) SH-GUYUAN-版權所有
 */
//@Component
@Slf4j
public class ThreadPoolMonitor {

//    @Resource(name = "device-thread")
    private ThreadPoolTaskExecutor taskExecutor;

//    @Scheduled(fixedRate = 30000)  // 每30秒执行一次
    public void monitor() {
        ThreadPoolExecutor executor = taskExecutor.getThreadPoolExecutor();
        log.info("=== 线程池状态监控 ===");
        log.info("当前活跃线程数: {}", executor.getActiveCount());
        log.info("核心线程数: {}", executor.getCorePoolSize());
        log.info("最大线程数: {}", executor.getMaximumPoolSize());
        log.info("当前池中线程数: {}", executor.getPoolSize());
        log.info("历史最大线程数: {}", executor.getLargestPoolSize());
        log.info("任务总数: {}", executor.getTaskCount());
        log.info("已完成任务数: {}", executor.getCompletedTaskCount());
        log.info("队列大小: {}", executor.getQueue().size());
        log.info("队列剩余容量: {}", executor.getQueue().remainingCapacity());
        log.info("=====================\n");
    }
}
