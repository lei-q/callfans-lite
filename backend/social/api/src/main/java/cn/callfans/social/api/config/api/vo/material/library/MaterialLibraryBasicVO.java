package cn.callfans.social.api.config.api.vo.material.library;

import cn.callfans.social.api.config.api.entities.FolderInfo;
import cn.callfans.social.api.config.api.entities.LabelInfo;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class MaterialLibraryBasicVO {

    /**
     * 主键id
     */
    private String id;

    /**
     * 文件url
     */
    private String fileUrl;

    /**
     * 文件名称
     */
    private String fileName;

    /**
     * 文件评分
     */
    private Integer fileScore;

    /**
     * 文件尺寸
     */
    private String fileDimension;

    /**
     * 文件大小
     */
    private String fileSize;

    /**
     * 文件格式
     */
    private String fileType;

    /**
     * 文件添加时间
     */
    private LocalDateTime addDate;

    /**
     * 文件备注
     */
    private String remarks;

    /**
     * 文件夹信息集合
     */
    private List<FolderInfo> folderInfos;

    /**
     * 标签信息集合
     */
    private List<LabelInfo> labelInfos;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;
}
