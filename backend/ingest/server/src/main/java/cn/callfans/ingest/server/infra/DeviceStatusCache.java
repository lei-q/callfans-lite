package cn.callfans.ingest.server.infra;

import cn.callfans.ingest.api.enums.DeviceStatus;
import cn.callfans.ingest.server.config.IngestProperties;
import cn.callfans.ingest.server.dao.entity.RxDeviceDO;
import cn.callfans.ingest.server.dao.mapper.RxDeviceMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBucket;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * 设备状态两级缓存 — Caffeine（本地挡 99% 读）+ Redis（分布式真相源）
 *
 * <p>技术设计 §5.1 第 4 点：</p>
 * <ul>
 *     <li>Caffeine: {@code deviceId → status}，expireAfterWrite=10s，maximumSize=100_000</li>
 *     <li>Redis: {@code rx:cfg:device:{deviceId} → status}（DB 真相源的二级快照）</li>
 *     <li>禁用/恢复设备时通过 Redisson {@code rx:device:changed} RTopic 广播失效，秒级收敛</li>
 *     <li>缓存只为省 DB 读，不承担身份认证职责 —— 最终状态以 DB 为准</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@DS("rx")
public class DeviceStatusCache {

    private static final String REDIS_KEY_PREFIX = "rx:cfg:device:";
    private static final String TOPIC_DEVICE_CHANGED = "rx:device:changed";
    private static final Duration REDIS_TTL = Duration.ofSeconds(30);

    private final RedissonClient redisson;
    private final RxDeviceMapper deviceMapper;
    private final IngestProperties properties;

    /** 本地热点：最多 10 万设备，10 秒过期 */
    private final Cache<String, DeviceStatus> localCache = Caffeine.newBuilder()
            .maximumSize(100_000)
            .expireAfterWrite(Duration.ofSeconds(10))
            .build();

    private RTopic deviceChangedTopic;

    @PostConstruct
    public void init() {
        deviceChangedTopic = redisson.getTopic(TOPIC_DEVICE_CHANGED);
        // 订阅其他实例的失效广播 —— 本实例直接在本地清
        deviceChangedTopic.addListener(String.class, (topic, deviceId) -> {
            log.info("[DeviceStatusCache] 收到失效广播: {}", deviceId);
            invalidate(deviceId);
        });
        log.info("[DeviceStatusCache] 初始化完成，本地缓存 10s / 100k + RTopic={}", TOPIC_DEVICE_CHANGED);
    }

    /**
     * 读设备状态 —— Caffeine → Redis → DB
     *
     * @return 设备的有效状态（可能是 null，表示设备不存在）
     */
    public DeviceStatus get(String deviceId) {
        // 1. Caffeine 本地命中
        DeviceStatus cached = localCache.getIfPresent(deviceId);
        if (cached != null) {
            return cached; // ACTIVE / DISABLED / PENDING / null（NOT_FOUND 也缓存）
        }

        // 2. Redis 二级命中
        String redisStatus = readRedis(deviceId);
        if (redisStatus != null) {
            DeviceStatus ds = DeviceStatus.valueOf(redisStatus);
            localCache.put(deviceId, ds);
            return ds;
        }

        // 3. DB 回源
        RxDeviceDO dev = deviceMapper.selectById(deviceId);
        DeviceStatus status = dev == null ? null : DeviceStatus.valueOf(dev.getStatus());

        // 写 Redis + Caffeine
        writeRedis(deviceId, dev);
        localCache.put(deviceId, status);
        return status;
    }

    /** 设备是否 ACTIVE（快速判定，走 get 的全部链路） */
    public boolean isActive(String deviceId) {
        DeviceStatus s = get(deviceId);
        return s == DeviceStatus.ACTIVE;
    }

    /**
     * 主动失效 —— 设备状态变更时调用（禁用/恢复/删除）
     * 本机清 Caffeine + Redis，然后广播给其他实例
     */
    public void invalidate(String deviceId) {
        if (deviceId == null) return;
        localCache.invalidate(deviceId);
        redisson.getBucket(REDIS_KEY_PREFIX + deviceId).delete();
        try {
            deviceChangedTopic.publish(deviceId);
        } catch (Exception e) {
            log.warn("[DeviceStatusCache] 广播失败: {}", e.getMessage());
        }
    }

    /**
     * 直接刷新缓存 —— 注册成功后主动写，避免第一次读回源 DB
     */
    public void refreshAfterRegister(RxDeviceDO dev) {
        if (dev == null) return;
        DeviceStatus status = DeviceStatus.valueOf(dev.getStatus());
        localCache.put(dev.getDeviceId(), status);
        writeRedis(dev.getDeviceId(), dev);
    }

    // ========== Redis 辅助 ==========

    private String readRedis(String deviceId) {
        RBucket<String> bucket = redisson.getBucket(REDIS_KEY_PREFIX + deviceId);
        return bucket.get();
    }

    private void writeRedis(String deviceId, RxDeviceDO dev) {
        RBucket<String> bucket = redisson.getBucket(REDIS_KEY_PREFIX + deviceId);
        if (dev == null) {
            // 设备不存在 —— 写 NOT_FOUND 哨兵，避免缓存穿透
            bucket.set("__NOT_FOUND__", REDIS_TTL.toSeconds(), TimeUnit.SECONDS);
        } else {
            bucket.set(dev.getStatus(), REDIS_TTL.toSeconds(), TimeUnit.SECONDS);
        }
    }
}
