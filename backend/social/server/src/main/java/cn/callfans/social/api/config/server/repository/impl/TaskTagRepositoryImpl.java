package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.TaskTagRepository;
import cn.callfans.social.api.config.api.entities.TaskTag;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class TaskTagRepositoryImpl extends BaseRepositoryImpl<TaskTag> implements TaskTagRepository {
    @Override
    public BaseMapper<TaskTag> getMapper() {
        return buildMapper(TaskTag.class);
    }

    @Override
    public IService<TaskTag> getService() {
        return buildService(TaskTag.class);
    }
}
