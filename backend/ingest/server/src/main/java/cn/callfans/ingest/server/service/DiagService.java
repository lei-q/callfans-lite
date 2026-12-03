package cn.callfans.ingest.server.service;

import cn.callfans.ingest.api.dto.req.DiagSamplesRequest;
import cn.callfans.ingest.api.enums.ErrorCode;
import cn.callfans.ingest.server.config.IngestProperties;
import cn.callfans.ingest.server.dao.entity.RxDiagSampleDO;
import cn.callfans.ingest.server.dao.mapper.RxDiagSampleMapper;
import com.baomidou.dynamic.datasource.annotation.DS;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * 诊断采样 Service — 默认禁正文
 * 线上默认拒绝非空 samples，只有 killswitch 临时开启时才入库。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DiagService {

    private final RxDiagSampleMapper diagMapper;
    private final IngestProperties properties;

    /**
     * 处理诊断上报
     *
     * @throws ResponseStatusException 禁正文时抛 400 DIAG_NO_SAMPLES；killswitch 关闭且 samples 非空也抛
     */
    @DS("rx")
    public void handleDiag(String deviceId, String batchId, DiagSamplesRequest req) {
        boolean allow = properties.getDiag().isAllowNonEmpty();
        boolean hasSamples = req.getSamples() != null && !req.getSamples().isEmpty();

        if (!allow && hasSamples) {
            // 技术设计 C-07：线上禁正文诊断
            log.info("[DiagService] device={} 诊断禁正文拒绝：{} samples", deviceId, req.getSamples().size());
            throw new ResponseStatusException(
                    org.springframework.http.HttpStatus.valueOf(ErrorCode.DIAG_NO_SAMPLES.getHttpStatus()),
                    ErrorCode.DIAG_NO_SAMPLES.getCode() + ": " + ErrorCode.DIAG_NO_SAMPLES.getMessage()
            );
        }

        if (hasSamples) {
            // killswitch 临时开启时，按样本次数逐条入库
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            for (var node : req.getSamples()) {
                RxDiagSampleDO sample = new RxDiagSampleDO();
                sample.setSampleId(UUID.randomUUID().toString().replace("-", ""));
                sample.setDeviceId(deviceId);
                sample.setBatchId(batchId);
                sample.setSampleType("RAW");
                sample.setPayload(node.toString());
                sample.setSampledAt(now);
                sample.setCreatedAt(now);
                diagMapper.insert(sample);
            }
            log.info("[DiagService] device={} 诊断入库完成：{} samples", deviceId, req.getSamples().size());
        }
    }
}
