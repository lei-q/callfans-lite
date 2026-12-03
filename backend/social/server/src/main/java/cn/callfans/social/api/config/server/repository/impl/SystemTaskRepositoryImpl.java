package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.SystemTaskRepository;
import cn.callfans.social.api.config.api.entities.SystemTask;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class SystemTaskRepositoryImpl extends BaseRepositoryImpl<SystemTask> implements SystemTaskRepository {
    @Override
    public BaseMapper<SystemTask> getMapper() {
        return buildMapper(SystemTask.class);
    }

    @Override
    public IService<SystemTask> getService() {
        return buildService(SystemTask.class);
    }
}
