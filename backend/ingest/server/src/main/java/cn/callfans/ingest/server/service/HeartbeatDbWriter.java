package cn.callfans.ingest.server.service;

import cn.callfans.ingest.api.dto.req.HeartbeatRequest;
import cn.callfans.ingest.server.dao.mapper.RxDeviceMapper;
import cn.callfans.ingest.server.dao.mapper.RxHeartbeatDailyMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static cn.callfans.ingest.server.config.IngestAsyncConfig.HEARTBEAT_EXECUTOR;

/**
 * 心跳落库写入器。
 *
 * <p>必须独立成 Bean：{@code @Async} / {@code @DS} 依赖 Spring AOP 代理，
 * 同一个 Bean 内部方法自调用不会经过代理，异步与数据源切换会同时失效，
 * 导致心跳时间、来源 IP、客户端自报 IP 都写不进库。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HeartbeatDbWriter {

    private static final int MAX_PROFILE_JSON_LENGTH = 16 * 1024;

    private final RxDeviceMapper deviceMapper;
    private final RxHeartbeatDailyMapper heartbeatDailyMapper;
    private final ObjectMapper objectMapper;

    @Async(HEARTBEAT_EXECUTOR)
    @DS("rx")
    public void update(String deviceId, HeartbeatRequest request, String sourceIp) {
        try {
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            // ★ V7 新增：把客户端毫秒 epoch 转成 LocalDateTime（客户端 lastUploadAt 是 epoch ms）
            LocalDateTime clientLastUploadAt = toLocalDateTimeFromEpochMs(
                    request != null ? request.getLastUploadAt() : null);
            // 设备最近心跳时间 + 来源 IP + 客户端自报 IP / 版本 / 设备档案
            // ★ V7 新增：同时落 nlsConnected / permissionGranted 等健康字段，让平台能实时看到"心跳正常但监听挂了"的设备
            deviceMapper.touchHeartbeat(deviceId, sourceIp,
                    request != null ? request.getLanIp() : null,
                    request != null ? request.getAppVersion() : null,
                    toProfileJson(request),
                    request != null ? request.getPlatformDeviceId() : null,
                    request != null ? request.getNlsConnected() : null,
                    request != null ? request.getPermissionGranted() : null,
                    request != null ? request.getBatteryOptimizationIgnored() : null,
                    request != null ? request.getQueueDepth() : null,
                    request != null ? request.getOldestPendingAgeMs() : null,
                    clientLastUploadAt);
            // 日汇总 upsert + 运行态快照
            heartbeatDailyMapper.upsertDaily(deviceId, LocalDate.now(ZoneOffset.UTC), now, toSnapshot(request));
        } catch (Exception e) {
            log.warn("[HeartbeatDbWriter] device={} DB 更新失败: {}", deviceId, e.getMessage());
        }
    }

    /** 客户端毫秒 epoch ms → LocalDateTime；null 或非法值返回 null */
    private static LocalDateTime toLocalDateTimeFromEpochMs(Long epochMs) {
        if (epochMs == null || epochMs <= 0) {
            return null;
        }
        try {
            return LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(epochMs), ZoneOffset.UTC);
        } catch (Exception ignored) {
            return null;
        }
    }

    private String toProfileJson(HeartbeatRequest request) {
        if (request == null || request.getProfile() == null || request.getProfile().isNull()) {
            return null;
        }
        String json = request.getProfile().toString();
        return json.length() <= MAX_PROFILE_JSON_LENGTH ? json : json.substring(0, MAX_PROFILE_JSON_LENGTH);
    }

    private String toSnapshot(HeartbeatRequest request) {
        if (request == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(request);
        } catch (Exception e) {
            log.warn("[HeartbeatDbWriter] 心跳快照序列化失败: {}", e.getMessage());
            return null;
        }
    }
}
