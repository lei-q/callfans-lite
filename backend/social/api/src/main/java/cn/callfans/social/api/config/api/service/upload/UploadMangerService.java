package cn.callfans.social.api.config.api.service.upload;

import cn.callfans.social.api.config.api.dto.upload.UploadRecordsQueryDTO;
import cn.callfans.social.api.config.api.vo.UploadRecordsVO;
import com.baomidou.mybatisplus.core.metadata.IPage;

/**
 * @描述：上传管理服务
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月08日 14:27
 * @Copyright (c) SH-GUYUAN-版权所有
 */
public interface UploadMangerService {

    /**
     * 上传记录分页查询
     * @param uploadRecordsQueryDTO
     * @return
     */
    IPage<UploadRecordsVO> uploadRecordsPage(UploadRecordsQueryDTO uploadRecordsQueryDTO);
}
