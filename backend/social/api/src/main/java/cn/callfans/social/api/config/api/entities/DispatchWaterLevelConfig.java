package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.EntryModeEnum;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 水位配置主表 —— social_dispatch_water_level_config。
 * <p>
 * 语义：<b>一个调度响应（一个 project_id）只有一张水位配置表</b>，本表主键是数据库自增 id，
 * 但 {@code project_id} 上加了 UNIQUE 约束，所以业务上每项目仅一行。
 * <p>
 * 本表只存"水位策略的固定配置项"（{@code slope / programId / entryMode}），
 * <b>不存具体水位值</b> —— 水位值放在 {@link DispatchWaterLevelConfigDet} 子表的阶梯点上，
 * 支持"阶梯增长"语义：同一项目可在多个不同时间点（{@code timePoint}）配置多个水位值，
 * 调度运行时按当前时间找最近一条生效的阶梯点作为当前水位阈值。
 *
 * @author lay
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@TableName("social_dispatch_water_level_config")
public class DispatchWaterLevelConfig extends BaseProfile {
    @TableId(value = "id", type = IdType.AUTO)
    /**
     * 主键id
     */
    private Long id;

    /**
     * 项目id（业务唯一键 —— UNIQUE 约束）
     */
    private Long projectId;

    /**
     * 坡度（每分钟入场设备数上限；项目级配置，固定值）
     */
    private Integer slope;

    /**
     * 功能id（SW 脚本）
     */
    private String programId;

    /**
     * 进入模式（NATURAL_ENTRY / DIRECT_ENTRY / SEARCH_ENTRY / SMART_MIXED）
     */
    private EntryModeEnum entryMode;

    /**
     * 水位峰值上限 —— 直播间当前人数达到该值后,水位入场自动停止触发。
     * <p>
     * 与 {@code slope / entryMode} 同属"项目级固定配置项"。{@code null} 或 {@code 0}
     * 表示不设上限(默认行为)。{@link cn.callfans.social.api.config.server.job.LiveRoomViewerMonitorJobHandler#triggerEntry}
     * 在每次入场触发前读取该值,直播间当前人数 ≥ peak 时直接跳过。
     */
    private Integer peak;
}