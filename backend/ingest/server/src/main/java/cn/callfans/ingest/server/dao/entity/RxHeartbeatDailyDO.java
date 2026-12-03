package cn.callfans.ingest.server.dao.entity;

import cn.callfans.commons.core.domain.BaseDO;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 心跳日汇总表（rx_heartbeat_daily）
 * 以 (device_id, day) 为唯一键，记录设备当日心跳次数与首次/末次心跳时间；
 * 真实心跳时间戳落在 Redis（rx:hb:{deviceId} 滑动记录），此表仅用于长周期趋势分析。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("rx_heartbeat_daily")
public class RxHeartbeatDailyDO extends BaseDO {

    /** 设备 ID */
    private String deviceId;

    /** 统计日期（yyyy-MM-dd） */
    private LocalDate day;

    /** 当日心跳总次数 */
    private Integer heartbeatCount;

    /** 当日首次心跳时间 */
    private LocalDateTime firstHeartbeatAt;

    /** 当日末次心跳时间 */
    private LocalDateTime lastHeartbeatAt;

    /** 最近一次心跳上报的客户端运行态快照（JSON） */
    private String snapshotJson;
}
