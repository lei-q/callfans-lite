package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.ProxySuiteRepository;
import cn.callfans.social.api.config.api.entities.ProxySuite;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class ProxySuiteRepositoryImpl extends BaseRepositoryImpl<ProxySuite> implements ProxySuiteRepository {
    @Override
    public BaseMapper<ProxySuite> getMapper() {
        return buildMapper(ProxySuite.class);
    }

    @Override
    public IService<ProxySuite> getService() {
        return buildService(ProxySuite.class);
    }
}
