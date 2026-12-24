package cn.callfans.admin.lite.platform.asset;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 关联中心正式启用任务线程池（有界队列，队列满直接拒绝，由提交接口返回明确提示）。
 */
@Configuration
public class PlatformAssociationEnableConfig {

    @Bean("associationEnableExecutor")
    public ThreadPoolTaskExecutor associationEnableExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("association-enable-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.initialize();
        return executor;
    }
}
