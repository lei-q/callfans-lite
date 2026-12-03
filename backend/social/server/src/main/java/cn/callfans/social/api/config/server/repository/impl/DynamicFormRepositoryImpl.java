package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.DynamicFormRepository;
import cn.callfans.social.api.config.api.entities.DynamicForm;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class DynamicFormRepositoryImpl extends BaseRepositoryImpl<DynamicForm> implements DynamicFormRepository {
    @Override
    public BaseMapper<DynamicForm> getMapper() {
        return buildMapper(DynamicForm.class);
    }

    @Override
    public IService<DynamicForm> getService() {
        return buildService(DynamicForm.class);
    }
}
