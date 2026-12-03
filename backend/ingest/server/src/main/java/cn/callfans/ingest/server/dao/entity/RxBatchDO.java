package cn.callfans.ingest.server.dao.entity;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 批次表（rx_batch）
 * 用于幂等：batchId + fingerprint 唯一键，支持重放（同一批次重复请求直接返回 result_json 快照）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("rx_batch")
public class RxBatchDO extends BaseDO {

    /** 批次 ID（32 位小写 hex，主键） */
    @TableId(value = "batch_id", type = IdType.INPUT)
    private String batchId;

    /** 设备 ID（外键 rx_device.device_id） */
    private String deviceId;

    /** 批次指纹：sha256(join(sorted(eventIds), ",")) — 批次内所有事件 ID 排序后逗号拼接再 SHA-256 */
    private String fingerprint;

    /** schema 版本 */
    private Integer schemaVersion;

    /** 客户端上报的批次创建时间 */
    private LocalDateTime batchCreatedAt;

    /** 服务端接收并入库的时间 */
    private LocalDateTime receivedAt;

    /** 本批次有效事件条数（已入库的 accepted + duplicates） */
    private Integer eventCount;

    /** 入库成功条数 */
    private Integer acceptedCount;

    /** 历史已存在条数 */
    private Integer duplicateCount;

    /** 逐条拒绝条数 */
    private Integer rejectedCount;

    /** 批次整体体质量：CLEAN / LOW_RISK / MEDIUM / HIGH */
    private String bodyQuality;

    /** 原始请求体摘要（前 1KB，用于审计回溯） */
    private String requestSnippet;

    /** 幂等响应快照（JSON），重放时直接返回 */
    private String resultJson;
}
