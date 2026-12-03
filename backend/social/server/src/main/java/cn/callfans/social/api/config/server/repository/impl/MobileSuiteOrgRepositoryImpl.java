package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.MobileSuiteOrgRepository;
import cn.callfans.social.api.config.api.entities.MobileSuiteOrg;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class MobileSuiteOrgRepositoryImpl extends BaseRepositoryImpl<MobileSuiteOrg> implements MobileSuiteOrgRepository {
    @Override
    public BaseMapper<MobileSuiteOrg> getMapper() {
        return buildMapper(MobileSuiteOrg.class);
    }

    @Override
    public IService<MobileSuiteOrg> getService() {
        return buildService(MobileSuiteOrg.class);
    }
}
