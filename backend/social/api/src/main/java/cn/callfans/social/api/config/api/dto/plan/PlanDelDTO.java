package cn.callfans.social.api.config.api.dto.plan;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.Accessors;

import java.util.List;

/**
 * @描述：删除计划
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月11日 14:31
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@Accessors(chain = true)
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
public class PlanDelDTO extends BaseDO {

    /**
     * 计划编号集合
     */
    private List<String> planIds;
}
