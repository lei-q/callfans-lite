package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.AiPluginGroupRepository;
import cn.callfans.social.api.config.api.entities.AiPluginGroup;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class AiPluginGroupRepositoryImpl extends BaseRepositoryImpl<AiPluginGroup> implements AiPluginGroupRepository {
    @Override
    public BaseMapper<AiPluginGroup> getMapper() {
        return buildMapper(AiPluginGroup.class);
    }

    @Override
    public IService<AiPluginGroup> getService() {
        return buildService(AiPluginGroup.class);
    }
}
