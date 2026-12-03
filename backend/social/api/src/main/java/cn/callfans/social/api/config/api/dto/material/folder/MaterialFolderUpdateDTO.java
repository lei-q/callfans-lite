package cn.callfans.social.api.config.api.dto.material.folder;

import lombok.Data;

@Data
public class MaterialFolderUpdateDTO {
    /**
     * 文件夹id
     */
    private String materialFolderId;

    /**
     * 文件夹名称
     */
    private String folderName;

    /**
     * 父级文件夹
     */
    private Long parentId;

    /**
     * 下标排序
     */
    private Integer sortIndex;

}
