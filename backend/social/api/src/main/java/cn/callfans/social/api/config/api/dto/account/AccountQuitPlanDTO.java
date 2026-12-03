package cn.callfans.social.api.config.api.dto.account;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

import java.util.List;

/**
 * @描述：批量退出计划
 * @創建人： Harman/Kardon
 * @創建時間：2024年11月12日 11:57
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class AccountQuitPlanDTO extends BaseDO {
    /**
     * 关联ids
     */
    private List<String> rltIds;
}
