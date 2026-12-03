package cn.callfans.framework.runtime;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** 把 runtime.json 映射成 Spring 属性（只映射「非标准」的部分；标准模式什么都不覆盖）。 */
public final class RuntimeConfigProperties {
    private RuntimeConfigProperties() {}

    public static Map<String, Object> toProperties(RuntimeConfig c, Path home) {
        Map<String, Object> p = new LinkedHashMap<>();
        if ("redis".equals(c.cache.mode)) {
            p.put("callfans.cache.mode", "redis");
            p.put("spring.data.redis.host", c.cache.host);
            if (c.cache.port != null) p.put("spring.data.redis.port", c.cache.port);
            if (c.cache.database != null) p.put("spring.data.redis.database", c.cache.database);
            if (c.cache.password != null && !c.cache.password.isEmpty()) p.put("spring.data.redis.password", c.cache.password);
            p.put("spring.data.redis.ssl.enabled", Boolean.TRUE.equals(c.cache.ssl));
        }
        if ("xxl".equals(c.job.mode)) {
            RuntimeConfig.Job j = c.job;
            p.put("callfans.job.mode", "xxl");
            p.put("callfans.job.admin.addresses", j.adminAddresses);
            // 默认值 callfans-admin 是容器服务名，本机无意义；留空让 XXL 执行器自动取本机 IP
            p.put("callfans.job.executor.ip", j.executorIp == null ? "" : j.executorIp);
            if (j.executorPort != null) p.put("callfans.job.executor.port", j.executorPort);
            if (j.appname != null && !j.appname.isEmpty()) p.put("callfans.job.executor.appname", j.appname);
            String app = j.appname != null && !j.appname.isEmpty() ? j.appname : "callfans-lite";
            // 默认日志目录 /app/logs 在桌面版不可写
            p.put("callfans.job.executor.logpath", home.resolve("logs").resolve("xxl-job").resolve(app).toString());
            p.put("callfans.job.accessToken", j.accessToken == null ? "" : j.accessToken);
            if (j.groupId != null) p.put("callfans.job.groupId", j.groupId);
            if (j.adminUser != null && !j.adminUser.isEmpty() && j.adminPassword != null && !j.adminPassword.isEmpty()) {
                p.put("callfans.job.admin.user", j.adminUser);
                p.put("callfans.job.admin.password", j.adminPassword);
            }
        }
        return p;
    }
}
