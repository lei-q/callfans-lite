package cn.callfans.social.api.config.api.service;

import cn.callfans.social.api.config.api.entities.CacheTask;
import cn.callfans.social.api.config.api.utils.RedisKeyUtils;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.TimeUnit;


public interface CacheService {
    default Long push(RedisTemplate<String, Object> redisTemplate, String cacheKey, Object... args) {
        Object arg = Arrays.stream(args).toArray()[0];
        if (arg instanceof CacheTask cacheTask) {
            redisTemplate.opsForValue().set(RedisKeyUtils.generateCacheKey(cacheTask.getDeviceNum().toString()), cacheTask, 10, TimeUnit.MINUTES);
        }
        String luaScript = "local key = KEYS[1]\n" +
                "local data = ARGV[1]\n" +
                "local maxSize = 50\n" +
                "\n" +
                "local size = redis.call('LLEN', key)\n" +
                "if size < maxSize then\n" +
                "    redis.call('LPUSH', key, data)\n" +
                "else\n" +
                "    redis.call('RPOP', key)\n" +
                "    redis.call('LPUSH', key, data)\n" +
                "end\n" +
                "return redis.call('LLEN', key)";
        DefaultRedisScript<Long> stringDefaultRedisScript = new DefaultRedisScript<>(luaScript, Long.class);
        Long execute = redisTemplate.execute(stringDefaultRedisScript, Collections.singletonList(cacheKey), args);
        return execute;
    }

    default <T, V> void rightPush(RedisTemplate<T, V> redisTemplate, T key, V newCacheTask) {
        redisTemplate.opsForList().rightPush(key, newCacheTask);
    }
}
