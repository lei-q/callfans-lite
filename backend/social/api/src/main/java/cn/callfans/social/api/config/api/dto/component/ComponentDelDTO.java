package cn.callfans.social.api.config.api.dto.component;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * @描述：删除组件
 * @創建人： Harman/Kardon
 * @創建時間：2025年05月23日 13:59
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
@EqualsAndHashCode(callSuper=false)
public class ComponentDelDTO extends BaseDO {

    /**
     * 组件编号
     */
    private String componentId;

}
