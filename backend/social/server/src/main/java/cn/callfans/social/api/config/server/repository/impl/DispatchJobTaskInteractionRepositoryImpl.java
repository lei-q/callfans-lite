package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchJobTaskInteraction;
import cn.callfans.social.api.config.api.repository.IDispatchJobTaskInteractionRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchJobTaskInteractionRepositoryImpl
        extends BaseRepositoryImpl<DispatchJobTaskInteraction>
        implements IDispatchJobTaskInteractionRepository {

    @Override
    public BaseMapper<DispatchJobTaskInteraction> getMapper() {
        return buildMapper(DispatchJobTaskInteraction.class);
    }

    @Override
    public IService<DispatchJobTaskInteraction> getService() {
        return buildService(DispatchJobTaskInteraction.class);
    }
}