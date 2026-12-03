package cn.callfans.social.api.config.api.dto.plan;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.*;

import java.util.List;

/**
 * @描述：计划下账户详情查询入参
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
public class PlanAccountListDTO extends BaseDO {
    /**
     * 计划编号
     */
    private String planId;
    /**
     * 账号编号
     */
    private List<String> accountIds;
}
