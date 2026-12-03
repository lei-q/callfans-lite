package cn.callfans.ingest.server.dao.entity;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * TTL 异步删除任务表（rx_deletion_task）
 * 定时任务（RxRetentionJob）每天扫描 7 天前的 rx_event 记录，按 device_id 切分任务入队，
 * 由 RxRetentionJob 分批删除，避免单次大事务锁表。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("rx_deletion_task")
public class RxDeletionTaskDO extends BaseDO {

    /** 任务 ID（主键 UUIDv4） */
    @TableId(value = "task_id", type = IdType.INPUT)
    private String taskId;

    /** 删除类型：EVENT_TTL / BATCH_TTL / DIAG_TTL */
    private String taskType;

    /** 删除基准日期（早于此日期的数据全部删除） */
    private LocalDateTime cutoffTime;

    /** 关联设备 ID（按设备切分） */
    private String deviceId;

    /** 预估删除条数（用于进度监控） */
    private Long estimatedCount;

    /** 实际已删除条数 */
    private Long deletedCount;

    /** 任务状态：PENDING / RUNNING / DONE / FAILED */
    private String taskStatus;

    /** 创建时间 */
    private LocalDateTime createdAt;

    /** 完成时间 */
    private LocalDateTime finishedAt;

    /** 错误信息（失败时记录） */
    private String errorMessage;
}
