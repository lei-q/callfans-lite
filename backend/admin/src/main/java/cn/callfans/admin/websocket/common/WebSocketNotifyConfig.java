package cn.callfans.admin.websocket.common;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

/**
 * 实时通知相关的 Bean 配置。
 * <p>
 * 说明：
 * <ul>
 *   <li>{@link RedisMessageListenerContainer}：Spring Data Redis 默认不会自动装配，
 *       本配置类显式声明一个，供 {@link NotifyRouter} 订阅 {@code ws:notify:*} pattern。</li>
 *   <li>容器本身是轻量级的：没有 listener 注册时不占用线程；
 *       订阅者注册通过 NotifyRouter 的 {@code @PostConstruct} 触发。</li>
 *   <li>taskExecutor 保持默认即可（DefaultManagedAwareThreadFactory 守护线程，1 线程够用，
 *       notify 是低频消息，单例实例串行分发不丢消息）。</li>
 * </ul>
 */
@Configuration
public class WebSocketNotifyConfig {

    @Bean
    public RedisMessageListenerContainer redisMessageListenerContainer(RedisConnectionFactory factory) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(factory);
        return container;
    }
}
