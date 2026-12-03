package cn.callfans.social.api.config.api.dto.material.folder;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class MaterialFolderFindDTO {

    /**
     * 文件夹名称
     */
    private String folderName;
    /**
     * 文件夹层级
     */
    private Long parentId;
}
