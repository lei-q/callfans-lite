package cn.callfans.ingest.server.infra;

import cn.callfans.ingest.server.config.IngestProperties;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

/**
 * 自研 Lua 令牌桶限流器（infrastructure）
 *
 * <p>三级限流：设备 / IP / 全局。任何一级被拒绝则整体限流。</p>
 *
 * <p>Lua 脚本在 Redis 端原子执行，避免竞态。Key 结构：</p>
 * <pre>
 * rx:tb:g:{deviceId}  — 设备桶
 * rx:tb:i:{ip}        — IP 桶
 * rx:tb:global        — 全局桶
 * </pre>
 *
 * <p>字段：lastTs（上次补充时间戳 ms）、tokens（当前令牌数）、maxTokens（桶容量）、refillMs（补充周期）</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TokenBucketLimiter {

    private static final String KEY_PREFIX_DEVICE = "rx:tb:g:";
    private static final String KEY_PREFIX_IP = "rx:tb:i:";
    private static final String KEY_GLOBAL = "rx:tb:global";

    /**
     * Lua 脚本：令牌桶原子扣减。
     * KEYS[1]  = 桶 key
     * ARGV[1]  = 当前毫秒时间戳
     * ARGV[2]  = 桶容量
     * ARGV[3]  = 每秒补充量（rate）
     * ARGV[4]  = 过期秒数（比 refill 周期长若干倍，自动清理冷桶）
     * 返回 1 = 允许；返回 0 = 拒绝
     */
    private static final String LUA_SCRIPT = """
            local key = KEYS[1]
            local now = tonumber(ARGV[1])
            local maxTokens = tonumber(ARGV[2])
            local ratePerSec = tonumber(ARGV[3])
            local expireSec = tonumber(ARGV[4])

            local bucket = redis.call('HMGET', key, 'lastTs', 'tokens')
            local lastTs = tonumber(bucket[1])
            local tokens = tonumber(bucket[2])

            if lastTs == nil then
                -- 桶不存在，初始化并给满令牌
                redis.call('HMSET', key, 'lastTs', now, 'tokens', maxTokens)
                redis.call('EXPIRE', key, expireSec)
                return 1
            end

            -- 补充令牌
            local deltaMs = now - lastTs
            if deltaMs > 0 then
                local added = math.floor(deltaMs * ratePerSec / 1000)
                if added > 0 then
                    tokens = math.min(maxTokens, tokens + added)
                    redis.call('HMSET', key, 'lastTs', now, 'tokens', tokens)
                    redis.call('EXPIRE', key, expireSec)
                end
            end

            -- 扣减
            if tokens >= 1 then
                redis.call('HINCRBY', key, 'tokens', -1)
                return 1
            else
                return 0
            end
            """;

    private final StringRedisTemplate stringRedisTemplate;
    private final IngestProperties properties;
    private DefaultRedisScript<Long> lua;

    @PostConstruct
    public void init() {
        this.lua = new DefaultRedisScript<>(LUA_SCRIPT, Long.class);
        log.info("[TokenBucketLimiter] 初始化完成：device={}/{}、ip={}/{}、global={}/{}",
                properties.getRateLimit().getDevicePerSec(), properties.getRateLimit().getDeviceBurst(),
                properties.getRateLimit().getIpPerSec(), properties.getRateLimit().getIpBurst(),
                properties.getRateLimit().getGlobalPerSec(), properties.getRateLimit().getGlobalBurst());
    }

    /**
     * 三级联合检查：设备桶 + IP 桶 + 全局桶
     *
     * @return true = 通过；false = 限流（调用方应返回 429）
     */
    public boolean tryAcquire(String deviceId, String clientIp) {
        long now = System.currentTimeMillis();
        return tryOne(KEY_PREFIX_DEVICE + deviceId,
                        properties.getRateLimit().getDevicePerSec(),
                        properties.getRateLimit().getDeviceBurst(), now)
                && tryOne(KEY_PREFIX_IP + clientIp,
                        properties.getRateLimit().getIpPerSec(),
                        properties.getRateLimit().getIpBurst(), now)
                && tryOne(KEY_GLOBAL,
                        properties.getRateLimit().getGlobalPerSec(),
                        properties.getRateLimit().getGlobalBurst(), now);
    }

    /**
     * 仅检查全局桶（心跳等无 deviceId 的调用路径）
     */
    public boolean tryAcquireGlobal() {
        return tryOne(KEY_GLOBAL,
                properties.getRateLimit().getGlobalPerSec(),
                properties.getRateLimit().getGlobalBurst(),
                System.currentTimeMillis());
    }

    private boolean tryOne(String key, int ratePerSec, int maxTokens, long nowMs) {
        // 过期时间：比每秒补充周期长 60 倍，确保有足够空间
        long expireSec = Math.max(60L, 60L * 60); // 至少 60s，通常 1 小时
        List<String> keys = Collections.singletonList(key);
        // 用 StringRedisTemplate 执行：ARGV 以纯 UTF-8 字符串传输，
        // 避免 Redisson 默认编解码器（Kryo）给参数加长度前缀导致 Lua tonumber 解析失败。
        Long result = stringRedisTemplate.execute(
                lua,
                keys,
                String.valueOf(nowMs),
                String.valueOf(maxTokens),
                String.valueOf(ratePerSec),
                String.valueOf(expireSec)
        );
        return result != null && result == 1L;
    }
}
