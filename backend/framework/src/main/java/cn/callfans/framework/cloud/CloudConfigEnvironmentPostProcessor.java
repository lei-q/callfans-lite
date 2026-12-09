package cn.callfans.framework.cloud;

import org.apache.commons.logging.Log;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.Profiles;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 把 {@code cloud.json}（设置页保存的云机平台配置）映射成 {@code callfans.cloud.*} 属性。
 * 文件不存在 / 权限过宽 / 损坏只打 warn（不含内容），按「未配置云机」启动，绝不因此起不来；
 * 只在 lite profile 下生效。已有环境变量 CLOUD_ACCESS_KEY / CLOUD_SECRET_KEY 时不覆盖（运维显式配置优先）。
 */
public class CloudConfigEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {
    public static final String SOURCE_NAME = "callfansCloudConfig";
    private final Log log;

    public CloudConfigEnvironmentPostProcessor(DeferredLogFactory logFactory) {
        this.log = logFactory.getLog(CloudConfigEnvironmentPostProcessor.class);
    }

    @Override
    public int getOrder() { return ConfigDataEnvironmentPostProcessor.ORDER + 6; }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication application) {
        if (!env.acceptsProfiles(Profiles.of("lite"))) return;
        Path home = Paths.get(env.getProperty("callfans.home", System.getProperty("user.home") + "/.callfans"));
        CloudConfigStore store = new CloudConfigStore(home);
        CloudConfigStore.Loaded loaded = store.load();
        switch (loaded.state()) {
            case MISSING -> { return; }
            case INSECURE -> { log.warn("云机平台配置文件权限过宽，已拒绝使用：" + store.file() + "（请执行 chmod 600）"); return; }
            case CORRUPT -> { log.warn("云机平台配置文件无法解析，已忽略：" + store.file()); return; }
            case OK -> { }
        }
        CloudConfigStore.Config c = loaded.config();
        Map<String, Object> p = new LinkedHashMap<>();
        if (c.baseUrl != null && !c.baseUrl.isBlank()) p.put("callfans.cloud.base-url", c.baseUrl.trim());
        if (c.hasCredentials()) {
            p.put("callfans.cloud.access-key", c.accessKey.trim());
            p.put("callfans.cloud.secret-key", c.secretKey.trim());
        }
        // ADB 通道：配置了凭据且打开了开关才启用；保活任务跟着开关走
        boolean adb = c.adbEnabled && c.hasCredentials();
        p.put("callfans.cloud.adb.enabled", String.valueOf(adb));
        p.put("callfans.cloud.adb.keep-alive-job-enabled", String.valueOf(adb));
        env.getPropertySources().addFirst(new MapPropertySource(SOURCE_NAME, p));
        log.info("云机平台：" + (c.hasCredentials() ? "已配置凭据" : "未配置凭据") + "，ADB 通道" + (adb ? "开启" : "关闭") + "（来自 cloud.json）");
    }
}
