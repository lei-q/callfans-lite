package cn.callfans.social.api.config.api.dto.component;

import cn.callfans.commons.core.domain.BaseDO;
import lombok.Data;

/**
 * @描述：查询组件信息入参
 * @創建人： Harman/Kardon
 * @創建時間：2025年08月22日 10:33
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Data
public class ComponentListDTO extends BaseDO {

    /**
     * 组件名
     */
    private String componentName;
    /**
     * 组件类型
     */
    private String componentType;
}
