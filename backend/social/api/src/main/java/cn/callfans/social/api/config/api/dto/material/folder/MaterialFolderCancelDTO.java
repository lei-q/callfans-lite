package cn.callfans.social.api.config.api.dto.material.folder;

import lombok.Data;

import java.util.List;

@Data
public class MaterialFolderCancelDTO {
    /**
     * 素材id集合
     */
    private List<String> materialIds;

    /**
     * 文件夹id集合
     */
    private List<String> folderIds;
}
