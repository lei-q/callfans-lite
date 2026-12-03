package cn.callfans.social.api.config.api.repository;

import cn.callfans.commons.utils.SecurityUtils;
import cn.callfans.social.api.config.api.dataobject.BaseDTO;
import cn.callfans.social.api.config.api.enums.UploadState;
import cn.callfans.social.api.config.api.dto.upload.UploadRecordsDTO;
import static cn.callfans.commons.utils.SecurityUtils.getUserId;
import cn.callfans.social.api.config.api.entities.UploadRecords;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;

/**
 * @描述：上传记录
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月08日 14:29
 * @Copyright (c) SH-GUYUAN-版权所有
 */
public interface UploadRecordsRepository extends BaseRepository<UploadRecords> {

    Logger log = LoggerFactory.getLogger(UploadRecordsRepository.class);

    default UploadRecordsDTO init(String fileName) {
        UploadRecordsDTO dto = new UploadRecordsDTO();
        dto.setUpdateState(UploadState.UPLOADING.name());
        dto.setFileName(fileName);
        dto.setCreatorName(SecurityUtils.getUsername());
        dto.setUploadTime(LocalDateTime.now());
        UploadRecords entity = dto.toEntity();
        save(entity);
        log.info("初始化上传记录");
        return BaseDTO.convert2Dto(entity, UploadRecordsDTO.class);
    }

    default int finish(UploadRecordsDTO dto) {
        log.info("更新上传记录结果");
        return updateById(dto.toEntity());
    }

    SmsRepository getSystemNotifyService();
}
