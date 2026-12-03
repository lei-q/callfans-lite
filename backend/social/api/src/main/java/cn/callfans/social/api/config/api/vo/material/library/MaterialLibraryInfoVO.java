package cn.callfans.social.api.config.api.vo.material.library;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class MaterialLibraryInfoVO {

    /**
     * 主键id
     */
    private String id;

    /**
     * 文件名
     */
    private String fileName;

    /**
     * 文件尺寸
     */
    private String fileDimension;

    /**
     * 文件大小
     */
    private String fileSize;

    /**
     * 文件类型
     */
    private String fileType;

    /**
     * 添加时间
     */
    private LocalDateTime addDate;

    /**
     * 文件备注
     */
    private String remarks;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    @Builder
    public MaterialLibraryInfoVO(String id, String fileName, String fileDimension, String fileSize, String fileType, LocalDateTime addDate, LocalDateTime updateTime) {
        this.id = id;
        this.fileName = fileName;
        this.fileDimension = fileDimension;
        this.fileSize = fileSize;
        this.fileType = fileType;
        this.addDate = addDate;
        this.updateTime = updateTime;
    }
}
