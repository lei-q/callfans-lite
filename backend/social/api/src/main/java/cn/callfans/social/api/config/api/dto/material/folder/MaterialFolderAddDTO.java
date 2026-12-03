package cn.callfans.social.api.config.api.dto.material.folder;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class MaterialFolderAddDTO {

    /**
     * 素材id集合
     */
    private List<String> materialIds;

    /**
     * 新增文件夹id
     */
    private List<String> folderIds;

    /**
     * 删除文件夹id
     */
    private List<String> folderDelIds;
}
