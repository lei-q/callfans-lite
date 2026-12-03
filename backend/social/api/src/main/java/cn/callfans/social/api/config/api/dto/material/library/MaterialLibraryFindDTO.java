package cn.callfans.social.api.config.api.dto.material.library;

import cn.callfans.social.api.config.api.enums.MaterialLibraryEnum;
import lombok.Data;

@Data
public class MaterialLibraryFindDTO {

    /**
     * 素材分类
     */
    private MaterialLibraryEnum materialClassify;
    /**
     * 文件夹id
     */
    private String folderId;

    /**
     * 文件后缀
     */
    private String fileSuffix;
}
