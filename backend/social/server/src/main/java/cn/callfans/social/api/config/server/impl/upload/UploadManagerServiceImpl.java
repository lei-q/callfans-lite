package cn.callfans.social.api.config.server.impl.upload;




import cn.callfans.social.api.config.api.dto.upload.UploadRecordsQueryDTO;
import cn.callfans.social.api.config.api.repository.UploadRecordsRepository;
import cn.callfans.social.api.config.api.service.upload.UploadMangerService;
import cn.callfans.social.api.config.api.vo.UploadRecordsVO;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import jakarta.annotation.Resource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * @描述：上传记录服务
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月08日 14:28
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Service
@DS(DB.CS)

public class UploadManagerServiceImpl implements UploadMangerService {

    private static final Logger log = LoggerFactory.getLogger(UploadManagerServiceImpl.class);

    @Resource
    private UploadRecordsRepository uploadRecordsRepository;

    @Override
    public IPage<UploadRecordsVO> uploadRecordsPage(UploadRecordsQueryDTO uploadRecordsQueryDTO) {
        return uploadRecordsRepository.pageList(uploadRecordsQueryDTO, records ->
            JSONUtil.toBean(JSONUtil.parseObj(records), UploadRecordsVO.class));
    }
}
