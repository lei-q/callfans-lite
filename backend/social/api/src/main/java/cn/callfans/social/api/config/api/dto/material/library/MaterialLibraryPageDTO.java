package cn.callfans.social.api.config.api.dto.material.library;

import cn.callfans.social.api.config.api.enums.MaterialLibraryEnum;
import cn.callfans.social.api.config.api.entities.MaterialLibrary;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.Data;

import java.util.List;

@Data
public class MaterialLibraryPageDTO extends Page<MaterialLibrary> {

    /**
     * 素材分类
     */
    private MaterialLibraryEnum materialClassify;
    /**
     * 文件夹集合（仅展示文件夹下图片）
     */
    private List<String> onlyFolderIds;
    /**
     * 文件夹（包含子文件）
     */
    private String folderId;

    /**
     * 文件后缀
     */
    private String fileSuffix;
    /**
     * 便签IDs
     */
    private List<String> tagIds;

    /**
     * 评分
     */
    private List<Integer> fileScores;
    /**
     * 文件名
     */
    private String fileName;

}
