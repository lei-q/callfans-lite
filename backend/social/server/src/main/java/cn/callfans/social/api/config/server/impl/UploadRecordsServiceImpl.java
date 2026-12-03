package cn.callfans.social.api.config.server.impl;




import cn.callfans.social.api.config.api.entities.UploadRecords;
import cn.callfans.social.api.config.server.mapper.UploadRecordsMapper;
import cn.callfans.social.api.config.api.service.IUploadRecordsService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 上传记录表 服务实现类
 * </p>
 *
 * @author zhuyk
 * @since 2024-05-06
 */
@Service
@DS(DB.CS)

public class UploadRecordsServiceImpl extends ServiceImpl<UploadRecordsMapper, UploadRecords> implements IUploadRecordsService {

}
