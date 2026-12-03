package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.SmsRepository;
import cn.callfans.social.api.config.api.repository.UploadRecordsRepository;
import cn.callfans.social.api.config.api.entities.UploadRecords;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * @描述：
 * @创建人： Harman/Kardon
 * @创建时间：2024年05月08日 14:43
 * @Copyright (c) SH-GUYUAN-版权所有
 */
@Service
@DS(DB.CS)

public class UploadRecordsRepositoryImpl extends BaseRepositoryImpl<UploadRecords> implements UploadRecordsRepository {

    @Resource
    private SmsRepository smsRepository;

    public SmsRepository getSystemNotifyService() {
        return this.smsRepository;
    }

    @Override
    public BaseMapper<UploadRecords> getMapper() {
        return buildMapper(UploadRecords.class);
    }

    @Override
    public IService<UploadRecords> getService() {
        return buildService(UploadRecords.class);
    }
}
