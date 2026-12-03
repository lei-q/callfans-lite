package cn.callfans.framework.job.local;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "callfans.job.local")
public class LocalJobProperties {
    private int poolSize = 8;
    private List<StaticJob> staticJobs = new ArrayList<>();

    public int getPoolSize() { return poolSize; }
    public void setPoolSize(int poolSize) { this.poolSize = poolSize; }
    public List<StaticJob> getStaticJobs() { return staticJobs; }
    public void setStaticJobs(List<StaticJob> staticJobs) { this.staticJobs = staticJobs; }

    public static class StaticJob {
        private String handler;
        private String cron;
        private String param;
        private boolean enabled = true;
        public String getHandler() { return handler; }
        public void setHandler(String handler) { this.handler = handler; }
        public String getCron() { return cron; }
        public void setCron(String cron) { this.cron = cron; }
        public String getParam() { return param; }
        public void setParam(String param) { this.param = param; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
    }
}
