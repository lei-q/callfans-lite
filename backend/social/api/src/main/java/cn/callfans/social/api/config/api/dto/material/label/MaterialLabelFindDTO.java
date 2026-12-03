package cn.callfans.social.api.config.api.dto.material.label;

import cn.callfans.social.api.config.api.enums.MaterialLabelEnum;
import lombok.Data;

@Data
public class MaterialLabelFindDTO {
    /**
     * 标签分类
     */
    private MaterialLabelEnum materialLabelEnum;

    /**
     * 群组id
     */
    private String groupId;
}
