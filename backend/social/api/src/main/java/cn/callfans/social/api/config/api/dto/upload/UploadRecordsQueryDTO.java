package cn.callfans.social.api.config.api.dto.upload;

import cn.callfans.social.api.config.api.dataobject.Page;
import cn.callfans.social.api.config.api.entities.UploadRecords;
import lombok.Data;

import static cn.callfans.commons.utils.SecurityUtils.getUserId;

/**
 * @描述：查询上传记录分页入参
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月08日 16:58
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Data
public class UploadRecordsQueryDTO extends Page<UploadRecords> {

    /**
     * 操作人（非必填，默认取当前用户）
     */
    private String creatorId = getUserId().toString();


    @Override
    public UploadRecords toEntity() {
        return super.convert2entity(this, UploadRecords.class);
    }
}
