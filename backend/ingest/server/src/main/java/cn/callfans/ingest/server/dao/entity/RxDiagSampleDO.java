package cn.callfans.ingest.server.dao.entity;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 诊断采样表（rx_diag_sample）
 * 默认禁正文 — 线上默认拒绝非空 samples，只有 killswitch 临时开启时才入库。
 * 保留表结构用于未来运维诊断能力。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("rx_diag_sample")
public class RxDiagSampleDO extends BaseDO {

    /** 采样 ID（UUIDv4，主键） */
    @TableId(value = "sample_id", type = IdType.INPUT)
    private String sampleId;

    /** 设备 ID */
    private String deviceId;

    /** 批次 ID（可空） */
    private String batchId;

    /** 采样类型：ERROR_LOG / PERF_STAT / RAW_EVENT_DUMP */
    private String sampleType;

    /** 采样内容（JSON / base64） */
    private String payload;

    /** 采样时间戳 */
    private LocalDateTime sampledAt;

    /** 入库时间 */
    private LocalDateTime createdAt;
}
