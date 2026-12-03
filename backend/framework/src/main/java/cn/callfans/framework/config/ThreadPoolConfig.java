package cn.callfans.framework.config;

import cn.callfans.commons.utils.Threads;
import org.apache.commons.lang3.concurrent.BasicThreadFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 线程池配置
 *
 * @author leiqiang
 **/
@Configuration(proxyBeanMethods = false)
public class ThreadPoolConfig
{
    // 核心线程池大小
    private int corePoolSize = 50;

    // 最大可创建的线程数
    private int maxPoolSize = 200;

    // 队列最大长度
    private int queueCapacity = 1000;

    // 线程池维护线程所允许的空闲时间
    private int keepAliveSeconds = 300;

    @Bean(name = "threadPoolTaskExecutor")
    public ThreadPoolTaskExecutor threadPoolTaskExecutor()
    {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setMaxPoolSize(maxPoolSize);
        executor.setCorePoolSize(corePoolSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setKeepAliveSeconds(keepAliveSeconds);
        // 线程池对拒绝任务(无线程可用)的处理策略
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        return executor;
    }
    @Bean(name = "mobile-thread")
    public ThreadPoolTaskExecutor mobileThreadPoolTaskExecutor() {
        ThreadPoolTaskExecutor threadPoolTaskExecutor = new ThreadPoolTaskExecutor();
        threadPoolTaskExecutor.setCorePoolSize(corePoolSize);// 设置核心线程数
        threadPoolTaskExecutor.setMaxPoolSize(maxPoolSize);// 配置最大线程数
        threadPoolTaskExecutor.setQueueCapacity(queueCapacity * 4);// 配置队列容量（这里设置成最大线程数的四倍）
        threadPoolTaskExecutor.setThreadNamePrefix("mobile-center-task-");// 给线程池设置名称
        threadPoolTaskExecutor.setKeepAliveSeconds(20);// 20s 超时
        threadPoolTaskExecutor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());// 设置任务的拒绝策略
        threadPoolTaskExecutor.setAllowCoreThreadTimeOut(true);
        threadPoolTaskExecutor.initialize();
        return threadPoolTaskExecutor;
    }

    @Bean(name = "device-thread")
    public ThreadPoolTaskExecutor deviceThreadPoolTaskExecutor() {
        ThreadPoolTaskExecutor threadPoolTaskExecutor = new ThreadPoolTaskExecutor();
        threadPoolTaskExecutor.setCorePoolSize(5);// 设置核心线程数
        threadPoolTaskExecutor.setMaxPoolSize(10);// 配置最大线程数
        threadPoolTaskExecutor.setQueueCapacity(10);// 配置队列容量（这里设置成最大线程数的四倍）
        threadPoolTaskExecutor.setThreadNamePrefix("device-thread-task-");// 给线程池设置名称
        threadPoolTaskExecutor.setKeepAliveSeconds(10);// 20s 超时
        threadPoolTaskExecutor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());// 设置任务的拒绝策略
        threadPoolTaskExecutor.setAllowCoreThreadTimeOut(true);
        threadPoolTaskExecutor.initialize();
        return threadPoolTaskExecutor;
    }


    @Bean(name = "node-data-backup")
    public ThreadPoolTaskExecutor nodeThreadPoolTaskExecutor() {
        ThreadPoolTaskExecutor threadPoolTaskExecutor = new ThreadPoolTaskExecutor();
        threadPoolTaskExecutor.setCorePoolSize(2);// 设置核心线程数
        threadPoolTaskExecutor.setMaxPoolSize(10);// 配置最大线程数
        threadPoolTaskExecutor.setQueueCapacity(4);// 配置队列容量（这里设置成最大线程数的四倍）
        threadPoolTaskExecutor.setThreadNamePrefix("node-data-backup-");// 给线程池设置名称
        threadPoolTaskExecutor.setKeepAliveSeconds(600);// 20s 超时
        threadPoolTaskExecutor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());// 设置任务的拒绝策略
        threadPoolTaskExecutor.setAllowCoreThreadTimeOut(true);
        threadPoolTaskExecutor.initialize();
        return threadPoolTaskExecutor;
    }
    /**
     * 执行周期性或定时任务
     */
    @Bean(name = "scheduledExecutorService")
    protected ScheduledExecutorService scheduledExecutorService()
    {
        return new ScheduledThreadPoolExecutor(corePoolSize,
                new BasicThreadFactory.Builder().namingPattern("schedule-pool-%d").daemon(true).build(),
                new ThreadPoolExecutor.CallerRunsPolicy())
        {
            @Override
            protected void afterExecute(Runnable r, Throwable t)
            {
                super.afterExecute(r, t);
                Threads.printException(r, t);
            }
        };
    }

    @Bean(name = "social-thread")
    public ThreadPoolTaskExecutor socailThreadPoolTaskExecutor() {
        ThreadPoolTaskExecutor threadPoolTaskExecutor = new ThreadPoolTaskExecutor();
        threadPoolTaskExecutor.setCorePoolSize(corePoolSize);// 设置核心线程数
        threadPoolTaskExecutor.setMaxPoolSize(maxPoolSize);// 配置最大线程数
        threadPoolTaskExecutor.setQueueCapacity(queueCapacity * 4);// 配置队列容量（这里设置成最大线程数的四倍）
        threadPoolTaskExecutor.setThreadNamePrefix("social-task-");// 给线程池设置名称
        threadPoolTaskExecutor.setKeepAliveSeconds(30);// 20s 超时
        threadPoolTaskExecutor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());// 设置任务的拒绝策略
        threadPoolTaskExecutor.setAllowCoreThreadTimeOut(true);
        threadPoolTaskExecutor.initialize();
        return threadPoolTaskExecutor;
    }

    /**
     * 飞书数据导出专用线程池。
     * <p>
     * 导出链路包含 OSS 文档解析、附件上传、多维表格写入等长耗时步骤，
     * 与社交任务主线程池隔离，避免大批量导出挤占设备任务分发资源。
     */
    @Bean(name = "feishu-export")
    public ThreadPoolTaskExecutor feishuExportThreadPool() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("feishu-export-");
        executor.setKeepAliveSeconds(60);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setAllowCoreThreadTimeOut(true);
        executor.initialize();
        return executor;
    }

    @Bean(name = "eventExecutionExecutor")
    public ThreadPoolTaskExecutor eventExecutionExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        // 扩容：原 core 10 / max 30 / queue 200。300+ 设备并发场景下 PULSE 波峰单批 20-30 台 + 多个事件并发
        // dispatch 时 30 线程迅速打满，200 queue 堆积后触发 CallerRunsPolicy（退回到调用线程，
        // 进一步阻塞 @Async executeEvent 入口）。max 80 / queue 500 覆盖 300+ 设备主流量。
        executor.setCorePoolSize(20);
        executor.setMaxPoolSize(80);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("event-exec-");
        executor.setKeepAliveSeconds(60);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.setAllowCoreThreadTimeOut(true);
        executor.initialize();
        return executor;
    }

    /**
     * 事件状态监听专用线程池。
     * <p>
     * 用途：被 {@code @Async("listenEventThreadPool")} 引用的 5 个 listener
     * （SyncTaskStatusListen / SyncAccountInfoTaskStatusListen / SysncPostTaskStatusListen /
     *   PostTaskDelayedExecutionListen / AigcEvent）使用。
     * <p>
     * ★ 注意命名：第三方 jar {@code com.gy.event.DelayEventConfiguration} 已经注册了一个
     *   历史错别字 bean {@code listenEventTheadPool}（少一个 r），本 bean 改用正确拼写
     *   {@code listenEventThreadPool} 避开冲突。
     * <p>
     * ★ 不能开启 {@code AllowCoreThreadTimeOut}：
     *   listener 内含 while+sleep(10s) 的 RPA 状态轮询，单任务常驻 10~60 分钟，
     *   开启核心线程超时会被回收，导致 listener 中途失效。
     */
    @Bean(name = "listenEventThreadPool")
    public ThreadPoolTaskExecutor listenEventThreadPool() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        // 核心线程保持 50（与 social-thread 同档），覆盖 300+ 设备并发监听
        executor.setCorePoolSize(50);
        executor.setMaxPoolSize(200);
        // 队列放大到 4000，避免 CallerRunsPolicy 退回到调用线程阻塞事件发送方
        executor.setQueueCapacity(4000);
        executor.setKeepAliveSeconds(60);
        executor.setThreadNamePrefix("listen-event-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }
}
