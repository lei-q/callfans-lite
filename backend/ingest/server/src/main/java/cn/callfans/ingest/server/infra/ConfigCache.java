package cn.callfans.ingest.server.infra;

import cn.callfans.ingest.api.dto.resp.ConfigResponse;
import cn.callfans.ingest.server.config.IngestProperties;
import cn.callfans.ingest.server.dao.entity.RxConfigVersionDO;
import cn.callfans.ingest.server.dao.mapper.RxConfigVersionMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBucket;
import org.redisson.api.RTopic;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 配置 + killswitch 两级缓存
 *
 * <p>技术设计 §5.4：</p>
 * <ul>
 *     <li>配置版本 Caffeine 5s 过期：即使广播丢失也会 5s 内自然收敛</li>
 *     <li>killswitch 独立 1s 缓存 —— 秒级生效</li>
 *     <li>Redis 兜底：{@code rx:cfg:current} + {@code rx:cfg:killswitch}</li>
 *     <li>Redisson RTopic {@code rx:cfg:changed} 广播 configVersion 变更</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@DS("rx")
public class ConfigCache {

    private static final String REDIS_KEY_CURRENT = "rx:cfg:current";
    private static final String REDIS_KEY_KILLSWITCH = "rx:cfg:killswitch";
    private static final String TOPIC_CFG_CHANGED = "rx:cfg:changed";

    private final RedissonClient redisson;
    private final RxConfigVersionMapper configMapper;
    private final ObjectMapper objectMapper;
    private final IngestProperties properties;

    /** 配置响应缓存 — 5 秒过期 */
    private final Cache<String, ConfigResponse> configLocal = Caffeine.newBuilder()
            .maximumSize(10)
            .expireAfterWrite(Duration.ofSeconds(5))
            .build();

    /** killswitch 状态缓存 — 1 秒过期 */
    private final Cache<String, KillSwitchState> killswitchLocal = Caffeine.newBuilder()
            .maximumSize(1)
            .expireAfterWrite(Duration.ofSeconds(1))
            .build();

    private RTopic configChangedTopic;

    @PostConstruct
    public void init() {
        configChangedTopic = redisson.getTopic(TOPIC_CFG_CHANGED);
        configChangedTopic.addListener(String.class, (topic, msg) -> {
            log.info("[ConfigCache] 收到配置变更广播: {}", msg);
            configLocal.invalidateAll();
            killswitchLocal.invalidateAll();
        });
        log.info("[ConfigCache] 初始化完成：config 5s + killswitch 1s + RTopic={}", TOPIC_CFG_CHANGED);
    }

    // ========== 配置版本 ==========

    /**
     * 获取当前配置版本号（仅版本号，比完整对象便宜）
     */
    public int getVersion() {
        ConfigResponse resp = getConfig();
        return resp != null && resp.getConfigVersion() != null ? resp.getConfigVersion() : 0;
    }

    /**
     * 拉完整配置（Caffeine → Redis → DB 回源）
     */
    public ConfigResponse getConfig() {
        // 1. Caffeine
        ConfigResponse cached = configLocal.getIfPresent("current");
        if (cached != null) return cached;

        // 2. Redis
        try {
            RBucket<String> bucket = redisson.getBucket(REDIS_KEY_CURRENT);
            String json = bucket.get();
            if (json != null) {
                ConfigResponse resp = objectMapper.readValue(json, ConfigResponse.class);
                configLocal.put("current", resp);
                return resp;
            }
        } catch (Exception e) {
            log.debug("[ConfigCache] Redis 配置读取失败，回源 DB: {}", e.getMessage());
        }

        // 3. DB 回源
        RxConfigVersionDO latest = configMapper.findLatest();
        ConfigResponse resp = buildResponse(latest);

        // 写 Redis + Caffeine
        try {
            redisson.getBucket(REDIS_KEY_CURRENT).set(objectMapper.writeValueAsString(resp));
        } catch (Exception e) {
            log.warn("[ConfigCache] Redis 写入失败: {}", e.getMessage());
        }
        configLocal.put("current", resp);
        return resp;
    }

    /**
     * 主动刷新（发布新配置时调用）
     * 写 DB → 写 Redis → 发 RTopic → 清本地缓存（由订阅者自动重建）
     */
    public void publish(RxConfigVersionDO latest) {
        // 写 Redis
        try {
            ConfigResponse resp = buildResponse(latest);
            redisson.getBucket(REDIS_KEY_CURRENT).set(objectMapper.writeValueAsString(resp));
        } catch (Exception e) {
            log.warn("[ConfigCache] Redis 写入失败: {}", e.getMessage());
        }
        // 广播
        try {
            configChangedTopic.publish("v" + latest.getConfigVersion());
        } catch (Exception e) {
            log.warn("[ConfigCache] 广播失败: {}", e.getMessage());
        }
        // 本机立即清
        configLocal.invalidateAll();
        log.info("[ConfigCache] 配置已发布，version={}", latest.getConfigVersion());
    }

    // ========== Killswitch ==========

    /**
     * 检查 killswitch 是否生效
     * 两级：1s 本地缓存 → Redis → application.yaml 兜底（rx.killswitch 默认 false）
     */
    public boolean isKillSwitchOn() {
        KillSwitchState ks = killswitchLocal.getIfPresent("ks");
        if (ks != null) return ks.enabled;

        try {
            RBucket<String> bucket = redisson.getBucket(REDIS_KEY_KILLSWITCH);
            String json = bucket.get();
            if (json != null) {
                KsRedisValue v = objectMapper.readValue(json, KsRedisValue.class);
                java.util.Set<String> blacklist = v.deviceBlacklist != null
                        ? new java.util.HashSet<>(v.deviceBlacklist) : null;
                KillSwitchState state = new KillSwitchState(v.enabled, blacklist);
                killswitchLocal.put("ks", state);
                return state.enabled;
            }
        } catch (Exception e) {
            log.debug("[ConfigCache] killswitch Redis 读取失败: {}", e.getMessage());
        }

        // 兜底：读 application.yaml 开关
        boolean on = properties.isKillswitch();
        KillSwitchState fallback = new KillSwitchState(on, null);
        killswitchLocal.put("ks", fallback);
        return on;
    }

    /**
     * 检查设备是否被黑名单（killswitch enabled + deviceBlacklist 包含此 deviceId）
     * 仅当 isKillSwitchOn() 为 true 时才需要调用
     */
    public boolean isDeviceBlacklisted(String deviceId) {
        KillSwitchState ks = killswitchLocal.getIfPresent("ks");
        if (ks == null) return false;
        return ks.deviceBlacklist != null && ks.deviceBlacklist.contains(deviceId);
    }

    /**
     * 主动写 killswitch（运维侧调用）
     */
    public void setKillSwitch(boolean enabled, java.util.List<String> deviceBlacklist) {
        try {
            KsRedisValue v = new KsRedisValue(enabled, deviceBlacklist);
            redisson.getBucket(REDIS_KEY_KILLSWITCH).set(objectMapper.writeValueAsString(v));
            configChangedTopic.publish("killswitch");
        } catch (Exception e) {
            log.warn("[ConfigCache] killswitch 写入失败: {}", e.getMessage());
        }
        killswitchLocal.invalidateAll();
    }

    // ========== 辅助 ==========

    private ConfigResponse buildResponse(RxConfigVersionDO latest) {
        if (latest == null) {
            return ConfigResponse.builder()
                    .schemaVersion(1).configVersion(0)
                    .upgradeRequired(false).aesEnabled(true).sensitiveDictVersion(1)
                    .build();
        }
        JsonNode clientConfig = null;
        if (latest.getConfigJson() != null) {
            try {
                clientConfig = objectMapper.readTree(latest.getConfigJson());
            } catch (Exception e) {
                log.debug("[ConfigCache] configJson 解析失败: {}", e.getMessage());
            }
        }
        return ConfigResponse.builder()
                .schemaVersion(latest.getSchemaVersion())
                .configVersion(latest.getConfigVersion())
                .upgradeRequired(latest.getUpgradeRequired())
                .minAppVersion(latest.getMinAppVersion())
                .aesEnabled(latest.getAesEnabled())
                .sensitiveDictVersion(latest.getSensitiveDictVersion())
                .clientConfig(clientConfig)
                .build();
    }

    @lombok.Data
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class KsRedisValue {
        private boolean enabled;
        private java.util.List<String> deviceBlacklist;
    }

    @lombok.Data
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class KillSwitchState {
        private boolean enabled;
        private java.util.Set<String> deviceBlacklist;
    }
}
