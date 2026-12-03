package cn.callfans.social.api.config.api.dto.upload;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.UploadRecords;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * @描述：
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月08日 14:32
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
public class UploadRecordsDTO extends BaseDTO<UploadRecords> {

    /**
     * 主键ID
     */
    private Long id;

    /**
     * 文件名
     */
    private String fileName;

    /**
     * 上传状态(uploading, failed, successful)
     */
    private String updateState;

    /**
     * 导入时间
     */
    private LocalDateTime uploadTime;

    /**
     * 操作人名-创建人名
     */
    private String creatorName;

    /**
     * 失败文件路径
     */
    private String failedFile;

    /**
     * 创建者
     */
    private String creatorId;

    @Override
    public UploadRecords toEntity() {
        return super.convert2entity(this, UploadRecords.class);
    }
}
