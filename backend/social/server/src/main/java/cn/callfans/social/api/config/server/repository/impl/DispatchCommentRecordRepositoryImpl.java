package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchCommentRecord;
import cn.callfans.social.api.config.api.repository.DispatchCommentRecordRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchCommentRecordRepositoryImpl extends BaseRepositoryImpl<DispatchCommentRecord>
        implements DispatchCommentRecordRepository {

    @Override
    public BaseMapper<DispatchCommentRecord> getMapper() {
        return buildMapper(DispatchCommentRecord.class);
    }

    @Override
    public IService<DispatchCommentRecord> getService() {
        return buildService(DispatchCommentRecord.class);
    }
}