package cn.callfans.ingest.server.service;

import cn.callfans.ingest.api.dto.req.HeartbeatRequest;
import cn.callfans.ingest.server.config.IngestProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.time.Duration;

import static cn.callfans.ingest.api.constant.IngestConstants.HB_KEY_PREFIX;

/**
 * 心跳 Service — 5 分钟静默 + Redis 快速判定 + DB 日汇总
 *
 * <p>逻辑：Redis SET NX EX 300 — key 已存在 = 5 分钟内重复心跳，静默返回 204；
 * key 不存在 = 新心跳，更新 device + upsert 日汇总。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HeartbeatService {

    private final RedissonClient redisson;
    private final IngestProperties properties;
    private final HeartbeatDbWriter dbWriter;

    /**
     * 处理心跳
     *
     * @param request 客户端上报的运行态（可为空）
     * @return true = 有效心跳（首次/超过静默间隔）；false = 静默重复（5 分钟内）
     */
    public boolean handleHeartbeat(String deviceId, HeartbeatRequest request, String sourceIp) {
        String key = HB_KEY_PREFIX + deviceId;
        RBucket<String> bucket = redisson.getBucket(key);

        // SET NX EX — 原子化判定首次还是重复
        boolean firstTime = bucket.setIfAbsent("1",
                Duration.ofSeconds(properties.getHeartbeat().getTtlSeconds()));

        if (!firstTime) {
            // 5 分钟内重复心跳，静默
            if (log.isTraceEnabled()) {
                log.trace("[HeartbeatService] device={} 心跳静默（5 分钟内已上报）", deviceId);
            }
            return false;
        }

        // 有效心跳 — 跨 Bean 调用，命中 @Async / @DS 代理
        dbWriter.update(deviceId, request, sourceIp);
        return true;
    }
}
