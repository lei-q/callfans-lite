package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.ScriptFlow;
import cn.callfans.social.api.config.api.repository.ScriptFlowRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class ScriptFlowRepositoryImpl extends BaseRepositoryImpl<ScriptFlow> implements ScriptFlowRepository {
    @Override
    public BaseMapper<ScriptFlow> getMapper() {
        return buildMapper(ScriptFlow.class);
    }

    @Override
    public IService<ScriptFlow> getService() {
        return buildService(ScriptFlow.class);
    }
}
