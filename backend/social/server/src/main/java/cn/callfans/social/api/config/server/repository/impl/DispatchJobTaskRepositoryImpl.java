package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchJobTask;
import cn.callfans.social.api.config.api.repository.DispatchJobTaskRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchJobTaskRepositoryImpl extends BaseRepositoryImpl<DispatchJobTask> implements DispatchJobTaskRepository {
    @Override
    public BaseMapper<DispatchJobTask> getMapper() {
        return buildMapper(DispatchJobTask.class);
    }

    @Override
    public IService<DispatchJobTask> getService() {
        return buildService(DispatchJobTask.class);
    }
}
