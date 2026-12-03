package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.EventStrategy;
import cn.callfans.social.api.config.api.repository.EventStrategyRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class EventStrategyRepositoryImpl extends BaseRepositoryImpl<EventStrategy> implements EventStrategyRepository {
    @Override
    public BaseMapper<EventStrategy> getMapper() {
        return buildMapper(EventStrategy.class);
    }

    @Override
    public IService<EventStrategy> getService() {
        return buildService(EventStrategy.class);
    }
}
