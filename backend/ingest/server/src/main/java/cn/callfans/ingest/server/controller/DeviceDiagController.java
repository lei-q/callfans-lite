package cn.callfans.ingest.server.controller;

import cn.callfans.ingest.api.dto.req.DiagSamplesRequest;
import cn.callfans.ingest.api.dto.resp.RxResponse;
import cn.callfans.ingest.api.enums.ErrorCode;
import cn.callfans.ingest.server.infra.ConfigCache;
import cn.callfans.ingest.server.service.DeviceAuthService;
import cn.callfans.ingest.server.service.DiagService;
import cn.callfans.ingest.server.infra.TokenBucketLimiter;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static cn.callfans.ingest.api.constant.IngestConstants.API_PREFIX;

/**
 * 诊断采样端点 — POST /v1/diagnostics/samples（契约 §2 端点总览）
 * 默认禁正文（技术设计 C-07），仅 killswitch 临时开启时接收。
 */
@Slf4j
@RestController
@RequestMapping(API_PREFIX)
@RequiredArgsConstructor
public class DeviceDiagController {

    private final DiagService diagService;
    private final DeviceAuthService deviceAuthService;
    private final TokenBucketLimiter limiter;
    private final ConfigCache configCache;

    @PostMapping("/diagnostics/samples")
    public ResponseEntity<RxResponse<Void>> diagnostics(
            @RequestBody(required = false) DiagSamplesRequest req,
            HttpServletRequest httpRequest) {

        // Killswitch
        if (configCache.isKillSwitchOn()) {
            return ResponseEntity.status(503).body(RxResponse.error(ErrorCode.SERVICE_UNAVAILABLE));
        }

        String deviceId = httpRequest.getHeader("X-Device-Id");

        // 设备鉴权
        String denyReason = deviceAuthService.checkDeviceAllowed(deviceId);
        if (denyReason != null) {
            ErrorCode ec = "DEVICE_DISABLED".equals(denyReason) ? ErrorCode.DEVICE_DISABLED : ErrorCode.DEVICE_NOT_REGISTERED;
            return ResponseEntity.status(ec.getHttpStatus()).body(RxResponse.error(ec));
        }

        // token 鉴权
        if (deviceAuthService.verifyToken(deviceId, httpRequest.getHeader("Authorization")) != null) {
            return ResponseEntity.status(ErrorCode.TOKEN_INVALID.getHttpStatus())
                    .body(RxResponse.error(ErrorCode.TOKEN_INVALID));
        }

        // 限流
        if (!limiter.tryAcquire(deviceId, httpRequest.getRemoteAddr())) {
            return ResponseEntity.status(429).body(RxResponse.error(ErrorCode.RATE_LIMITED));
        }

        // 默认禁正文 — req 为 null 或 samples 为空时视为"仅打招呼"，允许
        DiagSamplesRequest safeReq = req != null ? req : new DiagSamplesRequest();
        diagService.handleDiag(deviceId, null, safeReq);
        return ResponseEntity.ok(RxResponse.ok(null));
    }
}
