package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.AiPluginRepository;
import cn.callfans.social.api.config.api.entities.AiPlugin;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class AiPluginRepositoryImpl extends BaseRepositoryImpl<AiPlugin> implements AiPluginRepository {
    @Override
    public BaseMapper<AiPlugin> getMapper() {
        return buildMapper(AiPlugin.class);
    }

    @Override
    public IService<AiPlugin> getService() {
        return buildService(AiPlugin.class);
    }
}
