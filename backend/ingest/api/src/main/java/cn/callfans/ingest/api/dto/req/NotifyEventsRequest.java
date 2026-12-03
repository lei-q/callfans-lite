package cn.callfans.ingest.api.dto.req;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

import static cn.callfans.ingest.api.constant.IngestConstants.*;

/**
 * POST /v1/notifications/batch 通知事件批次上送请求体（契约 §3.2）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class NotifyEventsRequest {

    /** 客户端 schema 版本，当前必须 == SCHEMA_VERSION */
    private Integer schemaVersion;

    /** 设备 ID（和 X-Device-Id 头做一致性校验） */
    @NotBlank(message = "deviceId 不能为空")
    @Pattern(regexp = DEVICE_ID_REGEX, message = "deviceId 必须为 32 位小写 hex")
    private String deviceId;

    /** 批次唯一 ID（UUIDv4 去掉连字符） */
    @NotBlank(message = "batchId 不能为空")
    @Pattern(regexp = BATCH_ID_REGEX, message = "batchId 必须为 32 位小写 hex")
    private String batchId;

    /** 客户端上报的批次创建时间（epoch ms） */
    private Long batchCreatedAt;

    /** 客户端 App 版本 */
    private String appVersion;

    /** 客户端上报的事件条数（供服务端指纹快速校验） */
    private Integer eventCount;

    /** 事件数组，最少 1 条，最多 50 条 */
    @NotEmpty(message = "events 不能为空")
    @Size(min = 1, max = MAX_BATCH_EVENTS, message = "events 条数必须在 1 到 50 之间")
    private List<NotifyEventDTO> events;
}
