package cn.callfans.social.api.config.server.repository.impl;

import cn.callfans.commons.config.DB;
import cn.callfans.social.api.config.api.entities.AccountTag;
import cn.callfans.social.api.config.api.repository.AccountTagRepository;
import com.baomidou.dynamic.datasource.annotation.DS;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;

@Service
@DS(DB.CS)
public class AccountTagRepositoryImpl extends BaseRepositoryImpl<AccountTag> implements AccountTagRepository {
    @Override
    public BaseMapper<AccountTag> getMapper() {
        return buildMapper(AccountTag.class);
    }

    @Override
    public IService<AccountTag> getService() {
        return buildService(AccountTag.class);
    }
}
