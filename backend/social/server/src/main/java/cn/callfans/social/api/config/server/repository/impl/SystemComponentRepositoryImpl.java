package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.ISystemComponentRepository;
import cn.callfans.social.api.config.api.entities.SystemComponent;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

/**
 * <p>
 * 系统组件 服务实现类
 * </p>
 *
 * @author zhuyakang
 * @since 2025-05-23
 */
@Service
@DS(DB.CS)

public class SystemComponentRepositoryImpl extends BaseRepositoryImpl<SystemComponent> implements ISystemComponentRepository {


    @Override
    public BaseMapper<SystemComponent> getMapper() {
        return buildMapper(SystemComponent.class);
    }

    @Override
    public IService<SystemComponent> getService() {
        return buildService(SystemComponent.class);
    }
}
