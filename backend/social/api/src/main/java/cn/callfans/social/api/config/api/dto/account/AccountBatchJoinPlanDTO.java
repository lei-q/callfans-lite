package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * @描述：账号加入共用计划
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月12日 10:05
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
public class AccountBatchJoinPlanDTO extends BaseDO {

    /**
     * 计划编号
     */
    private String planId;
    /**
     * 账号编号集合
     */
    private List<String> accountIds;

}
