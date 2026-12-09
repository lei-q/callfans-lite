package cn.callfans.framework.cache.lite;

import org.apache.commons.logging.Log;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 缓存模式开关：
 * <pre>
 * callfans.cache.mode = redis   （默认）不做任何事，沿用 spring.data.redis.* 指向的外部 Redis（高性能模式）
 * callfans.cache.mode = local   启动内置 Redis 兼容进程，并把 spring.data.redis.host/port/password 指向它
 * </pre>
 * 因为 backend 本来就通过 spring.data.redis.* 连接（RedisConfig、Redisson 都读它），所以<b>业务代码里约 530 处 redisTemplate 调用不需要改</b>，
 * 切换只是配置。此处在应用上下文创建之前执行，保证任何 Redis / Redisson Bean 创建时地址已就绪。
 * <p>
 * 可选配置：callfans.home（默认 ~/.callfans）、callfans.cache.local.binary、.dir、.port、.persist（默认 true）。
 */
public class LiteRedisEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {
    static final String SOURCE_NAME = "callfansLiteRedis";
    private final Log log;

    public LiteRedisEnvironmentPostProcessor(DeferredLogFactory logFactory) {
        this.log = logFactory.getLog(LiteRedisEnvironmentPostProcessor.class);
    }

    @Override
    public int getOrder() {
        // 必须在 application.yaml 等配置加载之后，才能读到 callfans.cache.*
        return ConfigDataEnvironmentPostProcessor.ORDER + 10;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication application) {
        String mode = env.getProperty("callfans.cache.mode", "redis");
        if (!"local".equalsIgnoreCase(mode)) {
            if (!"redis".equalsIgnoreCase(mode)) {
                throw new IllegalStateException("callfans.cache.mode 只能是 local 或 redis，当前：" + mode);
            }
            return;
        }
        Path home = Paths.get(env.getProperty("callfans.home", System.getProperty("user.home") + "/.callfans"));
        boolean win = System.getProperty("os.name", "").toLowerCase().contains("win");
        Path binary = Paths.get(env.getProperty("callfans.cache.local.binary",
                home.resolve("runtime/redis").resolve(win ? "redis-server.exe" : "redis-server").toString()));
        Path dir = Paths.get(env.getProperty("callfans.cache.local.dir", home.resolve("cache").toString()));
        int port = env.getProperty("callfans.cache.local.port", Integer.class, 0);
        boolean persist = env.getProperty("callfans.cache.local.persist", Boolean.class, true);

        EmbeddedRedis redis = EmbeddedRedis.startOnce(log, binary, dir, port, persist);

        Map<String, Object> props = new LinkedHashMap<>();
        props.put("spring.data.redis.host", redis.host());
        props.put("spring.data.redis.port", redis.port());
        props.put("spring.data.redis.password", redis.password());
        // 放到最前，覆盖 yaml / 环境变量里的 REDIS_HOST、REDIS_PORT
        env.getPropertySources().addFirst(new MapPropertySource(SOURCE_NAME, props));
    }
}
