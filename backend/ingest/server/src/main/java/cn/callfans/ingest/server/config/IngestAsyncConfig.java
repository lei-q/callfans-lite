package cn.callfans.ingest.server.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 接收方异步线程池配置
 * 审计日志、心跳异步写、TTL 删除任务执行等需要独立线程池与业务解耦。
 */
@Slf4j
@Configuration
@EnableAsync
public class IngestAsyncConfig {

    public static final String AUDIT_EXECUTOR = "ingestAuditExecutor";
    public static final String HEARTBEAT_EXECUTOR = "ingestHeartbeatExecutor";
    public static final String RETENTION_EXECUTOR = "ingestRetentionExecutor";
    public static final String ALERT_EXECUTOR = "ingestAlertExecutor";

    @Bean(name = AUDIT_EXECUTOR)
    public Executor ingestAuditExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(2048);
        executor.setThreadNamePrefix("rx-audit-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }

    @Bean(name = HEARTBEAT_EXECUTOR)
    public Executor ingestHeartbeatExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(4096);
        executor.setThreadNamePrefix("rx-hb-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }

    @Bean(name = RETENTION_EXECUTOR)
    public Executor ingestRetentionExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(6);
        executor.setQueueCapacity(256);
        executor.setThreadNamePrefix("rx-ret-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }

    @Bean(name = ALERT_EXECUTOR)
    public Executor ingestAlertExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(1024);
        executor.setThreadNamePrefix("rx-alert-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }
}
