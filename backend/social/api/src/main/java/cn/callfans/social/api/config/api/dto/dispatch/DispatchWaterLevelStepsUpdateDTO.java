package cn.callfans.social.api.config.api.dto.dispatch;

import cn.callfans.social.api.config.api.enums.EntryModeEnum;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 批量更新水位阶梯配置 —— 用于"水位阶梯增长"场景。
 * <p>
 * 接口语义：一次保存 = 完全替换该项目的水位阶梯配置。
 * <ul>
 *     <li>{@code steps} 列表为空 → 清空该项目所有阶梯点</li>
 *     <li>{@code steps} 列表非空 → 删旧阶梯点 + 插新阶梯点</li>
 * </ul>
 * 主表 {@code social_dispatch_water_level_config} 的 {@code slope / programId / entryMode}
 * 走 upsert 语义（首次 INSERT / 后续 UPDATE），不随阶梯点变化而变化。
 *
 * @author lay
 */
@Data
public class DispatchWaterLevelStepsUpdateDTO {

    /**
     * 项目ID
     */
    private String projectId;

    /**
     * 坡度（项目级固定配置，可空 → 默认 1）
     */
    private Integer slope;

    /**
     * 功能id（SW 脚本，可空）
     */
    private String programId;

    /**
     * 进入模式（可空 → 默认 SMART_MIXED）
     */
    private EntryModeEnum entryMode;

    /**
     * 水位峰值上限 —— 直播间当前人数达到该值后,水位入场自动停止触发。
     * <p>
     * 与 {@link #slope} 同属项目级固定配置。{@code null} 表示不更新(保留主表现有值);
     * 显式传 {@code 0} 表示清空峰值上限(回到无上限默认行为)。
     */
    private Integer peak;

    /**
     * 水位阶梯点列表 —— 至少一个；每个点位含生效时间 + 水位阈值。
     * <p>
     * 调度运行时按 {@code timePoint <= NOW()} 找最大那条作为当前生效水位阈值。
     */
    private List<WaterLevelStep> steps;

    /**
     * 单个阶梯点位 —— 时间刻度 + 水位阈值。
     */
    @Data
    public static class WaterLevelStep {
        /**
         * 本阶梯点生效时间（绝对时间戳）。不能为空。
         */
        private LocalDateTime timePoint;

        /**
         * 本阶梯点水位阈值。不能为空，且必须 > 0。
         */
        private Integer waterLevel;
    }
}