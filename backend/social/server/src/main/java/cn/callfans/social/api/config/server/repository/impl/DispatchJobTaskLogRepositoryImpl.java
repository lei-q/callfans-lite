package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchJobTaskLog;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskLogRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchJobTaskLogRepositoryImpl extends BaseRepositoryImpl<DispatchJobTaskLog> implements DispatchJobTaskLogRepository {
    @Override
    public BaseMapper<DispatchJobTaskLog> getMapper() {
        return buildMapper(DispatchJobTaskLog.class);
    }

    @Override
    public IService<DispatchJobTaskLog> getService() {
        return buildService(DispatchJobTaskLog.class);
    }
}
