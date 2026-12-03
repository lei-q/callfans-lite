package cn.callfans.social.api.config.server.repository.impl;




import cn.callfans.social.api.config.api.repository.AccountUserInfoRepository;
import cn.callfans.social.api.config.api.entities.AccountUserInfo;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.service.IService;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

@Service
@DS(DB.CS)

public class AccountUserInfoRepositoryImpl extends BaseRepositoryImpl<AccountUserInfo> implements AccountUserInfoRepository {
    @Override
    public BaseMapper<AccountUserInfo> getMapper() {
        return buildMapper(AccountUserInfo.class);
    }

    @Override
    public IService<AccountUserInfo> getService() {
        return buildService(AccountUserInfo.class);
    }

}
