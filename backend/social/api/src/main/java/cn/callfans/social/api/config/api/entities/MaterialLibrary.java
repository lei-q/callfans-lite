package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@TableName("social_material_library")
public class MaterialLibrary extends BaseProfile {

    /**
     * 主键id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 文件url
     */
    private String fileUrl;

    /**
     * 文件名称
     */
    private String fileName;

    /**
     * 文件评分 0表示未评分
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
     * 执行记录编号
     */
    private Long recordId;

    @Builder
    public MaterialLibrary(Long id, String fileUrl, String fileName, Integer fileScore, String fileDimension, String fileSize, String fileType, LocalDateTime addDate) {
        this.id = id;
        this.fileUrl = fileUrl;
        this.fileName = fileName;
        this.fileScore = fileScore;
        this.fileDimension = fileDimension;
        this.fileSize = fileSize;
        this.fileType = fileType;
        this.addDate = addDate;
    }
}

