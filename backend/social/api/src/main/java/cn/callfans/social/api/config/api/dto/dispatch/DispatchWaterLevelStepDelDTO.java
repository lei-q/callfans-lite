package cn.callfans.social.api.config.api.dto.dispatch;

import lombok.Data;

/**
 * 移除单个水位阶梯点 —— 按子表主键 ID 逻辑删除。
 * <p>
 * 对应 {@code social_dispatch_water_level_config_det.id}。
 * <p>
 * 逻辑删除语义：写入 {@code deleted=1}（沿用 {@code BaseProfile} 约定），不物理 DELETE。
 * 历史明细保留,detail 接口下次查询时不再返回该行。
 *
 * @author lay
 */
@Data
public class DispatchWaterLevelStepDelDTO {

    /**
     * 子表 social_dispatch_water_level_config_det 主键 id
     */
    private Long id;
}