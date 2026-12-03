package cn.callfans.social.api.config.api.vo;

import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.entities.UploadRecords;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * @描述：
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月08日 17:06
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
public class UploadRecordsVO extends BaseDTO<UploadRecords> {

    /**
     * 主键ID
     */
    private String id;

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
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime uploadTime;

    /**
     * 操作人名-创建人名
     */
    private String creatorName;

    /**
     * 失败文件路径
     */
    private String failedFile;

    // TODO 应该用BaseVo 强重写Entity TO Vo方法
    @Override
    public UploadRecords toEntity() {
        return super.convert2entity(this, UploadRecords.class);
    }

}
