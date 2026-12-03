package cn.callfans.ingest.server.controller;

import cn.callfans.ingest.api.dto.resp.ConfigResponse;
import cn.callfans.ingest.api.dto.resp.RxResponse;
import cn.callfans.ingest.api.enums.ErrorCode;
import cn.callfans.ingest.server.config.IngestProperties;
import cn.callfans.ingest.server.service.ConfigService;
import cn.callfans.ingest.server.service.DeviceAuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static cn.callfans.ingest.api.constant.IngestConstants.API_PREFIX;

/**
 * 配置拉取端点 — GET /v1/config
 * 支持 ETag / If-None-Match 协商（304 Not Modified），降低客户端流量。
 */
@Slf4j
@RestController
@RequestMapping(API_PREFIX)
@RequiredArgsConstructor
public class ConfigController {

    private final ConfigService configService;
    private final IngestProperties properties;
    private final DeviceAuthService deviceAuthService;

    @GetMapping("/config")
    public ResponseEntity<?> getConfig(
            HttpServletRequest httpRequest,
            HttpServletResponse response) {

        // Killswitch（配置拉取不受 killswitch 影响，否则客户端连恢复都没法做）

        // 恢复链路优先：注册前、重装后 token 丢失都需要能匿名拉配置。
        // 只有显式带 Authorization 头时才校验 token；
        // 带 X-Device-Id 但不带 Authorization 的请求放行（视为 token 丢失，由客户端走重新注册链路）。
        String auth = httpRequest.getHeader("Authorization");
        if (auth != null && !auth.isBlank()) {
            String deviceId = httpRequest.getHeader("X-Device-Id");
            if (deviceId != null && !deviceId.isBlank()) {
                if (deviceAuthService.verifyToken(deviceId, auth) != null) {
                    return ResponseEntity.status(ErrorCode.TOKEN_INVALID.getHttpStatus())
                            .body(RxResponse.error(ErrorCode.TOKEN_INVALID));
                }
            }
        }

        String ifNoneMatch = httpRequest.getHeader("If-None-Match");
        ConfigResponse cfg = configService.fetchConfig(ifNoneMatch);

        if (cfg == null) {
            // 客户端版本已最新 → 304
            return ResponseEntity.status(304).build();
        }

        response.setHeader("ETag", "v" + cfg.getConfigVersion());
        return ResponseEntity.ok(RxResponse.ok(cfg));
    }
}
