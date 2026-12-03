package cn.callfans.social.api.config.api.dto.material.label;

import lombok.Data;

import java.util.List;

@Data
public class MaterialLabelAddOrCancelDTO {

    /**
     * 素材id集合
     */
    private List<String> materialIds;

    /**
     * 标签id
     */
    private String materialLabelId;
}
