package cn.callfans.ingest.server.controller;

import cn.callfans.ingest.api.dto.req.HeartbeatRequest;
import cn.callfans.ingest.api.dto.resp.HeartbeatResponse;
import cn.callfans.ingest.api.dto.resp.RxResponse;
import cn.callfans.ingest.api.enums.ErrorCode;
import cn.callfans.ingest.server.infra.ClientIpResolver;
import cn.callfans.ingest.server.infra.ConfigCache;
import cn.callfans.ingest.server.service.DeviceAuthService;
import cn.callfans.ingest.server.service.HeartbeatService;
import cn.callfans.ingest.server.service.spi.PlatformDeviceIdResolver;
import cn.callfans.ingest.server.infra.TokenBucketLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static cn.callfans.ingest.api.constant.IngestConstants.API_PREFIX;

/**
 * 心跳端点 — POST /v1/device/heartbeat（契约 §2 端点总览）
 * 5 分钟内重复心跳静默返回 204 No Content。
 */
@Slf4j
@RestController
@RequestMapping(API_PREFIX + "/device")
@RequiredArgsConstructor
public class DeviceHeartbeatController {

    private final HeartbeatService heartbeatService;
    private final DeviceAuthService deviceAuthService;
    private final TokenBucketLimiter limiter;
    private final ConfigCache configCache;
    /** 平台设备 ID 兜底绑定扩展点；未装配实现时为 null */
    private final ObjectProvider<PlatformDeviceIdResolver> platformDeviceIdResolver;

    @PostMapping("/heartbeat")
    public ResponseEntity<RxResponse<HeartbeatResponse>> heartbeat(
            @RequestBody(required = false) HeartbeatRequest req,
            HttpServletRequest httpRequest) {

        // Killswitch
        if (configCache.isKillSwitchOn()) {
            return ResponseEntity.status(503).body(RxResponse.<HeartbeatResponse>error(ErrorCode.SERVICE_UNAVAILABLE));
        }

        String deviceId = httpRequest.getHeader("X-Device-Id");

        // 设备鉴权
        String denyReason = deviceAuthService.checkDeviceAllowed(deviceId);
        if (denyReason != null) {
            ErrorCode ec = "DEVICE_DISABLED".equals(denyReason) ? ErrorCode.DEVICE_DISABLED : ErrorCode.DEVICE_NOT_REGISTERED;
            return ResponseEntity.status(ec.getHttpStatus()).body(RxResponse.<HeartbeatResponse>error(ec));
        }

        // token 鉴权
        if (deviceAuthService.verifyToken(deviceId, httpRequest.getHeader("Authorization")) != null) {
            return ResponseEntity.status(ErrorCode.TOKEN_INVALID.getHttpStatus())
                    .body(RxResponse.<HeartbeatResponse>error(ErrorCode.TOKEN_INVALID));
        }

        // 限流（仅全局桶 — 心跳频率相对上送更宽松）
        if (!limiter.tryAcquireGlobal()) {
            return ResponseEntity.status(429).body(RxResponse.<HeartbeatResponse>error(ErrorCode.RATE_LIMITED));
        }

        String clientIp = ClientIpResolver.resolve(httpRequest);
        boolean effective = heartbeatService.handleHeartbeat(deviceId, req, clientIp);
        if (!effective) {
            // 5 分钟内重复心跳 — 静默 204
            return ResponseEntity.status(204).build();
        }
        return ResponseEntity.ok(RxResponse.ok(HeartbeatResponse.builder()
                .platformDeviceId(resolvePlatformDeviceId(deviceId, clientIp))
                .build()));
    }

    /**
     * 老版本客户端只在安装时注册一次，之后只有心跳；未绑定时按来源 IP 兜底绑定并回传平台设备 ID。
     * 心跳事务已提交，可安全跨数据源读写。
     */
    private Long resolvePlatformDeviceId(String deviceId, String clientIp) {
        PlatformDeviceIdResolver resolver = platformDeviceIdResolver.getIfAvailable();
        if (resolver == null) {
            return null;
        }
        return resolver.bindByIp(deviceId, clientIp);
    }
}
