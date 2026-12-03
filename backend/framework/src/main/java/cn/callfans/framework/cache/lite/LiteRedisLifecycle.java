package cn.callfans.framework.cache.lite;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/** 让内置 Redis 在 Spring 容器里所有组件停止之后才关闭（SmartLifecycle 最低 phase，最后停止）。 */
@Component
@ConditionalOnProperty(name = "callfans.cache.mode", havingValue = "local")
public class LiteRedisLifecycle implements SmartLifecycle {
    private volatile boolean running;

    @Override public void start() {
        EmbeddedRedis r = EmbeddedRedis.current();
        if (r != null) r.bindToLifecycle();
        running = true;
    }

    @Override public void stop() {
        running = false;
        EmbeddedRedis r = EmbeddedRedis.current();
        if (r != null) r.close();
    }

    @Override public boolean isRunning() { return running; }

    @Override public int getPhase() { return Integer.MIN_VALUE; }
}
