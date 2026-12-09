package cn.callfans.framework.runtime;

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
 * 读取 {@code <callfans.home>/config/runtime.json}（高性能模式设置页保存的配置），把「外部 Redis」「XXL-JOB」映射成 Spring 属性。
 * <ul>
 *   <li>文件不存在 / 权限过宽 / 内容损坏：只打 warn（不含内容），按标准模式启动——绝不因配置问题让应用起不来。</li>
 *   <li>只在 lite profile 下生效（可用 callfans.runtime.config.enabled 显式开关），避免开发/服务器环境被本机文件改配置。</li>
 *   <li>顺序早于 {@link cn.callfans.framework.cache.lite.LiteRedisEnvironmentPostProcessor}：cache.mode=redis 时它什么都不做，沿用这里注入的 spring.data.redis.*。</li>
 * </ul>
 * 同时写入 {@code callfans.runtime.applied-fingerprint}（本次启动实际采用的配置指纹）与 {@code callfans.runtime.config-state}，供设置页判断「待重启生效」。
 */
public class RuntimeConfigEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {
    public static final String SOURCE_NAME = "callfansRuntimeConfig";
    public static final String APPLIED_FINGERPRINT = "callfans.runtime.applied-fingerprint";
    public static final String CONFIG_STATE = "callfans.runtime.config-state";

    private final Log log;

    public RuntimeConfigEnvironmentPostProcessor(DeferredLogFactory logFactory) {
        this.log = logFactory.getLog(RuntimeConfigEnvironmentPostProcessor.class);
    }

    @Override
    public int getOrder() { return ConfigDataEnvironmentPostProcessor.ORDER + 5; }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication application) {
        Path home = Paths.get(env.getProperty("callfans.home", System.getProperty("user.home") + "/.callfans"));
        boolean enabled = env.containsProperty("callfans.runtime.config.enabled")
                ? Boolean.parseBoolean(env.getProperty("callfans.runtime.config.enabled"))
                : env.acceptsProfiles(Profiles.of("lite"));
        Map<String, Object> props = new LinkedHashMap<>();
        RuntimeConfig applied = new RuntimeConfig();
        String state = "DISABLED";
        if (enabled) {
            RuntimeConfigStore store = new RuntimeConfigStore(home);
            RuntimeConfigStore.Loaded loaded;
            try {
                loaded = store.load();
            } catch (RuntimeException e) { // load 本身不抛，兜底
                loaded = new RuntimeConfigStore.Loaded(RuntimeConfigStore.State.CORRUPT, new RuntimeConfig());
            }
            state = loaded.state().name();
            switch (loaded.state()) {
                case MISSING -> { }
                case INSECURE -> log.warn("高性能模式配置文件权限过宽，已拒绝使用并按标准模式启动：" + store.file() + "（请执行 chmod 600）");
                case CORRUPT -> log.warn("高性能模式配置文件无法解析，已按标准模式启动：" + store.file());
                case OK -> {
                    RuntimeConfig c = loaded.config();
                    String problem = problem(c);
                    if (problem != null) {
                        log.warn("高性能模式配置不合法（" + problem + "），已按标准模式启动");
                        state = "CORRUPT";
                    } else {
                        applied = c;
                        props.putAll(RuntimeConfigProperties.toProperties(c, home));
                    }
                }
            }
            if (!props.isEmpty()) {
                log.info("高性能模式：缓存=" + applied.cache.mode + "，定时=" + applied.job.mode + "，数据库=" + applied.db.mode + "，存储=" + applied.storage.mode + "（来自 runtime.json）");
            }
        }
        props.put(APPLIED_FINGERPRINT, RuntimeConfigService.fingerprint(applied));
        props.put(CONFIG_STATE, state);
        env.getPropertySources().addFirst(new MapPropertySource(SOURCE_NAME, props));
    }

    /** 校验失败的原因（不含取值）；null 表示可用。 */
    static String problem(RuntimeConfig c) {
        try {
            RuntimeConfigValidator.cache(c.cache);
            RuntimeConfigValidator.job(c.job);
            RuntimeConfigValidator.db(c.db);
            RuntimeConfigValidator.storage(c.storage);
            if ("mysql".equals(c.db.mode) && RuntimeConfigValidator.isBlank(c.db.host)) return "数据库主机未填写";
            if ("minio".equals(c.storage.mode) && RuntimeConfigValidator.isBlank(c.storage.endpoint)) return "存储地址未填写";
            return null;
        } catch (RuntimeConfigException e) {
            return e.getMessage();
        }
    }
}
