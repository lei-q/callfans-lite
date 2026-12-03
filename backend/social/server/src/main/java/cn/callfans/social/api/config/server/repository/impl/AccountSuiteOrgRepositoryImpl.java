package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.AccountSuiteOrgRepository;
import cn.callfans.social.api.config.api.entities.AccountSuiteOrg;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;


@Service
@DS(DB.CS)

public class AccountSuiteOrgRepositoryImpl extends BaseRepositoryImpl<AccountSuiteOrg> implements AccountSuiteOrgRepository {
    @Override
    public BaseMapper<AccountSuiteOrg> getMapper() {
        return buildMapper(AccountSuiteOrg.class);
    }

    @Override
    public IService<AccountSuiteOrg> getService() {
        return buildService(AccountSuiteOrg.class);
    }
}
