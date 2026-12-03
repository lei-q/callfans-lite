package cn.callfans.social.api.config.api.vo.material.library;

import lombok.Data;

@Data
public class MaterialLibraryFindVO {

    /**
     * 文件数量
     */
    private Integer fileNum;

    /**
     * 文件大小
     */
    private String fileSize;

    /**
     * 文件夹数量
     */
    private Integer folderNum;

}
