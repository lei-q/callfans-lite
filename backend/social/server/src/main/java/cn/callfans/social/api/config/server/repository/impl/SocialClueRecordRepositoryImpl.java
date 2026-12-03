package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.SocialClueRecord;
import cn.callfans.social.api.config.api.repository.SocialClueRecordRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class SocialClueRecordRepositoryImpl extends BaseRepositoryImpl<SocialClueRecord>
        implements SocialClueRecordRepository {

    @Override
    public BaseMapper<SocialClueRecord> getMapper() {
        return buildMapper(SocialClueRecord.class);
    }

    @Override
    public IService<SocialClueRecord> getService() {
        return buildService(SocialClueRecord.class);
    }
}
