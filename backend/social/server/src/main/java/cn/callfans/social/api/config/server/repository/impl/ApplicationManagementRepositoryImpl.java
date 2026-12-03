package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.ApplicationManagementRepository;
import cn.callfans.social.api.config.api.entities.ApplicationManagement;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class ApplicationManagementRepositoryImpl extends BaseRepositoryImpl<ApplicationManagement> implements ApplicationManagementRepository {

    @Override
    public BaseMapper<ApplicationManagement> getMapper() {
        return buildMapper(ApplicationManagement.class);
    }

    @Override
    public IService<ApplicationManagement> getService() {
        return buildService(ApplicationManagement.class);
    }

}
