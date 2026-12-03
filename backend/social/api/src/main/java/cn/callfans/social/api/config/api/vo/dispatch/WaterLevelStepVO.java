package cn.callfans.social.api.config.api.vo.dispatch;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 水位阶梯点位 VO —— 项目详情接口返回"全部阶梯水位值"用。
 * <p>
 * 与 {@code DispatchWaterLevelStepsUpdateDTO.WaterLevelStep}（DTO/写路径）字段一致，
 * 但走 VO 包路径，便于前端按展示层模型引用，避免污染 DTO 包。
 * <p>
 * 一个项目对应多个 {@code WaterLevelStepVO}，按 timePoint 升序输出，
 * 前端可直接画阶梯曲线。
 *
 * @author lay
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WaterLevelStepVO {

    /**
     * 子表 social_dispatch_water_level_config_det 主键 id —— 用于 removeWaterLevelStep 接口定位阶梯点。
     */
    private Long id;

    /**
     * 本阶梯点生效时间（绝对时间戳）。
     * <p>
     * 调度运行时按 {@code timePoint <= NOW()} 取最新那条作为当前生效水位阈值。
     */
    private LocalDateTime timePoint;

    /**
     * 本阶梯点水位阈值。
     */
    private Integer waterLevel;
}