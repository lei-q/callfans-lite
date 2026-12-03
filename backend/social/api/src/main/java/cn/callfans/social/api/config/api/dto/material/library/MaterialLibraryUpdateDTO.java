package cn.callfans.social.api.config.api.dto.material.library;

import lombok.Data;

import java.util.List;

@Data
public class MaterialLibraryUpdateDTO {

    /**
     * 素材id
     */
    private List<String> materialIds;

    /**
     * 素材分数
     */
    private Integer fileScore;
}
