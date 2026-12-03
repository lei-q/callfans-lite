package cn.callfans.social.api.config.api.dto.material.folder;

import lombok.Data;

@Data
public class MaterialFolderSaveDTO {

    /**
     * 文件夹名称
     */
    private String folderName;

    /**
     * 父id
     */
    private String parentId;
}
