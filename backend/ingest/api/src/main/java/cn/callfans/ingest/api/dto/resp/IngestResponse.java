package cn.callfans.ingest.api.dto.resp;

import cn.callfans.ingest.api.enums.BodyQuality;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;

/**
 * POST /v1/notifications/batch 通知事件批次上送响应（契约 §5.3）
 * 核心恒等式：accepted + duplicates + rejected.size() == events.length
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class IngestResponse {

    /** 服务端 schema 版本 */
    private Integer schemaVersion;

    /** 服务端生成的批次 ID（若客户端未携带 batchId，服务端会生成并返回） */
    private String batchId;

    /** 服务端处理时间（ISO-8601 UTC） */
    private Instant processedAt;

    /** 本次入库的事件条数 */
    private Integer accepted;

    /** 与历史 batch 指纹撞重的事件条数（已存在，不重复入库） */
    private Integer duplicates;

    /** 被逐条拒绝的事件明细（字段非法、过期、敏感、批内重复等） */
    private List<RejectedItem> rejected;

    /** 服务端评估的批次整体体质量 */
    private BodyQuality bodyQuality;

    /** 服务端当前 configVersion（客户端按需拉配置） */
    private Integer configVersion;
}
