package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchEvent;
import cn.callfans.social.api.config.api.repository.DispatchEventRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchEventRepositoryImpl extends BaseRepositoryImpl<DispatchEvent> implements DispatchEventRepository {
    @Override
    public BaseMapper<DispatchEvent> getMapper() {
        return buildMapper(DispatchEvent.class);
    }

    @Override
    public IService<DispatchEvent> getService() {
        return buildService(DispatchEvent.class);
    }
}
