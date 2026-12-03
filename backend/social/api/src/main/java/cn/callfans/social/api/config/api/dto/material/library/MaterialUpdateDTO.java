package cn.callfans.social.api.config.api.dto.material.library;

import lombok.Data;

@Data
public class MaterialUpdateDTO {

    /**
     * 素材id
     */
    private String id;

    /**
     * 文件名称
     */
    private String fileName;

    /**
     * 文件备注
     */
    private String remarks;
}
