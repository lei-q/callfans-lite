package cn.callfans.framework.config;

import com.xxl.job.core.executor.impl.XxlJobSpringExecutor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** callfans.job.mode=xxl（默认）连接 XXL-JOB 调度中心；Lite 设为 local，不启动执行器（本地定时器见 PLAN 阶段 1 待办）。 */
@Configuration
@ConditionalOnProperty(name = "callfans.job.mode", havingValue = "xxl", matchIfMissing = true)
public class XxlJobConfig {

    @Value("${callfans.job.admin.addresses}")
    private String adminAddresses;

    @Value("${callfans.job.executor.appname}")
    private String appname;

    @Value("${callfans.job.executor.port}")
    private int port;

    @Value("${callfans.job.executor.ip}")
    private String ip;

    /**
     * 执行器日志目录。
     * <p>
     * 必须显式设置：不设置时 xxl-job 用默认的 {@code /data/applogs/xxl-job/jobhandler}，
     * 而容器以非 root 用户运行，无法在根目录下创建 /data，任务日志会一直报
     * {@code No such file or directory}。默认值指向镜像里已预建、属主为应用用户的 /app/logs。
     */
    @Value("${callfans.job.executor.logpath}")
    private String logPath;

    @Value("${callfans.job.accessToken}")
    private String accessToken;

    @Bean
    public XxlJobSpringExecutor xxlJobExecutor() {
        XxlJobSpringExecutor executor = new XxlJobSpringExecutor();
        executor.setAdminAddresses(adminAddresses);
        executor.setAppname(appname);
        executor.setPort(port);
        executor.setIp(ip);
        executor.setLogPath(logPath);
        executor.setAccessToken(accessToken);
        return executor;
    }
}
