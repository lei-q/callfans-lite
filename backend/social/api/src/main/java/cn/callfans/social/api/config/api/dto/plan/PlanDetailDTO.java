package cn.callfans.social.api.config.api.dto.plan;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.*;

/**
 * @描述：计划详情查询入参
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月11日 16:40
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Builder
public class PlanDetailDTO extends BaseDO {
    /**
     * 计划编号
     */
    private String planId;
    /**
     * 开始时间
     */
    private String startTime;
    /**
     * 结束时间
     */
    private String endTime;
}
