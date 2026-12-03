package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.DispatchTopic;
import cn.callfans.social.api.config.api.repository.DispatchTopicRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class DispatchTopicRepositoryImpl extends BaseRepositoryImpl<DispatchTopic> implements DispatchTopicRepository {
    @Override
    public BaseMapper<DispatchTopic> getMapper() {
        return buildMapper(DispatchTopic.class);
    }

    @Override
    public IService<DispatchTopic> getService() {
        return buildService(DispatchTopic.class);
    }
}
