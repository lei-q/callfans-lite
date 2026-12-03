package cn.callfans.ingest.server.controller;

import cn.callfans.ingest.api.dto.req.NotifyEventsRequest;
import cn.callfans.ingest.api.dto.resp.IngestResponse;
import cn.callfans.ingest.api.dto.resp.RxResponse;
import cn.callfans.ingest.api.enums.ErrorCode;
import cn.callfans.ingest.server.infra.ClientIpResolver;
import cn.callfans.ingest.server.infra.ConfigCache;
import cn.callfans.ingest.server.service.DeviceAuthService;
import cn.callfans.ingest.server.service.IngestService;
import cn.callfans.ingest.server.infra.TokenBucketLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static cn.callfans.ingest.api.constant.IngestConstants.API_PREFIX;

/**
 * 通知事件批次上送端点 — POST /v1/notify/events（契约 §2 端点总览）
 * 接收方核心业务入口，处理幂等 + 指纹 + 敏感词 + 批量入库。
 */
@Slf4j
@RestController
@RequestMapping(API_PREFIX + "/notify")
@RequiredArgsConstructor
public class NotificationBatchController {

    private final IngestService ingestService;
    private final DeviceAuthService deviceAuthService;
    private final TokenBucketLimiter limiter;
    private final ConfigCache configCache;

    @PostMapping("/events")
    public ResponseEntity<RxResponse<IngestResponse>> batch(
            @Valid @RequestBody NotifyEventsRequest req,
            HttpServletRequest httpRequest) {

        // Killswitch
        if (configCache.isKillSwitchOn()) {
            return ResponseEntity.status(503).body(RxResponse.error(ErrorCode.SERVICE_UNAVAILABLE));
        }

        String clientIp = ClientIpResolver.resolve(httpRequest);
        String headerDeviceId = httpRequest.getHeader("X-Device-Id");

        // body.deviceId 与头一致性校验
        if (headerDeviceId == null || !headerDeviceId.equals(req.getDeviceId())) {
            log.warn("[NotificationBatch] deviceId 不一致：header={} body={}", headerDeviceId, req.getDeviceId());
            return ResponseEntity.status(403).body(RxResponse.error(ErrorCode.DEVICE_ID_MISMATCH));
        }

        // schemaVersion 校验
        if (req.getSchemaVersion() != null && req.getSchemaVersion() != 1) {
            return ResponseEntity.status(400).body(RxResponse.error(ErrorCode.SCHEMA_UNSUPPORTED));
        }

        // 设备鉴权（注册表 + ACTIVE）
        String denyReason = deviceAuthService.checkDeviceAllowed(req.getDeviceId());
        if (denyReason != null) {
            ErrorCode ec = "DEVICE_DISABLED".equals(denyReason) ? ErrorCode.DEVICE_DISABLED : ErrorCode.DEVICE_NOT_REGISTERED;
            return ResponseEntity.status(ec.getHttpStatus()).body(RxResponse.error(ec));
        }

        // token 鉴权（rx.auth.token-verify-enabled）
        if (deviceAuthService.verifyToken(req.getDeviceId(), httpRequest.getHeader("Authorization")) != null) {
            return ResponseEntity.status(ErrorCode.TOKEN_INVALID.getHttpStatus())
                    .body(RxResponse.error(ErrorCode.TOKEN_INVALID));
        }

        // 限流
        if (!limiter.tryAcquire(req.getDeviceId(), clientIp)) {
            return ResponseEntity.status(429).body(RxResponse.error(ErrorCode.RATE_LIMITED));
        }

        // 核心业务
        IngestResponse resp = ingestService.ingest(req, clientIp, httpRequest.getHeader("User-Agent"));
        return ResponseEntity.ok(RxResponse.ok(resp));
    }
}
