package cn.callfans.ingest.server.controller;

import cn.callfans.ingest.api.constant.IngestConstants;
import cn.callfans.ingest.api.dto.req.RegisterRequest;
import cn.callfans.ingest.api.dto.resp.RxResponse;
import cn.callfans.ingest.api.dto.resp.RegisterResponse;
import cn.callfans.ingest.api.enums.ErrorCode;
import cn.callfans.ingest.server.infra.ClientIpResolver;
import cn.callfans.ingest.server.infra.ConfigCache;
import cn.callfans.ingest.server.service.DeviceAuthService;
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
 * 设备注册端点 — POST /v1/device/register（契约 §2 端点总览）
 *
 * <p>幂等注册：已存在设备返回现有记录 + 续发 token；不存在则新建。</p>
 */
@Slf4j
@RestController
@RequestMapping(API_PREFIX + "/device")
@RequiredArgsConstructor
public class DeviceRegisterController {

    private final DeviceAuthService deviceAuthService;
    private final TokenBucketLimiter limiter;
    private final ConfigCache configCache;
    /** 平台设备 ID 兜底绑定扩展点；未装配实现时为 null */
    private final ObjectProvider<PlatformDeviceIdResolver> platformDeviceIdResolver;

    @PostMapping("/register")
    public ResponseEntity<RxResponse<RegisterResponse>> register(
            @Valid @RequestBody RegisterRequest req,
            HttpServletRequest httpRequest) {

        // Killswitch
        if (configCache.isKillSwitchOn()) {
            return ResponseEntity.status(503).body(RxResponse.error(ErrorCode.SERVICE_UNAVAILABLE));
        }

        // body.deviceId 与 X-Device-Id 头一致性校验（与事件上送保持同一规范）
        String headerDeviceId = httpRequest.getHeader(IngestConstants.HEADER_DEVICE_ID);
        if (headerDeviceId != null && !headerDeviceId.isBlank() && !headerDeviceId.equals(req.getDeviceId())) {
            log.warn("[DeviceRegister] deviceId 不一致：header={} body={}", headerDeviceId, req.getDeviceId());
            return ResponseEntity.status(403).body(RxResponse.error(ErrorCode.DEVICE_ID_MISMATCH));
        }

        // schemaVersion 校验（与事件上送保持同一规范）
        if (req.getSchemaVersion() != null && req.getSchemaVersion() != IngestConstants.SCHEMA_VERSION) {
            log.warn("[DeviceRegister] schemaVersion 不支持：{}", req.getSchemaVersion());
            return ResponseEntity.status(400).body(RxResponse.error(ErrorCode.SCHEMA_UNSUPPORTED));
        }

        String clientIp = ClientIpResolver.resolve(httpRequest);

        // 设备桶 + IP 桶联合限流
        if (!limiter.tryAcquire(req.getDeviceId(), clientIp)) {
            return ResponseEntity.status(429).body(RxResponse.error(ErrorCode.RATE_LIMITED));
        }

        RegisterResponse resp = deviceAuthService.register(req, clientIp, httpRequest.getHeader("User-Agent"));
        bindPlatformDeviceIdIfAbsent(resp, clientIp);
        log.info("[DeviceRegister] device={} status={} platformDeviceId={}",
                resp.getDeviceId(), resp.getStatus(), resp.getPlatformDeviceId());
        return ResponseEntity.ok(RxResponse.ok(resp));
    }

    /**
     * 客户端未上报平台设备 ID 时，按本次注册的来源 IP 兜底绑定，并把结果回写到响应。
     *
     * <p>必须在 {@link DeviceAuthService#register} 事务提交之后执行：绑定要读业务库
     * {@code mobile_device} 并写 {@code rx_device}，与注册事务不在同一数据源。</p>
     */
    private void bindPlatformDeviceIdIfAbsent(RegisterResponse resp, String clientIp) {
        if (resp.getPlatformDeviceId() != null) {
            return;
        }
        PlatformDeviceIdResolver resolver = platformDeviceIdResolver.getIfAvailable();
        if (resolver == null) {
            return;
        }
        Long platformDeviceId = resolver.bindByIp(resp.getDeviceId(), clientIp);
        if (platformDeviceId != null) {
            resp.setPlatformDeviceId(platformDeviceId);
        }
    }
}
