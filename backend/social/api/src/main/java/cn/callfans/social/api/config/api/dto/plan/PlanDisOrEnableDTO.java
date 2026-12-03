package cn.callfans.social.api.config.api.dto.plan;

import cn.callfans.commons.core.domain.BaseDO;
import cn.callfans.social.api.config.api.enums.PlanAccountState;
import lombok.*;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * @描述：一键启停诸多关联计划
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月25日 15:07
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class PlanDisOrEnableDTO extends BaseDO {
    /**
     * 启用/停用
     */
    private PlanAccountState planAccountState;

    /**
     * 计划下关联关系主键集合
     */
    private List<PlanAccountRlt> rlts;


    @EqualsAndHashCode(callSuper = true)
    @Data
    @Accessors(chain = true)
    @AllArgsConstructor
    @NoArgsConstructor
    @Builder
    public static class PlanAccountRlt extends BaseDO {

        private String rltId;

        private String accountId;

        private String planId;
    }
}
