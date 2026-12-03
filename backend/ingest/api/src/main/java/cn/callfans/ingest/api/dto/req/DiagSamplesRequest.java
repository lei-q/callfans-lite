package cn.callfans.ingest.api.dto.req;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * POST /v1/devices/diagnostics 诊断采样请求（契约 §4.2）
 * <p>
 * 注意：技术设计硬约束 C-07「诊断禁正文」——即线上默认拒绝非空 samples，
 * 只有当管理员通过 killswitch 临时开启、且 header 明确携带 X-Diag-Mode 时才接收。
 * 否则一律返回 400 DIAG_NO_SAMPLES。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DiagSamplesRequest {

    /** 诊断样本列表（默认禁止非空值） */
    private List<JsonNode> samples;
}
