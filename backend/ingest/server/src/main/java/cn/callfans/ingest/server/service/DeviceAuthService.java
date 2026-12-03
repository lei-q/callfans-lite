package cn.callfans.ingest.server.service;

import cn.callfans.ingest.api.dto.req.RegisterRequest;
import cn.callfans.ingest.api.dto.resp.RegisterResponse;
import cn.callfans.ingest.api.enums.DeviceStatus;
import cn.callfans.ingest.api.enums.ErrorCode;
import cn.callfans.ingest.server.config.IngestProperties;
import cn.callfans.ingest.server.dao.entity.RxDeviceDO;
import cn.callfans.ingest.server.dao.entity.RxDeviceTokenDO;
import cn.callfans.ingest.server.dao.mapper.RxDeviceMapper;
import cn.callfans.ingest.server.dao.mapper.RxDeviceTokenMapper;
import cn.callfans.ingest.server.event.DeviceRegisteredEvent;
import cn.callfans.ingest.server.infra.ConfigCache;
import cn.callfans.ingest.server.infra.DeviceStatusCache;
import com.baomidou.dynamic.datasource.annotation.DS;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * 设备鉴权 / 注册 Service —— 缓存优先版
 *
 * <p>v0.2 免 token：此 Service 仍然注册设备 + 签发 token（保留二期恢复能力），
 * 但鉴权开关关闭时，接收方端点不校验 token。</p>
 *
 * <p>缓存策略：</p>
 * <ul>
 *     <li>设备状态 checkDeviceAllowed → ConfigCache.killswitch 前置 → DeviceStatusCache Caffeine(10s) + Redis + DB 回源</li>
 *     <li>注册 register → Redisson tryLock wait=3s lease=10s 串行化 → 写 DB → DeviceStatusCache.refreshAfterRegister</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeviceAuthService {

    private final RxDeviceMapper deviceMapper;
    private final RxDeviceTokenMapper deviceTokenMapper;
    private final RedissonClient redisson;
    private final ConfigService configService;
    private final DeviceStatusCache deviceStatusCache;
    private final ConfigCache configCache;
    private final IngestProperties properties;
    private final ApplicationEventPublisher eventPublisher;

    /** 注册串行化锁前缀 — 每 deviceId 一把 */
    private static final String LOCK_REGISTER_PREFIX = "rx:lock:register:";
    private static final int LOCK_WAIT_SEC = 3;
    private static final int LOCK_LEASE_SEC = 10;
    private static final String BEARER_PREFIX = "Bearer ";

    /**
     * 设备合法性判定 — 端点层调用（缓存优先，无 DB 直读）
     *
     * @return null = 合法；失败原因字符串：KILLSWITCH / DEVICE_NOT_REGISTERED / DEVICE_DISABLED
     */
    public String checkDeviceAllowed(String deviceId) {
        if (deviceId == null) {
            return "DEVICE_NOT_REGISTERED";
        }

        // 1. 全量 killswitch
        if (configCache.isKillSwitchOn()) {
            // 2. device 黑名单（killswitch 场景下）
            if (configCache.isDeviceBlacklisted(deviceId)) {
                log.warn("[DeviceAuth] killswitch 黑名单拦截 deviceId={}", deviceId);
                return "KILLSWITCH_DEVICE_BLACKLISTED";
            }
        }

        // 3. 设备状态缓存（Caffeine 10s → Redis 30s → DB 回源）
        DeviceStatus status = deviceStatusCache.get(deviceId);
        if (status == null) {
            return "DEVICE_NOT_REGISTERED";
        }
        if (status != DeviceStatus.ACTIVE) {
            return "DEVICE_DISABLED";
        }
        return null;
    }

    /**
     * 校验 Authorization: Bearer &lt;tokenId&gt;。
     *
     * @return null = 通过（或开关关闭）；否则 TOKEN_MISSING / TOKEN_INVALID
     */
    @DS("rx")
    public String verifyToken(String deviceId, String authorizationHeader) {
        if (!properties.getAuth().isTokenVerifyEnabled()) {
            return null;
        }
        if (deviceId == null || deviceId.isBlank()) {
            return "TOKEN_MISSING";
        }
        String tokenId = extractBearer(authorizationHeader);
        if (tokenId == null) {
            return "TOKEN_MISSING";
        }
        RxDeviceTokenDO tok = deviceTokenMapper.selectValid(deviceId, tokenId, LocalDateTime.now(ZoneOffset.UTC));
        if (tok == null) {
            log.warn("[DeviceAuth] token 无效 device={} token={}", deviceId, mask(tokenId));
            return "TOKEN_INVALID";
        }
        return null;
    }

    private static String extractBearer(String authorizationHeader) {
        if (authorizationHeader == null) {
            return null;
        }
        String value = authorizationHeader.trim();
        if (value.length() <= BEARER_PREFIX.length()
                || !value.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            return null;
        }
        String tokenId = value.substring(BEARER_PREFIX.length()).trim();
        return tokenId.isEmpty() ? null : tokenId;
    }

    private static String mask(String tokenId) {
        return tokenId.length() <= 8 ? "***" : tokenId.substring(0, 4) + "***" + tokenId.substring(tokenId.length() - 4);
    }

    /** 注册 / 幂等注册设备 — Redisson 串行化
     * 并发场景下同一 deviceId 只有一个客户端能拿到锁，其他返回 retryable 429。
     */
    @Transactional
    @DS("rx")
    public RegisterResponse register(RegisterRequest req, String sourceIp, String userAgent) {
        String lockKey = LOCK_REGISTER_PREFIX + req.getDeviceId();
        RLock lock = redisson.getLock(lockKey);
        boolean locked = false;
        try {
            locked = lock.tryLock(LOCK_WAIT_SEC, LOCK_LEASE_SEC, TimeUnit.SECONDS);
            if (!locked) {
                log.warn("[DeviceAuth] device={} 注册拿锁超时（{}s），并发冲突", req.getDeviceId(), LOCK_WAIT_SEC);
                // 并发冲突按可重试限流处理，避免客户端收到 500
                throw new RuntimeException(ErrorCode.RATE_LIMITED.getCode());
            }

            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            RxDeviceDO existing = deviceMapper.selectById(req.getDeviceId());
            RxDeviceDO dev;

            if (existing != null) {
                // 已存在：重新激活 + 刷新设备资料 + 更新审计字段
                existing.setStatus(DeviceStatus.ACTIVE.name());
                existing.setLastHeartbeatAt(now);
                existing.setLastIngestIp(sourceIp);
                existing.setLastIngestUa(userAgent);
                applyProfile(existing, req, now);
                deviceMapper.updateById(existing);
                dev = existing;
            } else {
                // 新建
                RxDeviceDO newDev = new RxDeviceDO();
                newDev.setDeviceId(req.getDeviceId());
                newDev.setStatus(DeviceStatus.ACTIVE.name());
                newDev.setFirstRegisteredAt(now);
                newDev.setLastHeartbeatAt(now);
                newDev.setTotalEventsIngested(0L);
                newDev.setTotalEventsRejected(0L);
                newDev.setLastIngestIp(sourceIp);
                newDev.setLastIngestUa(userAgent);
                newDev.setRegisteredBy("api");
                applyProfile(newDev, req, now);
                deviceMapper.insert(newDev);
                dev = newDev;
            }

            // 主动刷新缓存（避免下一次 checkDeviceAllowed 走 DB 回源）
            deviceStatusCache.refreshAfterRegister(dev);

            // 注册成功即代表采集端 App 已起来并联网：把平台设备状态从离线改为在线（事务提交后处理）
            eventPublisher.publishEvent(
                    new DeviceRegisteredEvent(dev.getDeviceId(), dev.getPlatformDeviceId(), sourceIp));

            // 签发/续发 token
            return buildRegisterResponse(dev, issueOrResumeToken(req.getDeviceId()));
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("REGISTER_INTERRUPTED");
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    /**
     * 写入客户端上报的设备资料。空值不覆盖已有信息，避免旧版本客户端清空档案。
     */
    private void applyProfile(RxDeviceDO dev, RegisterRequest req, LocalDateTime now) {
        // 平台设备 ID 是两套设备 ID 的唯一映射，非空才覆盖（旧客户端不传则保持原值）
        if (req.getPlatformDeviceId() != null) {
            dev.setPlatformDeviceId(req.getPlatformDeviceId());
        }
        if (hasText(req.getDeviceName())) {
            dev.setDeviceName(truncate(req.getDeviceName(), 64));
        }
        if (hasText(req.getOs())) {
            dev.setOs(truncate(req.getOs(), 32));
        }
        if (hasText(req.getAppVersion())) {
            dev.setAppVersion(truncate(req.getAppVersion(), 32));
        } else if (hasText(req.getClientVersion())) {
            // 旧版客户端只上报 clientVersion（含 build），兜底写入 appVersion
            dev.setAppVersion(truncate(req.getClientVersion(), 32));
        }
        if (hasText(req.getOsVersion())) {
            dev.setOsVersion(truncate(req.getOsVersion(), 32));
        }
        if (hasText(req.getModel())) {
            dev.setModel(truncate(req.getModel(), 64));
        }
        if (hasText(req.getLanIp())) {
            dev.setLanIp(truncate(req.getLanIp(), 64));
        }
        if (dev.getFirstSeenAt() == null) {
            dev.setFirstSeenAt(toLocalDateTime(req.getFirstSeenAt(), now));
        }
        // 完整设备档案整体存 JSON，避免为稀疏属性建列
        if (req.getProfile() != null && !req.getProfile().isNull()) {
            dev.setProfileJson(truncate(req.getProfile().toString(), MAX_PROFILE_JSON_LENGTH));
        }
    }

    /** 设备档案 JSON 上限 16KB，防御异常超大请求 */
    private static final int MAX_PROFILE_JSON_LENGTH = 16 * 1024;

    private LocalDateTime toLocalDateTime(Long epochMillis, LocalDateTime fallback) {
        if (epochMillis == null || epochMillis <= 0L) {
            return fallback;
        }
        try {
            LocalDateTime value = LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), ZoneOffset.UTC);
            // 客户端时钟异常（未来时间）时回退到服务端时间
            return value.isAfter(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(10)) ? fallback : value;
        } catch (Exception e) {
            return fallback;
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private RxDeviceTokenDO issueOrResumeToken(String deviceId) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        LocalDateTime expiresAt = now.plusDays(90);

        // 重新注册即视为更换凭证：撤销该设备历史 token，避免旧凭证长期有效
        deviceTokenMapper.revokeByDevice(deviceId);

        RxDeviceTokenDO tok = new RxDeviceTokenDO();
        tok.setTokenId(UUID.randomUUID().toString().replace("-", ""));
        tok.setDeviceId(deviceId);
        tok.setJwtId(tok.getTokenId());
        tok.setIssuedAt(now);
        tok.setExpiresAt(expiresAt);
        tok.setRevoked(false);
        deviceTokenMapper.insert(tok);
        return tok;
    }

    private RegisterResponse buildRegisterResponse(RxDeviceDO dev, RxDeviceTokenDO tok) {
        return RegisterResponse.builder()
                .deviceId(dev.getDeviceId())
                .status(dev.getStatus())
                .token(tok.getTokenId())
                // expires_at 统一按 UTC 存储，换算回 Instant 使用同一时区
                .tokenExpiresAt(tok.getExpiresAt().atZone(ZoneOffset.UTC).toInstant())
                .configVersion(configService.getCurrentConfigVersion())
                .platformDeviceId(dev.getPlatformDeviceId())
                .build();
    }
}
