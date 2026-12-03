package cn.callfans.social.api.config.api.vo.material.folder;

import lombok.Data;

import java.util.List;

@Data
public class MaterialFolderVO {
    /**
     * 主键id
     */
    private String id;

    /**
     * 文件夹名称
     */
    private String folderName;

    /**
     * 父级文件夹id
     */
    private String parentId;

    /**
     * 素材数量
     */
    private Integer fileCount;

    /**
     * 对应素材ID信息
     */
    private List<String> materialFolderIds;
    /**
     * 排序字段
     */
    private Integer sortIndex;

    /**
     * 子文件夹
     */
    private List<MaterialFolderVO> children;
}
