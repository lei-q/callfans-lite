package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.AccountJobRepository;
import cn.callfans.social.api.config.api.entities.AccountJob;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;


@Service
@DS(DB.CS)

public class AccountJobRepositoryImpl extends BaseRepositoryImpl<AccountJob> implements AccountJobRepository {
    @Override
    public BaseMapper<AccountJob> getMapper() {
        return buildMapper(AccountJob.class);
    }

    @Override
    public IService<AccountJob> getService() {
        return buildService(AccountJob.class);
    }
}
