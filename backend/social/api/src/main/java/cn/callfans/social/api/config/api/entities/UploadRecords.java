package cn.callfans.social.api.config.api.entities;

import cn.callfans.commons.core.domain.BaseProfile;
import cn.callfans.social.api.config.api.enums.UploadState;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * <p>
 * 上传记录表
 * </p>
 *
 * @author 曼哈卡顿
 * @since 2024-05-07
 */
@Getter
@Setter
@TableName("social_upload_records")
public class UploadRecords extends BaseProfile {

    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 文件名
     */
    private String fileName;

    /**
     * 上传状态(uploading, failed, successful)
     */
    private UploadState updateState;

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
}
