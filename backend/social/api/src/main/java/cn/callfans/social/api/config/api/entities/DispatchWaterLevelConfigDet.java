package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 水位配置阶梯点（子表）—— social_dispatch_water_level_config_det。
 * <p>
 * 语义：每次水位阶梯配置生效时，<b>追加一条</b>记录 —— 一个项目可配置多个阶梯点，
 * 每个阶梯点含 {@code timePoint}（生效时间戳）+ {@code waterLevel}（生效水位阈值）。
 * 调度运行时按当前时间找 {@code time_point <= NOW()} 中最大的那行作为"当前生效水位阈值"。
 * <p>
 * 这是 {@link DispatchWaterLevelConfig} 的补充表，组合起来才是完整水位配置：
 * <ul>
 *     <li>主表：项目级固定配置（{@code slope / programId / entryMode}）</li>
 *     <li>子表：阶梯点位（{@code timePoint / waterLevel}）</li>
 * </ul>
 * <p>
 * <b>本表不是水位历史快照表</b> —— 不承载 {@code currentLevel / peakLevel / dropRate /
 * entryDeviceNum} 等分钟级水位监控数据，那些数据放在 {@code LiveRoomViewerCache} Redis 缓存
 * 或后续单独表。本表只承载"阶梯配置"，append-only 语义。
 * <p>
 * 字段 {@code configId} 是逻辑外键，指向 {@link DispatchWaterLevelConfig#getId()}；
 * {@code projectId} 冗余存储便于按项目维度查询。
 *
 * @author lay
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_dispatch_water_level_config_det")
public class DispatchWaterLevelConfigDet extends BaseProfile {
    @TableId(value = "id", type = IdType.AUTO)
    /**
     * 主键id
     */
    private Long id;

    /**
     * 主表 social_dispatch_water_level_config.id
     */
    private Long configId;

    /**
     * 项目id（冗余字段，便于按项目维度直接查询）
     */
    private Long projectId;

    /**
     * 本阶梯点的水位阈值
     */
    private Integer waterLevel;

    /**
     * 本阶梯点生效时间（绝对时间戳）。语义上：
     * 调度运行时按 {@code timePoint <= NOW() AND projectId=? ORDER BY timePoint DESC LIMIT 1}
     * 找当前生效水位阈值。
     */
    private LocalDateTime timePoint;
}